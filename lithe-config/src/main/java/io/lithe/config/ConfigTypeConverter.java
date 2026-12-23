package io.lithe.config;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ConfigTypeConverter {

  private static final Pattern DURATION_PATTERN =
      Pattern.compile("^(\\d+)\\s*(ms|s|m|h|d)?$", Pattern.CASE_INSENSITIVE);

  private ConfigTypeConverter() {}

  static String display(String key, String value) {
    return SensitiveKeys.isSensitive(key) ? "******" : "'" + value + "'";
  }

  static Object convert(Type type, String key, String raw) {
    if (type instanceof Class<?> clazz) {
      return convertClass(clazz, key, raw);
    }
    if (type instanceof ParameterizedType parameterized) {
      Class<?> rawType = (Class<?>) parameterized.getRawType();
      Type[] args = parameterized.getActualTypeArguments();
      if (rawType == List.class && args.length == 1 && args[0] == String.class) {
        return splitList(raw);
      }
      throw unsupported(type, key);
    }
    throw unsupported(type, key);
  }

  private static Object convertClass(Class<?> type, String key, String raw) {
    if (type == String.class) {
      return raw;
    }
    if (type == int.class || type == Integer.class) {
      try {
        return Integer.parseInt(raw.trim());
      } catch (NumberFormatException ex) {
        throw invalid(key, "invalid integer value " + display(key, raw));
      }
    }
    if (type == long.class || type == Long.class) {
      try {
        return Long.parseLong(raw.trim());
      } catch (NumberFormatException ex) {
        throw invalid(key, "invalid long value " + display(key, raw));
      }
    }
    if (type == double.class || type == Double.class) {
      try {
        return Double.parseDouble(raw.trim());
      } catch (NumberFormatException ex) {
        throw invalid(key, "invalid double value " + display(key, raw));
      }
    }
    if (type == boolean.class || type == Boolean.class) {
      String trimmed = raw.trim();
      if ("true".equalsIgnoreCase(trimmed)) {
        return Boolean.TRUE;
      }
      if ("false".equalsIgnoreCase(trimmed)) {
        return Boolean.FALSE;
      }
      throw invalid(key, "invalid boolean value " + display(key, raw));
    }
    if (type == Duration.class) {
      return parseDuration(key, raw);
    }
    if (type.isEnum()) {
      Object[] constants = type.getEnumConstants();
      for (Object constant : constants) {
        if (((Enum<?>) constant).name().equals(raw.trim())) {
          return constant;
        }
      }
      for (Object constant : constants) {
        if (((Enum<?>) constant).name().equalsIgnoreCase(raw.trim())) {
          return constant;
        }
      }
      throw invalid(key, "invalid enum value " + display(key, raw) + " for type " + type.getName());
    }
    throw unsupported(type, key);
  }

  private static Duration parseDuration(String key, String raw) {
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) {
      throw invalid(key, "empty duration value");
    }
    if (trimmed.regionMatches(true, 0, "P", 0, 1)) {
      try {
        return Duration.parse(trimmed.toUpperCase(Locale.ROOT));
      } catch (java.time.format.DateTimeParseException ex) {
        throw invalid(key, "invalid duration value " + display(key, raw));
      }
    }
    Matcher matcher = DURATION_PATTERN.matcher(trimmed);
    if (!matcher.matches()) {
      throw invalid(key, "invalid duration value " + display(key, raw));
    }
    long amount;
    try {
      amount = Long.parseLong(matcher.group(1));
    } catch (NumberFormatException ex) {
      throw invalid(key, "invalid duration value " + display(key, raw));
    }
    String unit = matcher.group(2) == null ? "s" : matcher.group(2).toLowerCase(Locale.ROOT);
    return switch (unit) {
      case "ms" -> Duration.ofMillis(amount);
      case "s" -> Duration.ofSeconds(amount);
      case "m" -> Duration.ofMinutes(amount);
      case "h" -> Duration.ofHours(amount);
      case "d" -> Duration.ofDays(amount);
      default -> throw invalid(key, "invalid duration unit");
    };
  }

  private static List<String> splitList(String raw) {
    List<String> values = new ArrayList<>();
    for (String part : raw.split(",")) {
      String trimmed = part.trim();
      if (!trimmed.isEmpty()) {
        values.add(trimmed);
      }
    }
    return List.copyOf(values);
  }

  private static LitheConfigException invalid(String key, String detail) {
    return new LitheConfigException(
        LitheConfigException.Reason.INVALID_VALUE,
        key,
        "configuration error at '" + key + "': " + detail);
  }

  private static LitheConfigException unsupported(Type type, String key) {
    return new LitheConfigException(
        LitheConfigException.Reason.UNSUPPORTED_TYPE,
        key,
        "unsupported configuration type '" + type.getTypeName() + "' at key '" + key + "'");
  }
}
