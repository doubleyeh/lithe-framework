package io.lithe.aot;

import io.lithe.web.LitheWebException;

/** Runtime helpers used by generated controllers for parameter conversion. */
public final class AotBindings {

  private AotBindings() {}

  public static String require(String value, String name) {
    if (value == null) {
      throw invalid("missing required parameter: " + name);
    }
    return value;
  }

  public static String stringOr(String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    return raw;
  }

  public static Integer integerOr(
      String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    return raw == null ? null : parseInt(raw, name);
  }

  public static Long longOr(String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    return raw == null ? null : parseLong(raw, name);
  }

  public static Double doubleOr(String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    return raw == null ? null : parseDouble(raw, name);
  }

  public static Boolean booleanOr(
      String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    return raw == null ? null : parseBoolean(raw, name);
  }

  public static int requiredInt(String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    if (raw == null) {
      throw invalid("missing required parameter: " + name);
    }
    return parseInt(raw, name);
  }

  public static long requiredLong(
      String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    if (raw == null) {
      throw invalid("missing required parameter: " + name);
    }
    return parseLong(raw, name);
  }

  public static double requiredDouble(
      String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    if (raw == null) {
      throw invalid("missing required parameter: " + name);
    }
    return parseDouble(raw, name);
  }

  public static boolean requiredBoolean(
      String value, String defaultValue, String name, boolean required) {
    String raw = optional(value, defaultValue, name, required);
    if (raw == null) {
      throw invalid("missing required parameter: " + name);
    }
    return parseBoolean(raw, name);
  }

  private static String optional(String value, String defaultValue, String name, boolean required) {
    if (value != null) {
      return value;
    }
    if (defaultValue != null) {
      return defaultValue;
    }
    if (required) {
      throw invalid("missing required parameter: " + name);
    }
    return null;
  }

  public static int toInt(String value, String name) {
    String raw = require(value, name);
    return parseInt(raw, name);
  }

  public static long toLong(String value, String name) {
    String raw = require(value, name);
    return parseLong(raw, name);
  }

  public static double toDouble(String value, String name) {
    String raw = require(value, name);
    return parseDouble(raw, name);
  }

  public static boolean toBoolean(String value, String name) {
    String raw = require(value, name);
    return parseBoolean(raw, name);
  }

  private static int parseInt(String raw, String name) {
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException ex) {
      throw invalid("invalid integer parameter '" + name + "': " + raw);
    }
  }

  private static long parseLong(String raw, String name) {
    try {
      return Long.parseLong(raw);
    } catch (NumberFormatException ex) {
      throw invalid("invalid long parameter '" + name + "': " + raw);
    }
  }

  private static double parseDouble(String raw, String name) {
    try {
      return Double.parseDouble(raw);
    } catch (NumberFormatException ex) {
      throw invalid("invalid double parameter '" + name + "': " + raw);
    }
  }

  private static boolean parseBoolean(String raw, String name) {
    if ("true".equalsIgnoreCase(raw)) {
      return true;
    }
    if ("false".equalsIgnoreCase(raw)) {
      return false;
    }
    throw invalid("invalid boolean parameter '" + name + "': " + raw);
  }

  private static LitheWebException invalid(String message) {
    return new LitheWebException(LitheWebException.Reason.INVALID_PARAMETER, message);
  }
}
