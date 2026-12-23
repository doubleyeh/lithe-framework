package io.lithe.data.mapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.MappingException;
import io.lithe.data.ResultRow;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DtoMappersTest {

  record UserDto(@DtoColumn("user_id") long id, String userName, BigDecimal amount, String note) {}

  static class UserBean {
    @DtoColumn("user_id")
    private long id;

    private String userName;
    private String note;
  }

  static class ConstructorDto {
    final long id;
    final String name;

    ConstructorDto(@DtoColumn("user_id") long id, @DtoColumn("user_name") String name) {
      this.id = id;
      this.name = name;
    }
  }

  record PrimitiveDto(int value) {}

  record UnsupportedDto(Object value) {}

  static final class FakeRow implements ResultRow {
    final Map<String, Object> values;

    FakeRow(Map<String, Object> values) {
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
      return ((Number) values.get(column)).longValue();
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
      return (BigDecimal) values.get(column);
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
      throw new UnsupportedOperationException();
    }

    @Override
    public String getString(int columnIndex) {
      throw new UnsupportedOperationException();
    }

    @Override
    public <T> T get(int columnIndex, Class<T> type) {
      throw new UnsupportedOperationException();
    }

    @Override
    public <T> T get(String column, Class<T> type) {
      Object value = values.get(column);
      if (value == null && type.isPrimitive()) {
        throw new MappingException("null primitive");
      }
      if (type == long.class) return (T) Long.valueOf(((Number) value).longValue());
      if (type == int.class) return (T) Integer.valueOf(((Number) value).intValue());
      return type.cast(value);
    }
  }

  @Test
  void mapsRecordsBeansAndExplicitConstructorsStrictly() {
    FakeRow row =
        new FakeRow(Map.of("user_id", 7L, "user_name", "alice", "amount", new BigDecimal("1.25")));
    UserDto dto = DtoMappers.record(UserDto.class).map(row);
    assertEquals(7L, dto.id());
    assertEquals("alice", dto.userName());
    assertEquals(new BigDecimal("1.25"), dto.amount());
    assertNull(dto.note());

    UserBean bean = DtoMappers.bean(UserBean.class).map(row);
    assertEquals(7L, bean.id);
    assertEquals("alice", bean.userName);
    assertNull(bean.note);

    ConstructorDto constructed =
        DtoMappers.constructor(ConstructorDto.class, long.class, String.class).map(row);
    assertEquals(7L, constructed.id);
    assertEquals("alice", constructed.name);
    assertTrue(DtoMappers.record(UserDto.class) == DtoMappers.record(UserDto.class));
  }

  @Test
  void failsOnNullPrimitiveUnknownFieldAndUnsupportedTypes() {
    FakeRow missing = new FakeRow(Map.of("value", 1));
    assertThrows(
        MappingException.class,
        () -> DtoMappers.record(PrimitiveDto.class).map(new FakeRow(Map.of())));
    assertThrows(MappingException.class, () -> DtoMappers.record(UnsupportedDto.class));
    assertThrows(MappingException.class, () -> DtoMappers.bean(String.class));
    assertThrows(MappingException.class, () -> DtoMappers.record(String.class));
  }
}
