package io.nova.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.aot.AotRegistry;
import io.nova.aot.processor.AotProcessor;
import io.nova.core.DefaultApplicationContext;
import io.nova.data.DataAccess;
import io.nova.data.Transactional;
import io.nova.di.BeanDefinition;
import io.nova.di.BeanFactory;
import java.io.File;
import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import javax.sql.DataSource;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end verification of AOT-generated declarative transaction proxies. */
class StarterTransactionalProxyIntegrationTest {

  @TempDir Path tempDir;

  private static final class RecordingDataSource implements DataSource {
    final List<String> calls = new ArrayList<>();

    @Override
    public Connection getConnection() {
      return (Connection)
          Proxy.newProxyInstance(
              getClass().getClassLoader(),
              new Class<?>[] {Connection.class},
              (proxy, method, args) -> {
                String name = method.getName();
                calls.add(name);
                switch (name) {
                  case "getAutoCommit":
                    return true;
                  case "getTransactionIsolation":
                    return Connection.TRANSACTION_READ_COMMITTED;
                  case "isReadOnly":
                    return false;
                  case "setSavepoint":
                    return Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {java.sql.Savepoint.class},
                        (p, m, a) -> null);
                  case "close":
                    return null;
                  default:
                    Class<?> r = method.getReturnType();
                    if (r == boolean.class) return false;
                    if (r == int.class) return 0;
                    return null;
                }
              });
    }

    @Override
    public Connection getConnection(String u, String p) {
      return getConnection();
    }

    @Override
    public PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
      throw new SQLException();
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }

  private String compileClasspath() {
    return System.getProperty("java.class.path");
  }

  private static final class CompileResult {
    final DiagnosticCollector<JavaFileObject> diagnostics;
    final Path classes;

    CompileResult(DiagnosticCollector<JavaFileObject> diagnostics, Path classes) {
      this.diagnostics = diagnostics;
      this.classes = classes;
    }
  }

  private CompileResult compile(String source) throws Exception {
    Path src = tempDir.resolve("src/com/example/TxService.java");
    Files.createDirectories(src.getParent());
    Files.writeString(src, source, StandardCharsets.UTF_8);
    Path classes = tempDir.resolve("classes");
    Path generated = tempDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<JavaFileObject> units = new ArrayList<>();
      fileManager.getJavaFileObjects(src.toFile()).forEach(units::add);
      JavaCompiler.CompilationTask task =
          compiler.getTask(
              null,
              fileManager,
              diagnostics,
              List.of(
                  "-classpath",
                  compileClasspath(),
                  "-d",
                  classes.toString(),
                  "-s",
                  generated.toString()),
              null,
              units);
      task.setProcessors(List.of(new AotProcessor()));
      success = task.call();
    }
    assertTrue(success, diagnostics.getDiagnostics().toString());
    return new CompileResult(diagnostics, classes);
  }

  private static final String SERVICE_SOURCE =
      """
      package com.example;
      import io.nova.aot.Component;
      import io.nova.data.Transactional;
      import io.nova.data.TransactionPropagation;
      import io.nova.data.TransactionIsolation;
      @Component
      public class TxService {
        @Transactional
        public String commit() { return "ok"; }
        @Transactional
        public void runtimeFailure() { throw new IllegalStateException("boom"); }
        @Transactional(rollbackFor = Exception.class)
        public void checkedRollback() throws Exception { throw new Exception("checked"); }
        @Transactional(noRollbackFor = IllegalArgumentException.class)
        public void noRollback() { throw new IllegalArgumentException("skip"); }
        @Transactional(propagation = TransactionPropagation.REQUIRES_NEW,
                       isolation = TransactionIsolation.READ_COMMITTED, readOnly = true,
                       timeoutMillis = 2000)
        public String requiresNew() { return "new"; }
        @Transactional(propagation = TransactionPropagation.NESTED)
        public void nested() { }
      }
      """;

  /**
   * Compiles the service, wires it through AotRegistry + BeanFactory with a real JdbcDataAccess,
   * and returns the proxy bean plus the recording DataSource. The class loader stays open for the
   * lifetime of the test.
   */
  private static final class Harness {
    final Object proxy;
    final RecordingDataSource ds;
    final URLClassLoader loader;

    Harness(Object proxy, RecordingDataSource ds, URLClassLoader loader) {
      this.proxy = proxy;
      this.ds = ds;
      this.loader = loader;
    }
  }

  private Harness harness() throws Exception {
    CompileResult result = compile(SERVICE_SOURCE);
    URL[] urls = {result.classes.toUri().toURL()};
    URLClassLoader loader = new URLClassLoader(urls, getClass().getClassLoader());
    AotRegistry registry = AotRegistry.load(loader);
    RecordingDataSource ds = new RecordingDataSource();
    DefaultApplicationContext context =
        new DefaultApplicationContext(java.time.Duration.ofSeconds(5));
    DataAccess access = io.nova.data.jdbc.JdbcDataAccess.create(ds);
    context.register(BeanDefinition.builder(DataAccess.class).creator(f -> access).build());
    for (BeanDefinition<?> definition : registry.beanDefinitions()) {
      context.register(definition);
    }
    context.start();
    Class<?> serviceType = Class.forName("com.example.TxService", true, loader);
    Object proxy = context.beanFactory().getBean(serviceType);
    return new Harness(proxy, ds, loader);
  }

  @Test
  void proxyBeanCommitsOnSuccessAndRollsBackRuntimeFailure() throws Exception {
    Harness h = harness();
    assertEquals("TxService_NovaTxProxy", h.proxy.getClass().getSimpleName());

    assertEquals("ok", h.proxy.getClass().getMethod("commit").invoke(h.proxy));
    assertTrue(h.ds.calls.contains("commit"), h.ds.calls.toString());

    h.ds.calls.clear();
    assertThrows(
        java.lang.reflect.InvocationTargetException.class,
        () -> h.proxy.getClass().getMethod("runtimeFailure").invoke(h.proxy));
    assertTrue(h.ds.calls.contains("rollback"), h.ds.calls.toString());
  }

  @Test
  void proxyPropagatesAttributesAndRollbackRules() throws Exception {
    Harness h = harness();

    h.proxy.getClass().getMethod("requiresNew").invoke(h.proxy);
    assertTrue(h.ds.calls.contains("setReadOnly"), h.ds.calls.toString());

    h.ds.calls.clear();
    assertThrows(
        java.lang.reflect.InvocationTargetException.class,
        () -> h.proxy.getClass().getMethod("checkedRollback").invoke(h.proxy));
    assertTrue(h.ds.calls.contains("rollback"), h.ds.calls.toString());

    h.ds.calls.clear();
    assertThrows(
        java.lang.reflect.InvocationTargetException.class,
        () -> h.proxy.getClass().getMethod("noRollback").invoke(h.proxy));
    assertTrue(h.ds.calls.contains("commit"), h.ds.calls.toString());
  }

  @Test
  void nestedProxyWithoutOuterTransactionCommits() throws Exception {
    Harness h = harness();
    h.proxy.getClass().getMethod("nested").invoke(h.proxy);
    assertTrue(h.ds.calls.contains("commit"), h.ds.calls.toString());
  }
}
