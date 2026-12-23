package io.lithe.json.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.lithe.json.JsonConfig;
import io.lithe.json.NovaJsonException;
import io.lithe.json.TypeRef;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JacksonJsonCodecTest {

  record User(long id, String name) {}

  private final JacksonJsonCodec codec =
      new JacksonJsonCodec(JsonConfig.builder().maxInputSize(1024).build());

  @Test
  void roundTripsRecordsCollectionsAndMaps() {
    User user = new User(7, "nova");
    assertEquals(user, codec.decode(codec.encode(user), User.class));

    List<User> users = List.of(new User(1, "a"), new User(2, "b"));
    TypeRef<List<User>> listType = new TypeRef<>() {};
    assertEquals(users, codec.decode(codec.encode(users), listType));

    Map<String, User> map = Map.of("k", user);
    TypeRef<Map<String, User>> mapType = new TypeRef<>() {};
    assertEquals(map, codec.decode(codec.encode(map), mapType));
  }

  @Test
  void handlesNullAndErrors() {
    assertNull(codec.decode(codec.encode(null), String.class));
    assertThrows(NovaJsonException.class, () -> codec.decode("{".getBytes(), User.class));
    assertThrows(NovaJsonException.class, () -> codec.decode("[1,2]".getBytes(), User.class));
    byte[] large = new byte[2048];
    NovaJsonException largeEx =
        assertThrows(NovaJsonException.class, () -> codec.decode(large, User.class));
    assertEquals(NovaJsonException.Reason.INPUT_TOO_LARGE, largeEx.reason());
    assertThrows(NovaJsonException.class, () -> codec.decode(new byte[0], User.class));
  }

  @Test
  void malformedAndMismatchReasonsAreDistinct() {
    NovaJsonException malformed =
        assertThrows(NovaJsonException.class, () -> codec.decode("{".getBytes(), User.class));
    assertEquals(NovaJsonException.Reason.MALFORMED_JSON, malformed.reason());
    NovaJsonException mismatch =
        assertThrows(NovaJsonException.class, () -> codec.decode("[1,2]".getBytes(), User.class));
    assertEquals(NovaJsonException.Reason.TYPE_MISMATCH, mismatch.reason());
  }

  @Test
  void writesLongsAsStringsWhenConfigured() {
    JacksonJsonCodec longs =
        new JacksonJsonCodec(JsonConfig.builder().writeLongAsString(true).build());
    assertEquals("{\"id\":\"7\",\"name\":\"nova\"}", text(longs.encode(new User(7, "nova"))));
    TypeRef<List<Long>> listType = new TypeRef<>() {};
    assertEquals("[\"1\",\"2\"]", text(longs.encode(List.of(1L, 2L))));
    assertEquals("{\"k\":\"9\"}", text(longs.encode(Map.of("k", 9L))));
    assertEquals(List.of(1L, 2L), longs.decode("[\"1\",2]".getBytes(), listType));
    assertEquals(
        new User(7, "nova"),
        longs.decode("{\"id\":\"7\",\"name\":\"nova\"}".getBytes(), User.class));
    assertEquals(
        new User(7, "nova"), longs.decode("{\"id\":7,\"name\":\"nova\"}".getBytes(), User.class));
  }

  @Test
  void customSerializersApplyAndOverrideBuiltIns() {
    JacksonJsonCodec custom =
        new JacksonJsonCodec(
            JsonConfig.builder()
                .writeLongAsString(true)
                .serializer(java.time.LocalDate.class, java.time.LocalDate::toString)
                .serializer(Long.class, v -> "n" + v)
                .build());
    assertEquals("\"2026-12-22\"", text(custom.encode(java.time.LocalDate.of(2026, 12, 22))));
    assertEquals("\"n5\"", text(custom.encode(5L)));
    record Mixed(java.time.LocalDate day, Long value) {}
    assertEquals(
        "{\"day\":\"2026-12-22\",\"value\":\"n5\"}",
        text(custom.encode(new Mixed(java.time.LocalDate.of(2026, 12, 22), 5L))));

    JacksonJsonCodec nulls =
        new JacksonJsonCodec(
            JsonConfig.builder().serializer(java.time.LocalDate.class, d -> null).build());
    assertEquals("null", text(nulls.encode(java.time.LocalDate.of(2026, 12, 22))));

    JacksonJsonCodec recursive =
        new JacksonJsonCodec(JsonConfig.builder().serializer(String.class, s -> "x" + s).build());
    NovaJsonException recursion =
        assertThrows(NovaJsonException.class, () -> recursive.encode("a"));
    assertEquals(NovaJsonException.Reason.ENCODE_FAILED, recursion.reason());

    JacksonJsonCodec failing =
        new JacksonJsonCodec(
            JsonConfig.builder()
                .serializer(
                    String.class,
                    s -> {
                      throw new IllegalStateException("boom");
                    })
                .build());
    NovaJsonException failure = assertThrows(NovaJsonException.class, () -> failing.encode("a"));
    assertEquals(NovaJsonException.Reason.ENCODE_FAILED, failure.reason());
  }

  private static String text(byte[] data) {
    return new String(data, java.nio.charset.StandardCharsets.UTF_8);
  }
}
