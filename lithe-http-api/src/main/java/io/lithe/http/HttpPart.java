package io.lithe.http;

/** A single multipart/form-data part. */
public interface HttpPart {

  String name();

  /** Returns the uploaded file name, or null for ordinary form fields. */
  String filename();

  String contentType();

  byte[] bytes();

  default String text() {
    return new String(bytes(), java.nio.charset.StandardCharsets.UTF_8);
  }
}
