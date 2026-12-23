package io.lithe.router;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import org.junit.jupiter.api.Test;

class RouteDefinitionEdgeTest {

  @Test
  void routeDefinitionValidationEqualityAndToString() {
    assertThrows(NullPointerException.class, () -> new RouteDefinition(null, "/a", "r"));
    assertThrows(NullPointerException.class, () -> new RouteDefinition(HttpMethod.GET, null, "r"));
    assertThrows(
        IllegalArgumentException.class, () -> new RouteDefinition(HttpMethod.GET, "/a", null));
    assertThrows(
        IllegalArgumentException.class, () -> new RouteDefinition(HttpMethod.GET, "/a", ""));

    RouteDefinition def = new RouteDefinition(HttpMethod.GET, "/a", "r");
    assertEquals(HttpMethod.GET, def.method());
    assertEquals("/a", def.pattern());
    assertEquals("r", def.routeId());
    assertEquals(def, def);
    assertEquals(def, new RouteDefinition(HttpMethod.GET, "/a", "r"));
    assertNotEquals(def, new RouteDefinition(HttpMethod.POST, "/a", "r"));
    assertNotEquals(def, new RouteDefinition(HttpMethod.GET, "/b", "r"));
    assertNotEquals(def, "r");
    assertEquals(new RouteDefinition(HttpMethod.GET, "/a", "r").hashCode(), def.hashCode());
    assertEquals("GET /a [r]", def.toString());
  }
}
