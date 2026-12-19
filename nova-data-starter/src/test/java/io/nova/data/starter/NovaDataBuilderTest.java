package io.nova.data.starter;

import static org.junit.jupiter.api.Assertions.*;

import io.nova.data.SqlListener;
import io.nova.data.TypeHandler;
import io.nova.data.TypeHandlerRegistry;
import io.nova.data.dialect.mysql.MySqlDialect;
import io.nova.data.orm.FlushMode;
import io.nova.data.orm.cache.SimpleSecondLevelCache;
import io.nova.data.orm.metadata.EntityMetadataRegistry;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class NovaDataBuilderTest {

  private static DataSource fakeDataSource() {
    return new DataSource() {
      @Override
      public Connection getConnection() {
        return (Connection)
            Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {Connection.class}, (p, m, a) -> null);
      }

      @Override
      public Connection getConnection(String u, String p) {
        return getConnection();
      }

      @Override
      public java.io.PrintWriter getLogWriter() {
        return null;
      }

      @Override
      public void setLogWriter(java.io.PrintWriter out) {}

      @Override
      public void setLoginTimeout(int seconds) {}

      @Override
      public int getLoginTimeout() {
        return 0;
      }

      @Override
      public java.util.logging.Logger getParentLogger() {
        return null;
      }

      @Override
      public <T> T unwrap(Class<T> iface) {
        return null;
      }

      @Override
      public boolean isWrapperFor(Class<?> iface) {
        return false;
      }
    };
  }

  @Test
  void builderConfiguresAllOptionsAndExposesComponents() {
    ClassLoader loader = getClass().getClassLoader();
    EntityMetadataRegistry registry = new EntityMetadataRegistry();
    TypeHandlerRegistry handlers = new TypeHandlerRegistry();
    SqlListener listener = event -> {};
    SimpleSecondLevelCache cache = new SimpleSecondLevelCache(10, java.time.Duration.ofSeconds(10));
    TypeHandler<StringBuilder> handler =
        new TypeHandler<>() {
          public StringBuilder read(io.nova.data.ResultRow row, String column) {
            return null;
          }

          public void bind(io.nova.data.ParameterBinder binder, StringBuilder value) {}
        };
    try (NovaData data =
        NovaData.builder(fakeDataSource())
            .dialect(MySqlDialect.INSTANCE)
            .metadataRegistry(registry)
            .loadGeneratedMetadata(loader)
            .fetchSize(50)
            .batchSize(20)
            .typeHandlers(handlers)
            .registerTypeHandler(StringBuilder.class, handler)
            .sqlListener(listener)
            .secondLevelCache(cache)
            .flushMode(FlushMode.COMMIT)
            .build()) {
      assertSame(MySqlDialect.INSTANCE, data.dialect());
      assertSame(registry, data.metadataRegistry());
      assertNotNull(data.selectQuery("id", "name").from("t").build());
      assertNotNull(data.dataAccess());
      assertNotNull(data.entityManagerFactory());

      assertThrows(NullPointerException.class, () -> NovaData.builder(null));
      NovaData.Builder b = NovaData.builder(fakeDataSource());
      assertThrows(NullPointerException.class, () -> b.dialect(null));
      assertThrows(NullPointerException.class, () -> b.metadataRegistry(null));
      assertThrows(NullPointerException.class, () -> b.typeHandlers(null));
      assertThrows(NullPointerException.class, () -> b.sqlListener(null));
      assertThrows(NullPointerException.class, () -> b.flushMode(null));
    }
  }
}
