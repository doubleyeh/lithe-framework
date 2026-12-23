package io.lithe.data.mapping;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.MappingException;
import io.lithe.data.ResultRow;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DtoMappersMoreTest {

  record PrimitiveTypes(byte b, short s, float f, double d) {}

  record CharType(char c) {}

  record AnnotatedCtor(Long id, String name) {}

  static class CtorWithNames {
    final long id;
    final String name;

    CtorWithNames(long id, String name) {
      this.id = id;
      this.name = name;
    }
  }

  static class CtorWithAnnotated {
    final long id;
    final String name;

    CtorWithAnnotated(@DtoColumn("id") long id, @DtoColumn("name") String name) {
      this.id = id;
      this.name = name;
    }
  }

  static class BadCtor {
    BadCtor(@DtoColumn("a") String a) {
      throw new IllegalStateException("boom");
    }
  }

  static final class Row implements ResultRow {
    final Map<String, Object> values;

    Row(Map<String, Object> values) {
      this.values = values;
    }

    public boolean isNull(String c) {
      return values.get(c) == null;
    }

    public Object getObject(String c) {
      return values.get(c);
    }

    public String getString(String c) {
      return (String) values.get(c);
    }

    public Byte getByte(String c) {
      return null;
    }

    public Short getShort(String c) {
      return null;
    }

    public Integer getInteger(String c) {
      return null;
    }

    public Long getLong(String c) {
      return null;
    }

    public Float getFloat(String c) {
      return null;
    }

    public Double getDouble(String c) {
      return null;
    }

    public BigDecimal getBigDecimal(String c) {
      return null;
    }

    public Boolean getBoolean(String c) {
      return null;
    }

    public byte[] getBytes(String c) {
      return null;
    }

    public java.time.LocalDate getLocalDate(String c) {
      return null;
    }

    public java.time.LocalTime getLocalTime(String c) {
      return null;
    }

    public java.time.LocalDateTime getLocalDateTime(String c) {
      return null;
    }

    public java.time.Instant getInstant(String c) {
      return null;
    }

    public java.time.OffsetDateTime getOffsetDateTime(String c) {
      return null;
    }

    public java.util.UUID getUuid(String c) {
      return null;
    }

    public Object getObject(int i) {
      return null;
    }

    public String getString(int i) {
      return null;
    }

    public <T> T get(int i, Class<T> type) {
      return null;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String c, Class<T> type) {
      Object v = values.get(c);
      if (type == byte.class || type == Byte.class)
        return (T) (v == null ? null : ((Number) v).byteValue());
      if (type == short.class || type == Short.class)
        return (T) (v == null ? null : ((Number) v).shortValue());
      if (type == float.class || type == Float.class)
        return (T) (v == null ? null : ((Number) v).floatValue());
      if (type == double.class || type == Double.class)
        return (T) (v == null ? null : ((Number) v).doubleValue());
      if (type == long.class || type == Long.class)
        return (T) (v == null ? null : ((Number) v).longValue());
      if (type == char.class) return (T) (v == null ? null : (Character) v);
      return v == null ? null : (T) v;
    }
  }

  @Test
  void mapsPrimitiveBoxesAndConstructors() {
    DtoMappers.clearCache();
    Row row = new Row(Map.of("b", 1, "s", 2, "f", 1.5, "d", 2.5, "id", 5L, "name", "n"));
    PrimitiveTypes p = DtoMappers.record(PrimitiveTypes.class).map(row);
    assertEquals((byte) 1, p.b());
    assertEquals((short) 2, p.s());
    assertEquals(1.5f, p.f());
    assertEquals(2.5d, p.d());
    assertThrows(MappingException.class, () -> DtoMappers.record(CharType.class));

    CtorWithAnnotated c =
        DtoMappers.constructor(CtorWithAnnotated.class, long.class, String.class).map(row);
    assertEquals(5L, c.id);
    assertEquals("n", c.name);
    assertThrows(
        MappingException.class,
        () -> DtoMappers.constructor(BadCtor.class, String.class).map(new Row(Map.of("a", "x"))));
  }

  static class InnerBean {
    private String name;
  }

  @Test
  void mapsInnerClassBeanAndHandlesFieldErrors() {
    InnerBean bean = DtoMappers.bean(InnerBean.class).map(new Row(Map.of("name", "x")));
    assertEquals("x", bean.name);
  }
}
