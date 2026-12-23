package io.lithe.config;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Objects;

final class ConfigBinder {

  private ConfigBinder() {}

  static <T> T bind(Config config, Class<T> recordType, String prefix) {
    Objects.requireNonNull(config, "config");
    Objects.requireNonNull(recordType, "recordType");
    if (!recordType.isRecord()) {
      throw new LitheConfigException(
          LitheConfigException.Reason.INVALID_DEFINITION,
          null,
          "configuration binding requires a Java record type: " + recordType.getName());
    }
    String normalizedPrefix = normalizePrefix(prefix);
    RecordComponent[] components = recordType.getRecordComponents();
    Class<?>[] parameterTypes = new Class<?>[components.length];
    for (int i = 0; i < components.length; i++) {
      parameterTypes[i] = components[i].getType();
    }
    Object[] arguments = new Object[components.length];
    try {
      Constructor<T> constructor = recordType.getDeclaredConstructor(parameterTypes);
      constructor.setAccessible(true);
      for (int i = 0; i < components.length; i++) {
        arguments[i] = bindComponent(config, components[i], normalizedPrefix);
      }
      return constructor.newInstance(arguments);
    } catch (InvocationTargetException ex) {
      Throwable cause = ex.getTargetException() == null ? ex : ex.getTargetException();
      String path = normalizedPrefix.isEmpty() ? recordType.getSimpleName() : normalizedPrefix;
      throw new LitheConfigException(
          LitheConfigException.Reason.INVALID_VALUE,
          normalizedPrefix.isEmpty() ? null : normalizedPrefix,
          "configuration validation failed for '" + path + "': " + cause.getMessage(),
          cause);
    } catch (ReflectiveOperationException ex) {
      throw new LitheConfigException(
          LitheConfigException.Reason.INVALID_DEFINITION,
          null,
          "cannot bind configuration record " + recordType.getName(),
          ex);
    }
  }

  private static Object bindComponent(Config config, RecordComponent component, String prefix) {
    ConfigProperty property = component.getAnnotation(ConfigProperty.class);
    Min min = component.getAnnotation(Min.class);
    Max max = component.getAnnotation(Max.class);
    NotBlank notBlank = component.getAnnotation(NotBlank.class);

    if (component.getType().isRecord()
        && property == null
        && min == null
        && max == null
        && notBlank == null) {
      String nestedPrefix = join(prefix, toKebabCase(component.getName()));
      return bind(config, component.getType(), nestedPrefix);
    }

    String key =
        property != null && !property.name().isBlank()
            ? property.name()
            : join(prefix, toKebabCase(component.getName()));
    Type type = component.getGenericType();
    Object value;
    var raw = config.get(key);
    if (raw.isPresent()) {
      value = ConfigTypeConverter.convert(type, key, raw.get());
    } else if (property != null && !ConfigProperty.NO_DEFAULT.equals(property.defaultValue())) {
      value = ConfigTypeConverter.convert(type, key, property.defaultValue());
    } else if (property != null && !property.required()) {
      value = defaultValue(type, key);
    } else {
      throw new LitheConfigException(
          LitheConfigException.Reason.MISSING_REQUIRED,
          key,
          "missing required configuration key '" + key + "'");
    }
    validate(key, value, min, max, notBlank);
    return value;
  }

  private static Object defaultValue(Type type, String key) {
    if (type instanceof Class<?> clazz) {
      if (!clazz.isPrimitive()) {
        return null;
      }
      throw new LitheConfigException(
          LitheConfigException.Reason.MISSING_REQUIRED,
          key,
          "missing required primitive configuration key '" + key + "'");
    }
    return null;
  }

  private static void validate(String key, Object value, Min min, Max max, NotBlank notBlank) {
    if (min != null) {
      long actual = numeric(key, value, min);
      if (actual < min.value()) {
        throw new LitheConfigException(
            LitheConfigException.Reason.INVALID_VALUE,
            key,
            "configuration '" + key + "' value " + actual + " must be >= " + min.value());
      }
    }
    if (max != null) {
      long actual = numeric(key, value, max);
      if (actual > max.value()) {
        throw new LitheConfigException(
            LitheConfigException.Reason.INVALID_VALUE,
            key,
            "configuration '" + key + "' value " + actual + " must be <= " + max.value());
      }
    }
    if (notBlank != null) {
      if (!(value instanceof String text)) {
        throw new LitheConfigException(
            LitheConfigException.Reason.INVALID_DEFINITION,
            key,
            "@NotBlank requires a String configuration at '" + key + "'");
      }
      if (text.isBlank()) {
        throw new LitheConfigException(
            LitheConfigException.Reason.INVALID_VALUE,
            key,
            "configuration '" + key + "' must not be blank");
      }
    }
  }

  private static long numeric(String key, Object value, Object annotation) {
    if (value instanceof Number number) {
      return number.longValue();
    }
    throw new LitheConfigException(
        LitheConfigException.Reason.INVALID_DEFINITION,
        key,
        "@Min/@Max require a numeric configuration at '" + key + "'");
  }

  private static String normalizePrefix(String prefix) {
    if (prefix == null) {
      return "";
    }
    String trimmed = prefix.trim();
    while (trimmed.endsWith(".")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }

  private static String join(String prefix, String name) {
    return prefix == null || prefix.isEmpty() ? name : prefix + "." + name;
  }

  private static String toKebabCase(String name) {
    StringBuilder builder = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char ch = name.charAt(i);
      if (Character.isUpperCase(ch)) {
        if (i > 0 && builder.charAt(builder.length() - 1) != '-') {
          builder.append('-');
        }
        builder.append(Character.toLowerCase(ch));
      } else if (ch == '_') {
        builder.append('-');
      } else {
        builder.append(ch);
      }
    }
    return builder.toString();
  }
}
