package io.lithe.json.jackson;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.json.JsonConfig;
import io.lithe.json.NovaJsonException;
import io.lithe.json.TypeRef;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonCodecEdgeTest {

  @Test
  void encodeAndDecodeFailureBranches() {
    JacksonJsonCodec codec = new JacksonJsonCodec(JsonConfig.builder().build());
    // self-referencing object -> encode failure
    List<Object> loop = new ArrayList<>();
    loop.add(loop);
    NovaJsonException encodeEx = assertThrows(NovaJsonException.class, () -> codec.encode(loop));
    assertEquals(NovaJsonException.Reason.ENCODE_FAILED, encodeEx.reason());

    assertEquals(
        NovaJsonException.Reason.INPUT_TOO_LARGE,
        assertThrows(
                NovaJsonException.class,
                () ->
                    new JacksonJsonCodec(JsonConfig.builder().maxInputSize(2).build())
                        .decode("long".getBytes(StandardCharsets.UTF_8), String.class))
            .reason());
    assertEquals(
        NovaJsonException.Reason.MALFORMED_JSON,
        assertThrows(
                NovaJsonException.class,
                () -> codec.decode("not-json".getBytes(StandardCharsets.UTF_8), Map.class))
            .reason());
    assertThrows(
        NovaJsonException.class,
        () -> codec.decode("   ".getBytes(StandardCharsets.UTF_8), Map.class));
    assertEquals(
        NovaJsonException.Reason.TYPE_MISMATCH,
        assertThrows(
                NovaJsonException.class,
                () -> codec.decode("{\"a\":1}".getBytes(StandardCharsets.UTF_8), Integer.class))
            .reason());
    record Missing(String a, String b) {}
    assertEquals(
        NovaJsonException.Reason.MALFORMED_JSON,
        assertThrows(
                NovaJsonException.class,
                () -> codec.decode("{\"a\":".getBytes(StandardCharsets.UTF_8), Missing.class))
            .reason());
    assertNotNull(
        codec.decode(
            "{\"a\":1}".getBytes(StandardCharsets.UTF_8), new TypeRef<Map<String, Object>>() {}));
    assertEquals("x", codec.decode("\"x\"".getBytes(StandardCharsets.UTF_8), String.class));
  }
}
