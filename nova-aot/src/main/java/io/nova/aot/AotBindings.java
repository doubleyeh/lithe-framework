package io.nova.aot;

import io.nova.web.NovaWebException;

/** Runtime helpers used by generated controllers for parameter conversion. */
public final class AotBindings {

  private AotBindings() {}

  public static String require(String value, String name) {
    if (value == null) {
      throw invalid("missing required parameter: " + name);
    }
    return value;
  }

  public static int toInt(String value, String name) {
    String raw = require(value, name);
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException ex) {
      throw invalid("invalid integer parameter '" + name + "': " + raw);
    }
  }

  public static long toLong(String value, String name) {
    String raw = require(value, name);
    try {
      return Long.parseLong(raw);
    } catch (NumberFormatException ex) {
      throw invalid("invalid long parameter '" + name + "': " + raw);
    }
  }

  public static double toDouble(String value, String name) {
    String raw = require(value, name);
    try {
      return Double.parseDouble(raw);
    } catch (NumberFormatException ex) {
      throw invalid("invalid double parameter '" + name + "': " + raw);
    }
  }

  public static boolean toBoolean(String value, String name) {
    String raw = require(value, name);
    if ("true".equalsIgnoreCase(raw)) {
      return true;
    }
    if ("false".equalsIgnoreCase(raw)) {
      return false;
    }
    throw invalid("invalid boolean parameter '" + name + "': " + raw);
  }

  private static NovaWebException invalid(String message) {
    return new NovaWebException(NovaWebException.Reason.INVALID_PARAMETER, message);
  }
}
