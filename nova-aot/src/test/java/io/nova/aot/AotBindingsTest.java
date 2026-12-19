package io.nova.aot;

import static org.junit.jupiter.api.Assertions.*;

import io.nova.web.NovaWebException;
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
}
