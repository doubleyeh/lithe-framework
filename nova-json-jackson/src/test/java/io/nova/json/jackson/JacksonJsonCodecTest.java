package io.nova.json.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.nova.json.JsonConfig;
import io.nova.json.NovaJsonException;
import io.nova.json.TypeRef;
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
}
