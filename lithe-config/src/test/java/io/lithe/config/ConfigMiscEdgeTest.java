package io.lithe.config;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConfigMiscEdgeTest {

  record WithList(@ConfigProperty(required = false) List<String> items, String camelCaseName) {}

  record Single(String value) {}

  @Test
  void classpathSourcesHandleNullContextLoaderAndIoFailure() {
    ClassLoader original = Thread.currentThread().getContextClassLoader();
    try {
      Thread.currentThread().setContextClassLoader(null);
      ConfigSource missing = ConfigSources.classpathProperties("no-such.properties");
      assertTrue(Config.builder().addSource(missing).build().get("x").isEmpty());
    } finally {
      Thread.currentThread().setContextClassLoader(original);
    }
    ClassLoader failing =
        new ClassLoader(original) {
          @Override
          public InputStream getResourceAsStream(String name) {
            return new InputStream() {
              public int read() throws IOException {
                throw new IOException("boom");
              }
            };
          }
        };
    try {
      Thread.currentThread().setContextClassLoader(failing);
      assertThrows(
          LitheConfigException.class, () -> ConfigSources.classpathProperties("broken.properties"));
    } finally {
      Thread.currentThread().setContextClassLoader(original);
    }
  }

  @Test
  void binderEdgesConverterEdgesAndDefaults() {
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of("value", "${missing}", "with-list.camel-case-name", "x")))
            .build();
    assertEquals("", config.get("value", ""));
    assertEquals("x", config.get("with-list.camel-case-name", ""));

    Single single = ConfigBinder.bind(config, Single.class, null);
    assertEquals("", single.value());

    WithList bound =
        ConfigBinder.bind(
            Config.builder()
                .addSource(ConfigSources.programmatic(Map.of("camel-case-name", "v")))
                .build(),
            WithList.class,
            null);
    assertNull(bound.items());

    record Bound(String value) {}
    Bound boundValue =
        Config.builder()
            .addSource(ConfigSources.programmatic(Map.of("value", "v")))
            .build()
            .bind(Bound.class);
    assertEquals("v", boundValue.value());

    assertThrows(
        LitheConfigException.class,
        () ->
            ConfigTypeConverter.convert(
                new GenericArrayType() {
                  public Type getGenericComponentType() {
                    return String.class;
                  }
                },
                "k",
                "v"));
    assertThrows(
        LitheConfigException.class,
        () -> ConfigTypeConverter.convert(Duration.class, "k", "999999999999999999999999s"));
    assertEquals("'v'", ConfigTypeConverter.display(null, "v"));
    assertFalse(SensitiveKeys.isSensitive(null));
    assertEquals("******", ConfigTypeConverter.display("my-secret", "v"));

    ConfigPropertyMetadata meta =
        new ConfigPropertyMetadata("k", "comp", "java.lang.String", true, "d", 1L, 2L, true);
    assertEquals("k", meta.key());
    assertEquals("comp", meta.componentName());
    assertEquals("java.lang.String", meta.typeName());
    assertTrue(meta.required());
    assertEquals("d", meta.defaultValue());
    assertEquals(1L, meta.min());
    assertEquals(2L, meta.max());
    assertTrue(meta.notBlank());
    assertEquals(
        meta, new ConfigPropertyMetadata("k", "comp", "java.lang.String", true, "d", 1L, 2L, true));

    Config env =
        Config.builder().addSource(ConfigSources.environment(Map.of("APP_NAME", "env"))).build();
    assertEquals("env", env.get("app.name", ""));
  }
}
