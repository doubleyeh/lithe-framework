package io.lithe.data.mapping;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.MappingException;
import io.lithe.data.ResultRow;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DtoMappersEdgeTest {

  enum Color {
    RED
  }

  record FullDto(
      @DtoColumn("id") long id,
      String name,
      int count,
      BigDecimal amount,
      boolean active,
      Color color,
      String note) {}

  record BlankColumnDto(@DtoColumn(" ") String userName) {}

  static class BeanWithFinal {
    private final String value = "x";
  }

  static class EmptyBean {
    static String s;
    transient String t;
  }

  static class BeanNoCtor {
    private String name;

    BeanNoCtor(String name) {
      this.name = name;
    }
  }

  static class CtorMissing {
    CtorMissing(String name) {}
  }

  static class CtorNoNames {
    CtorNoNames(String name) {}
  }

  static class CtorThrows {
    CtorThrows() {
      throw new IllegalStateException("ctor boom");
    }
  }

  static class CtorThrowsChecked {
    CtorThrowsChecked(@DtoColumn("a") String a) {
      throw new IllegalStateException("boom");
    }
  }

  static final class Row implements ResultRow {
    final Map<String, Object> values;
    boolean runtimeFailure;

    Row(Map<String, Object> values) {
      this.values = values;
    }

    @Override
    public boolean isNull(String column) {
      return values.get(column) == null;
    }

    @Override
    public Object getObject(String column) {
      return values.get(column);
    }

    @Override
    public String getString(String column) {
      return (String) values.get(column);
    }

    @Override
    public Byte getByte(String column) {
      return null;
    }

    @Override
    public Short getShort(String column) {
      return null;
    }

    @Override
    public Integer getInteger(String column) {
      return null;
    }

    @Override
    public Long getLong(String column) {
      return null;
    }

    @Override
    public Float getFloat(String column) {
      return null;
    }

    @Override
    public Double getDouble(String column) {
      return null;
    }

    @Override
    public BigDecimal getBigDecimal(String column) {
      return null;
    }

    @Override
    public Boolean getBoolean(String column) {
      return null;
    }

    @Override
    public byte[] getBytes(String column) {
      return null;
    }

    @Override
    public java.time.LocalDate getLocalDate(String column) {
      return null;
    }

    @Override
    public java.time.LocalTime getLocalTime(String column) {
      return null;
    }

    @Override
    public java.time.LocalDateTime getLocalDateTime(String column) {
      return null;
    }

    @Override
    public java.time.Instant getInstant(String column) {
      return null;
    }

    @Override
    public java.time.OffsetDateTime getOffsetDateTime(String column) {
      return null;
    }

    @Override
    public java.util.UUID getUuid(String column) {
      return null;
    }

    @Override
    public Object getObject(int columnIndex) {
      return null;
    }

    @Override
    public String getString(int columnIndex) {
      return null;
    }

    @Override
    public <T> T get(int columnIndex, Class<T> type) {
      return null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(String column, Class<T> type) {
      if (runtimeFailure) throw new IllegalStateException("row fail");
      Object value = values.get(column);
      if (value == null && type.isPrimitive()) throw new MappingException("null primitive");
      if (type == long.class || type == Long.class)
        return (T) (value == null ? null : Long.valueOf(((Number) value).longValue()));
      if (type == int.class || type == Integer.class)
        return (T) (value == null ? null : Integer.valueOf(((Number) value).intValue()));
      if (type == boolean.class || type == Boolean.class) return (T) (value == null ? null : value);
      return value == null ? null : (T) value;
    }
  }

  @Test
  void mapsAllSupportedTypesAndBlankColumnFallsBackToSnakeCase() {
    DtoMappers.clearCache();
    Row row =
        new Row(
            Map.of(
                "id",
                5L,
                "name",
                "n",
                "count",
                2,
                "amount",
                new BigDecimal("1.5"),
                "active",
                true,
                "color",
                Color.RED));
    FullDto dto = DtoMappers.record(FullDto.class).map(row);
    assertEquals(5L, dto.id());
    assertEquals("n", dto.name());
    assertEquals(2, dto.count());
    assertEquals(new BigDecimal("1.5"), dto.amount());
    assertTrue(dto.active());
    assertEquals(Color.RED, dto.color());
    assertNull(dto.note());

    BlankColumnDto blank =
        DtoMappers.record(BlankColumnDto.class).map(new Row(Map.of("user_name", "u")));
    assertEquals("u", blank.userName());
  }

  @Test
  void reportsAllMappingDefinitionErrors() {
    assertThrows(NullPointerException.class, () -> DtoMappers.record(null));
    assertThrows(NullPointerException.class, () -> DtoMappers.bean(null));
    assertThrows(NullPointerException.class, () -> DtoMappers.constructor(null));
    assertThrows(
        NullPointerException.class, () -> DtoMappers.constructor(FullDto.class, (Class<?>[]) null));
    assertThrows(MappingException.class, () -> DtoMappers.bean(BeanWithFinal.class));
    assertThrows(MappingException.class, () -> DtoMappers.bean(EmptyBean.class));
    assertThrows(MappingException.class, () -> DtoMappers.bean(BeanNoCtor.class));
    assertThrows(
        MappingException.class, () -> DtoMappers.constructor(CtorMissing.class, int.class));
    assertThrows(MappingException.class, () -> DtoMappers.record(UnsupportedBean.class));
  }

  static class UnsupportedBean {
    static String ok = "x";
    Object bad;
  }

  @Test
  void mapsBeansAndConstructorsAndWrapsRuntimeFailures() {
    assertThrows(
        MappingException.class,
        () -> DtoMappers.record(PrimitiveRecord.class).map(new Row(Map.of())));
    Row failing = new Row(Map.of());
    failing.runtimeFailure = true;
    assertThrows(MappingException.class, () -> DtoMappers.record(NamedRecord.class).map(failing));
    assertThrows(
        MappingException.class,
        () ->
            DtoMappers.constructor(CtorThrowsChecked.class, String.class)
                .map(new Row(Map.of("a", "x"))));
    DtoMappers.clearCache();
    assertNotNull(DtoMappers.record(NamedRecord.class));
  }

  record PrimitiveRecord(int value) {}

  record NamedRecord(String name) {}

  static class BeanOk {
    private String userName;
    static String ignored = "x";
    transient String skipped;
  }

  @Test
  void mapsBeanFields() {
    BeanOk bean = DtoMappers.bean(BeanOk.class).map(new Row(Map.of("user_name", "bob")));
    assertEquals("bob", bean.userName);
  }
}
