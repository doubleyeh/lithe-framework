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
    NovaWebException badPercent =
        assertThrows(NovaWebException.class, () -> QueryParser.parse("a=%ZZ"));
    assertEquals(NovaWebException.Reason.INVALID_QUERY, badPercent.reason());
    NovaWebException badUtf8 =
        assertThrows(NovaWebException.class, () -> QueryParser.parse("a=%C3%28"));
    assertEquals(NovaWebException.Reason.INVALID_QUERY, badUtf8.reason());
  }
}
