package io.lithe.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Type;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonApiTest {

  @Test
  void configDefaultsAndValidation() {
    JsonConfig defaults = JsonConfig.builder().build();
    assertEquals(1024L * 1024L, defaults.maxInputSize());
    assertFalse(defaults.writeLongAsString());
    assertTrue(defaults.serializers().isEmpty());
    assertThrows(
        IllegalArgumentException.class, () -> JsonConfig.builder().maxInputSize(0).build());
    JsonConfig custom =
        JsonConfig.builder()
            .writeLongAsString(true)
            .serializer(java.time.LocalDate.class, java.time.LocalDate::toString)
            .build();
    assertTrue(custom.writeLongAsString());
    assertEquals(1, custom.serializers().size());
    assertThrows(
        UnsupportedOperationException.class,
        () -> custom.serializers().put(String.class, value -> value));
    assertThrows(NullPointerException.class, () -> JsonConfig.builder().serializer(null, v -> v));
    assertThrows(
        NullPointerException.class, () -> JsonConfig.builder().serializer(String.class, null));
  }

  @Test
  void typeRefCapturesGenericTypeAndClass() {
    TypeRef<List<String>> ref = new TypeRef<>() {};
    assertEquals("java.util.List<java.lang.String>", ref.type().getTypeName());
    Type classType = TypeRef.of(String.class).type();
    assertEquals(String.class, classType);
  }
}
