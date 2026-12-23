package io.lithe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.http.HttpPart;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class MultipartParserTest {

  @Test
  void parsesFieldsAndFiles() {
    String boundary = "----lithe-boundary";
    String body =
        "--"
            + boundary
            + "\r\n"
            + "Content-Disposition: form-data; name=\"username\"\r\n\r\n"
            + "alice\r\n"
            + "--"
            + boundary
            + "\r\n"
            + "Content-Disposition: form-data; name=\"avatar\"; filename=\"a.png\"\r\n"
            + "Content-Type: image/png\r\n\r\n"
            + "PNG-BYTES\r\n"
            + "--"
            + boundary
            + "--\r\n";

    List<HttpPart> parts =
        MultipartParser.parse(
            "multipart/form-data; boundary=" + boundary,
            body.getBytes(StandardCharsets.ISO_8859_1));

    assertEquals(2, parts.size());
    assertEquals("username", parts.get(0).name());
    assertEquals("alice", parts.get(0).text());
    assertNull(parts.get(0).filename());
    assertEquals("avatar", parts.get(1).name());
    assertEquals("a.png", parts.get(1).filename());
    assertEquals("image/png", parts.get(1).contentType());
    assertTrue(new String(parts.get(1).bytes(), StandardCharsets.ISO_8859_1).contains("PNG-BYTES"));
  }

  @Test
  void nonMultipartReturnsEmpty() {
    assertTrue(MultipartParser.parse("application/json", new byte[] {1, 2}).isEmpty());
    assertTrue(MultipartParser.parse(null, new byte[] {1}).isEmpty());
  }
}
