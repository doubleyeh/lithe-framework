package io.nova.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Type;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonApiTest {

  @Test
  void configDefaultsAndValidation() {
    assertEquals(1024L * 1024L, JsonConfig.builder().build().maxInputSize());
    assertThrows(
        IllegalArgumentException.class, () -> JsonConfig.builder().maxInputSize(0).build());
  }

  @Test
  void typeRefCapturesGenericTypeAndClass() {
    TypeRef<List<String>> ref = new TypeRef<>() {};
    assertEquals("java.util.List<java.lang.String>", ref.type().getTypeName());
    Type classType = TypeRef.of(String.class).type();
    assertEquals(String.class, classType);
  }
}
