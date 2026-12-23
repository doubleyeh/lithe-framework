package io.lithe.aot;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.web.NovaWebException;
import org.junit.jupiter.api.Test;

class AotBindingsTest {

  @Test
  void convertsAndValidatesBoundValues() {
    assertEquals("x", AotBindings.require("x", "p"));
    NovaWebException missing =
        assertThrows(NovaWebException.class, () -> AotBindings.require(null, "p"));
    assertTrue(missing.getMessage().contains("missing required parameter: p"));

    assertEquals(42, AotBindings.toInt("42", "i"));
    assertThrows(NovaWebException.class, () -> AotBindings.require(null, "i"));
    assertThrows(NovaWebException.class, () -> AotBindings.toInt("bad", "i"));
    assertThrows(NovaWebException.class, () -> AotBindings.toInt(null, "i"));

    assertEquals(42L, AotBindings.toLong("42", "l"));
    assertThrows(NovaWebException.class, () -> AotBindings.toLong("bad", "l"));
    assertThrows(NovaWebException.class, () -> AotBindings.toLong(null, "l"));

    assertEquals(1.5, AotBindings.toDouble("1.5", "d"));
    assertThrows(NovaWebException.class, () -> AotBindings.toDouble("bad", "d"));
    assertThrows(NovaWebException.class, () -> AotBindings.toDouble(null, "d"));

    assertTrue(AotBindings.toBoolean("true", "b"));
    assertTrue(AotBindings.toBoolean("TRUE", "b"));
    assertFalse(AotBindings.toBoolean("false", "b"));
    assertFalse(AotBindings.toBoolean("False", "b"));
    assertThrows(NovaWebException.class, () -> AotBindings.toBoolean("maybe", "b"));
    assertThrows(NovaWebException.class, () -> AotBindings.toBoolean(null, "b"));
  }

  @Test
  void supportsOptionalAndDefaultValues() {
    assertNull(AotBindings.stringOr(null, null, "s", false));
    assertEquals("def", AotBindings.stringOr(null, "def", "s", false));
    assertEquals("val", AotBindings.stringOr("val", "def", "s", true));
    NovaWebException missingString =
        assertThrows(NovaWebException.class, () -> AotBindings.stringOr(null, null, "s", true));
    assertTrue(missingString.getMessage().contains("missing required parameter: s"));

    assertNull(AotBindings.integerOr(null, null, "i", false));
    assertEquals(Integer.valueOf(7), AotBindings.integerOr("7", "1", "i", true));
    assertEquals(Integer.valueOf(9), AotBindings.integerOr(null, "9", "i", true));
    assertThrows(NovaWebException.class, () -> AotBindings.integerOr("bad", "9", "i", false));

    assertNull(AotBindings.longOr(null, null, "l", false));
    assertEquals(Long.valueOf(8L), AotBindings.longOr(null, "8", "l", true));
    assertThrows(NovaWebException.class, () -> AotBindings.longOr("bad", null, "l", false));

    assertNull(AotBindings.doubleOr(null, null, "d", false));
    assertEquals(Double.valueOf(2.5), AotBindings.doubleOr(null, "2.5", "d", true));
    assertThrows(NovaWebException.class, () -> AotBindings.doubleOr("bad", null, "d", false));

    assertNull(AotBindings.booleanOr(null, null, "b", false));
    assertEquals(Boolean.TRUE, AotBindings.booleanOr(null, "true", "b", true));
    assertThrows(NovaWebException.class, () -> AotBindings.booleanOr("maybe", null, "b", false));

    assertEquals(5, AotBindings.requiredInt(null, "5", "i", true));
    assertEquals(6L, AotBindings.requiredLong("6", null, "l", true));
    assertEquals(1.5, AotBindings.requiredDouble("1.5", null, "d", true));
    assertFalse(AotBindings.requiredBoolean(null, "false", "b", true));
    assertThrows(NovaWebException.class, () -> AotBindings.requiredInt(null, null, "i", true));
    assertThrows(NovaWebException.class, () -> AotBindings.requiredLong(null, null, "l", true));
    assertThrows(NovaWebException.class, () -> AotBindings.requiredDouble(null, null, "d", true));
    assertThrows(NovaWebException.class, () -> AotBindings.requiredBoolean(null, null, "b", true));
  }
}
