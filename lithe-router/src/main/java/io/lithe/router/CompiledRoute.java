package io.lithe.router;

import io.lithe.common.HttpMethod;
import java.util.List;

record CompiledRoute(
    RouteDefinition definition, HttpMethod method, List<Segment> segments, String shapeKey) {}

record Segment(boolean variable, String text) {}
