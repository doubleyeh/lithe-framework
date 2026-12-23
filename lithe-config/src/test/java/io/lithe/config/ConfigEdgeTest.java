package io.lithe.config;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConfigEdgeTest {

  enum Mode {
    FAST,
    SLOW
  }

  record Inner(@ConfigProperty(defaultValue = "5") int size) {}

  record Outer(
      @ConfigProperty(defaultValue = "x") String name,
      @ConfigProperty(required = false) String optional,
      @ConfigProperty(defaultValue = "7") int count,
      Inner inner,
      List<String> tags) {}

  record Validated(
      @ConfigProperty(defaultValue = "1") @Min(1) @Max(10) int level,
      @ConfigProperty(defaultValue = "ok") @NotBlank String title) {}

  record DefaultsOnly(
      @ConfigProperty(defaultValue = "true") boolean enabled,
      @ConfigProperty(defaultValue = "2s") Duration timeout,
      @ConfigProperty(defaultValue = "FAST") Mode mode) {}

  static class NotRecord {}

  @Test
  void typeConverterCoversErrorsAndDurations() {
    assertEquals("******", ConfigTypeConverter.display("db.password", "secret"));
    assertEquals("'x'", ConfigTypeConverter.display("app.name", "x"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(int.class, "k", "x"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(long.class, "k", "x"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(double.class, "k", "x"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(boolean.class, "k", "maybe"));
    assertEquals(true, ConfigTypeConverter.convert(boolean.class, "k", " TRUE "));
    assertEquals(false, ConfigTypeConverter.convert(boolean.class, "k", " false "));
    assertEquals("s", ConfigTypeConverter.convert(String.class, "k", "s"));
    assertEquals(42, ConfigTypeConverter.convert(Integer.class, "k", " 42 "));
    assertEquals(42L, ConfigTypeConverter.convert(Long.class, "k", "42"));
    assertEquals(1.5, ConfigTypeConverter.convert(Double.class, "k", "1.5"));
    assertEquals(Mode.FAST, ConfigTypeConverter.convert(Mode.class, "k", "FAST"));
    assertEquals(Mode.SLOW, ConfigTypeConverter.convert(Mode.class, "k", "slow"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(Mode.class, "k", "nope"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(byte[].class, "k", "x"));

    ParameterizedType mapType =
        new ParameterizedType() {
          public Type[] getActualTypeArguments() {
            return new Type[] {String.class, String.class};
          }

          public Type getRawType() {
            return Map.class;
          }

          public Type getOwnerType() {
            return null;
          }
        };
    assertThrows(LitheConfigException.class, () -> ConfigTypeConverter.convert(mapType, "k", "x"));
    ParameterizedType wrongList =
        new ParameterizedType() {
          public Type[] getActualTypeArguments() {
            return new Type[] {Integer.class};
          }

          public Type getRawType() {
            return List.class;
          }

          public Type getOwnerType() {
            return null;
          }
        };
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(wrongList, "k", "x"));
    ParameterizedType goodList =
        new ParameterizedType() {
          public Type[] getActualTypeArguments() {
            return new Type[] {String.class};
          }

          public Type getRawType() {
            return List.class;
          }

          public Type getOwnerType() {
            return null;
          }
        };
    assertEquals(List.of(), ConfigTypeConverter.convert(goodList, "k", " , ,"));
    assertEquals(List.of("a", "b"), ConfigTypeConverter.convert(goodList, "k", "a, b ,, "));

    assertEquals(Duration.ofMillis(5), ConfigTypeConverter.convert(Duration.class, "k", "5ms"));
    assertEquals(Duration.ofSeconds(5), ConfigTypeConverter.convert(Duration.class, "k", "5"));
    assertEquals(Duration.ofMinutes(5), ConfigTypeConverter.convert(Duration.class, "k", "5m"));
    assertEquals(Duration.ofHours(5), ConfigTypeConverter.convert(Duration.class, "k", "5h"));
    assertEquals(Duration.ofDays(5), ConfigTypeConverter.convert(Duration.class, "k", "5d"));
    assertEquals(Duration.ofSeconds(5), ConfigTypeConverter.convert(Duration.class, "k", "PT5S"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(Duration.class, "k", " "));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(Duration.class, "k", "10x"));
    assertThrows(
        LitheConfigException.class, () -> ConfigTypeConverter.convert(Duration.class, "k", "Pbad"));
  }

  @Test
  void binderCoversNestedDefaultsValidationAndErrors() {
    assertThrows(NullPointerException.class, () -> ConfigBinder.bind(null, Validated.class, ""));
    assertThrows(
        NullPointerException.class, () -> ConfigBinder.bind(Config.builder().build(), null, ""));
    assertThrows(
        LitheConfigException.class,
        () -> ConfigBinder.bind(Config.builder().build(), NotRecord.class, ""));

    Config defaults = Config.builder().build();
    DefaultsOnly d = ConfigBinder.bind(defaults, DefaultsOnly.class, "app..");
    assertTrue(d.enabled());
    assertEquals(Duration.ofSeconds(2), d.timeout());
    assertEquals(Mode.FAST, d.mode());

    Config nested =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of("app.tags", "a,b", "app.inner.size", "9", "app.title", "hello")))
            .build();
    Outer o = ConfigBinder.bind(nested, Outer.class, "app");
    assertEquals("x", o.name());
    assertNull(o.optional());
    assertEquals(7, o.count());
    assertEquals(9, o.inner().size());
    assertEquals(List.of("a", "b"), o.tags());
    Validated v = ConfigBinder.bind(nested, Validated.class, "app");
    assertEquals(1, v.level());
    assertEquals("hello", v.title());

    // validation failures
    Config minFail =
        Config.builder().addSource(ConfigSources.programmatic(Map.of("app.level", "0"))).build();
    LitheConfigException minEx =
        assertThrows(
            LitheConfigException.class, () -> ConfigBinder.bind(minFail, Validated.class, "app"));
    assertTrue(minEx.getMessage().contains("must be >="), minEx.getMessage());
    Config maxFail =
        Config.builder().addSource(ConfigSources.programmatic(Map.of("app.level", "99"))).build();
    assertThrows(
        LitheConfigException.class, () -> ConfigBinder.bind(maxFail, Validated.class, "app"));
    Config blankFail =
        Config.builder().addSource(ConfigSources.programmatic(Map.of("app.title", " "))).build();
    assertThrows(
        LitheConfigException.class, () -> ConfigBinder.bind(blankFail, Validated.class, "app"));

    // missing required primitive
    record PrimitiveRequired(@ConfigProperty(required = false) int value) {}
    assertThrows(
        LitheConfigException.class,
        () -> ConfigBinder.bind(Config.builder().build(), PrimitiveRequired.class, ""));

    // missing required property without default/required false
    record RequiredString(String value) {}
    assertThrows(
        LitheConfigException.class,
        () -> ConfigBinder.bind(Config.builder().build(), RequiredString.class, ""));

    // constructor validation failure
    record InvalidCtor(@ConfigProperty(defaultValue = "bad") String value) {
      InvalidCtor {
        throw new IllegalArgumentException("ctor failed");
      }
    }
    LitheConfigException ctorEx =
        assertThrows(
            LitheConfigException.class,
            () -> ConfigBinder.bind(Config.builder().build(), InvalidCtor.class, ""));
    assertTrue(ctorEx.getMessage().contains("ctor failed"), ctorEx.getMessage());
    assertThrows(
        LitheConfigException.class,
        () -> ConfigBinder.bind(Config.builder().build(), InvalidCtor.class, "my.prefix"));

    // @Min on non numeric
    record MinNonNumeric(@ConfigProperty(defaultValue = "x") @Min(1) String value) {}
    assertThrows(
        LitheConfigException.class,
        () -> ConfigBinder.bind(Config.builder().build(), MinNonNumeric.class, ""));
    // @NotBlank on non string
    record BlankNonString(@ConfigProperty(defaultValue = "1") @NotBlank int value) {}
    assertThrows(
        LitheConfigException.class,
        () -> ConfigBinder.bind(Config.builder().build(), BlankNonString.class, ""));
  }

  @Test
  void defaultConfigListAndMissingRequiredBranches() {
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "str", "v", "int", "1", "long", "2", "double", "3.5", "bool", "true", "dur",
                        "5s", "list", "a,b")))
            .build();
    assertEquals("v", config.getRequired("str"));
    assertEquals(1, config.requireInt("int"));
    assertEquals(2, config.requireLong("long"));
    assertEquals(3.5, config.requireDouble("double"));
    assertTrue(config.requireBoolean("bool"));
    assertEquals(Duration.ofSeconds(5), config.requireDuration("dur"));
    assertEquals(List.of("a", "b"), config.getList("list", null));
    assertEquals(List.of(), config.getList("missing", null));
    assertEquals(List.of("d"), config.getList("missing", List.of("d")));
    assertEquals("d", config.get("missing", "d"));
    assertEquals(7, config.getInt("missing", 7));
    assertEquals(7L, config.getLong("missing", 7L));
    assertEquals(7.5, config.getDouble("missing", 7.5));
    assertFalse(config.getBoolean("missing", false));
    assertEquals(Duration.ofSeconds(7), config.getDuration("missing", Duration.ofSeconds(7)));
    assertTrue(config.contains("str"));
    assertFalse(config.contains("missing"));
    assertThrows(LitheConfigException.class, () -> config.getRequired("missing"));
    assertThrows(LitheConfigException.class, () -> config.requireInt("missing"));
  }
}
