package io.lithe.json.jackson;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.json.JsonConfig;
import io.lithe.json.LitheJsonException;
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
    LitheJsonException encodeEx = assertThrows(LitheJsonException.class, () -> codec.encode(loop));
    assertEquals(LitheJsonException.Reason.ENCODE_FAILED, encodeEx.reason());

    assertEquals(
        LitheJsonException.Reason.INPUT_TOO_LARGE,
        assertThrows(
                LitheJsonException.class,
                () ->
                    new JacksonJsonCodec(JsonConfig.builder().maxInputSize(2).build())
                        .decode("long".getBytes(StandardCharsets.UTF_8), String.class))
            .reason());
    assertEquals(
        LitheJsonException.Reason.MALFORMED_JSON,
        assertThrows(
                LitheJsonException.class,
                () -> codec.decode("not-json".getBytes(StandardCharsets.UTF_8), Map.class))
            .reason());
    assertThrows(
        LitheJsonException.class,
        () -> codec.decode("   ".getBytes(StandardCharsets.UTF_8), Map.class));
    assertEquals(
        LitheJsonException.Reason.TYPE_MISMATCH,
        assertThrows(
                LitheJsonException.class,
                () -> codec.decode("{\"a\":1}".getBytes(StandardCharsets.UTF_8), Integer.class))
            .reason());
    record Missing(String a, String b) {}
    assertEquals(
        LitheJsonException.Reason.MALFORMED_JSON,
        assertThrows(
                LitheJsonException.class,
                () -> codec.decode("{\"a\":".getBytes(StandardCharsets.UTF_8), Missing.class))
            .reason());
    assertNotNull(
        codec.decode(
            "{\"a\":1}".getBytes(StandardCharsets.UTF_8), new TypeRef<Map<String, Object>>() {}));
    assertEquals("x", codec.decode("\"x\"".getBytes(StandardCharsets.UTF_8), String.class));
  }
}
