package io.lithe.router;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import org.junit.jupiter.api.Test;

class RouterMiscEdgeTest {

  @Test
  void simplePathParamsAndPathParserEdges() {
    SimplePathParams params =
        new SimplePathParams(new String[] {"a", "b"}, new String[] {"1", "2"});
    assertEquals(2, params.size());
    assertEquals("a", params.nameAt(0));
    assertEquals("2", params.valueAt(1));
    assertEquals("1", params.get("a"));
    assertNull(params.get("missing"));
    assertThrows(IndexOutOfBoundsException.class, () -> params.nameAt(-1));
    assertThrows(IndexOutOfBoundsException.class, () -> params.nameAt(2));
    assertThrows(IndexOutOfBoundsException.class, () -> params.valueAt(-1));
    assertThrows(IndexOutOfBoundsException.class, () -> params.valueAt(2));
    assertThrows(NullPointerException.class, () -> params.get(null));

    assertThrows(LitheRouterException.class, () -> PathParser.parseAndValidate("//", true));
    assertThrows(LitheRouterException.class, () -> PathParser.parseAndValidate("/%0A", false));
    assertNotNull(PathParser.parseAndValidate("/a/b", false));
  }

  @Test
  void routeTableBuilderEdgesAndExceptionConstructors() {
    RouteTableBuilder builder = new RouteTableBuilder();
    assertEquals(0, builder.routeCount());
    builder.add(new RouteDefinition(HttpMethod.GET, "/a", "r1"));
    assertEquals(1, builder.routeCount());
    builder.add(new RouteDefinition(HttpMethod.GET, "/b", "r1"));
    assertThrows(LitheRouterException.class, builder::build);
    assertThrows(
        LitheRouterException.class,
        () ->
            new RouteTableBuilder().add(new RouteDefinition(HttpMethod.GET, "/x{a}", "r")).build());
    assertThrows(
        IllegalStateException.class,
        () -> {
          RouteTableBuilder frozen = new RouteTableBuilder();
          frozen.add(new RouteDefinition(HttpMethod.GET, "/a", "r"));
          frozen.build();
          frozen.add(new RouteDefinition(HttpMethod.GET, "/b", "r2"));
        });

    LitheRouterException ex =
        new LitheRouterException(
            LitheRouterException.Reason.INVALID_PATH, "m", new RuntimeException("c"));
    assertEquals("c", ex.getCause().getMessage());
    assertEquals(LitheRouterException.Reason.INVALID_PATH, ex.reason());
  }
}
