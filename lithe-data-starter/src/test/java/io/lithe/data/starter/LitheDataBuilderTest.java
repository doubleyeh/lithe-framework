package io.lithe.data.starter;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.SqlListener;
import io.lithe.data.TypeHandler;
import io.lithe.data.TypeHandlerRegistry;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.orm.FlushMode;
import io.lithe.data.orm.cache.SimpleSecondLevelCache;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class LitheDataBuilderTest {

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
          public StringBuilder read(io.lithe.data.ResultRow row, String column) {
            return null;
          }

          public void bind(io.lithe.data.ParameterBinder binder, StringBuilder value) {}
        };
    try (LitheData data =
        LitheData.builder(fakeDataSource())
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

      assertThrows(NullPointerException.class, () -> LitheData.builder(null));
      LitheData.Builder b = LitheData.builder(fakeDataSource());
      assertThrows(NullPointerException.class, () -> b.dialect(null));
      assertThrows(NullPointerException.class, () -> b.metadataRegistry(null));
      assertThrows(NullPointerException.class, () -> b.typeHandlers(null));
      assertThrows(NullPointerException.class, () -> b.sqlListener(null));
      assertThrows(NullPointerException.class, () -> b.flushMode(null));
    }
  }
}
