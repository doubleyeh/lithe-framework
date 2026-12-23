package io.lithe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QueryParserTest {

  @Test
  void parsesEncodingDuplicatesAndEmptyValues() {
    Map<String, List<String>> parsed =
        QueryParser.parse("a=hello+world&a=second&flag&empty=&pct=%E4%BD%A0%E5%A5%BD");
    assertEquals(List.of("hello world", "second"), parsed.get("a"));
    assertEquals(List.of(""), parsed.get("flag"));
    assertEquals(List.of(""), parsed.get("empty"));
    assertEquals(List.of("你好"), parsed.get("pct"));
  }

  @Test
  void handlesNullAndEmptyQuery() {
    assertEquals(Map.of(), QueryParser.parse(null));
    assertEquals(Map.of(), QueryParser.parse(""));
    assertEquals(Map.of("a", List.of("1")), QueryParser.parse("a=1&&"));
  }

  @Test
  void rejectsInvalidEncoding() {
    LitheWebException badPercent =
        assertThrows(LitheWebException.class, () -> QueryParser.parse("a=%ZZ"));
    assertEquals(LitheWebException.Reason.INVALID_QUERY, badPercent.reason());
    LitheWebException badUtf8 =
        assertThrows(LitheWebException.class, () -> QueryParser.parse("a=%C3%28"));
    assertEquals(LitheWebException.Reason.INVALID_QUERY, badUtf8.reason());
  }
}
