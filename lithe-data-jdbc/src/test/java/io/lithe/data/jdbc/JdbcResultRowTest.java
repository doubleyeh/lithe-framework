package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.MappingException;
import io.lithe.data.TypeHandlerRegistry;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JdbcResultRowTest {

  enum Color {
    RED,
    BLUE
  }

  private static JdbcResultRow row(Map<String, Object> values) {
    List<String> names = List.copyOf(values.keySet());
    ResultSetMetaData metadata =
        (ResultSetMetaData)
            Proxy.newProxyInstance(
                JdbcResultRowTest.class.getClassLoader(),
                new Class<?>[] {ResultSetMetaData.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getColumnCount" -> names.size();
                      case "getColumnLabel", "getColumnName" -> names.get((Integer) a[0] - 1);
                      default -> null;
                    });
    ResultSet rs =
        (ResultSet)
            Proxy.newProxyInstance(
                JdbcResultRowTest.class.getClassLoader(),
                new Class<?>[] {ResultSet.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getObject" -> values.get(names.get((Integer) a[0] - 1));
                      case "wasNull" -> false;
                      case "getTimestamp" -> {
                        Object v = values.get(names.get((Integer) a[0] - 1));
                        if (v instanceof Timestamp ts) yield ts;
                        if (v instanceof LocalDateTime dt) yield Timestamp.valueOf(dt);
                        yield v;
                      }
                      default -> null;
                    });
    return new JdbcResultRow(rs, ColumnResolver.of(metadata), null);
  }

  @Test
  void readsBasicTypesAndNulls() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("str", "hello");
    values.put("raw", "bytes".getBytes());
    values.put("num", 42);
    values.put("none", null);
    values.put("dec", new BigDecimal("12.50"));
    values.put("bool", true);
    values.put("bin", new byte[] {1, 2, 3});
    values.put("date", LocalDate.of(2026, 1, 2));
    values.put("time", LocalTime.of(3, 4, 5));
    values.put("dt", LocalDateTime.of(2026, 1, 2, 3, 4, 5));
    values.put("ts", Timestamp.valueOf("2026-01-02 03:04:05"));
    values.put("uuid", UUID.fromString("123e4567-e89b-12d3-a456-426614174000"));
    values.put(
        "uuidBytes",
        new byte[] {
          0x12,
          0x3e,
          0x45,
          0x67,
          (byte) 0xe8,
          (byte) 0x9b,
          0x12,
          (byte) 0xd3,
          (byte) 0xa4,
          0x56,
          0x42,
          0x66,
          0x14,
          0x17,
          0x40,
          0x00
        });
    values.put("enum", "RED");
    values.put("off", OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC));
    JdbcResultRow row = row(values);

    assertEquals("hello", row.getString("str"));
    assertEquals("bytes", row.getString("raw"));
    assertEquals("42", row.getString("num"));
    assertNull(row.getString("none"));
    assertTrue(row.isNull("none"));
    assertEquals(42, row.getObject("num"));

    assertEquals((byte) 42, row.getByte("num"));
    assertEquals((short) 42, row.getShort("num"));
    assertEquals(42, row.getInteger("num"));
    assertEquals(42L, row.getLong("num"));
    assertEquals(new BigDecimal("12.50"), row.getBigDecimal("dec"));
    assertEquals(new BigDecimal("42"), row.getBigDecimal("num"));
    assertEquals(true, row.getBoolean("bool"));
    assertArrayEquals(new byte[] {1, 2, 3}, row.getBytes("bin"));
    assertEquals(LocalDate.of(2026, 1, 2), row.getLocalDate("date"));
    assertEquals(LocalTime.of(3, 4, 5), row.getLocalTime("time"));
    assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5), row.getLocalDateTime("dt"));
    assertEquals(Timestamp.valueOf("2026-01-02 03:04:05").toInstant(), row.getInstant("ts"));
    assertNull(row.getInstant("none"));
    assertEquals(
        OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC), row.getOffsetDateTime("off"));
    assertEquals(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"), row.getUuid("uuid"));
    assertEquals(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"), row.getUuid("uuidBytes"));
    assertNull(row.getByte("none"));
    assertNull(row.getShort("none"));
    assertNull(row.getInteger("none"));
    assertNull(row.getLong("none"));
    assertNull(row.getFloat("none"));
    assertNull(row.getDouble("none"));
    assertNull(row.getBigDecimal("none"));
    assertNull(row.getBoolean("none"));
    assertNull(row.getBytes("none"));
    assertNull(row.getLocalDate("none"));
    assertNull(row.getLocalTime("none"));
    assertNull(row.getLocalDateTime("none"));
    assertNull(row.getOffsetDateTime("none"));
    assertNull(row.getUuid("none"));
  }

  @Test
  void convertsNumericAndDateVariants() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("bd", new BigDecimal("1.5"));
    values.put("f", 1.5f);
    values.put("d", 1.5d);
    values.put("s", "1.5");
    values.put("i", 2);
    values.put("big", new BigInteger("9007199254740993"));
    values.put("ld", LocalDate.of(2026, 1, 2));
    values.put("dt", LocalDateTime.of(2026, 1, 2, 3, 4, 5));
    values.put("sqlDate", java.sql.Date.valueOf("2026-01-02"));
    values.put("sqlTime", java.sql.Time.valueOf("03:04:05"));
    values.put("sqlTs", Timestamp.valueOf("2026-01-02 03:04:05"));
    values.put("inst", Instant.parse("2026-01-02T03:04:05Z"));
    values.put("btrue", "TRUE");
    values.put("bfalse", "false");
    values.put("b1", "1");
    values.put("b0", "0");
    values.put("bnum", 3);
    values.put("uuidStr", "123e4567-e89b-12d3-a456-426614174000");
    JdbcResultRow row = row(values);

    assertEquals(1.5f, row.getFloat("bd"));
    assertEquals(1.5f, row.getFloat("f"));
    assertEquals(1.5f, row.getFloat("s"));
    assertEquals(1.5d, row.getDouble("bd"));
    assertEquals(1.5d, row.getDouble("d"));
    assertEquals(1.5d, row.getDouble("s"));
    assertEquals(2L, row.getLong("i"));
    assertEquals(9007199254740993L, row.getLong("big"));
    assertEquals(LocalDate.of(2026, 1, 2), row.getLocalDate("sqlDate"));
    assertEquals(LocalDate.of(2026, 1, 2), row.getLocalDate("dt"));
    assertEquals(LocalTime.of(3, 4, 5), row.getLocalTime("sqlTime"));
    assertEquals(LocalTime.of(3, 4, 5), row.getLocalTime("dt"));
    assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5), row.getLocalDateTime("sqlTs"));
    assertEquals(LocalDateTime.of(2026, 1, 2, 0, 0), row.getLocalDateTime("ld"));
    assertEquals(
        Timestamp.valueOf("2026-01-02 03:04:05").toInstant().atOffset(ZoneOffset.UTC),
        row.getOffsetDateTime("sqlTs"));
    assertEquals(
        OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC), row.getOffsetDateTime("dt"));
    assertEquals(
        OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC), row.getOffsetDateTime("inst"));
    assertEquals(Boolean.TRUE, row.getBoolean("btrue"));
    assertEquals(Boolean.FALSE, row.getBoolean("bfalse"));
    assertEquals(Boolean.TRUE, row.getBoolean("b1"));
    assertEquals(Boolean.FALSE, row.getBoolean("b0"));
    assertEquals(Boolean.TRUE, row.getBoolean("bnum"));
    assertEquals(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"), row.getUuid("uuidStr"));
  }

  @Test
  void rejectsInvalidConversions() {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("bigNum", 999);
    values.put("bigShort", 40000);
    values.put("frac", new BigDecimal("1.5"));
    values.put("badNum", "not-a-number");
    values.put("badDec", "abc");
    values.put("badBool", "maybe");
    values.put("notBin", "text");
    values.put("notDate", "x");
    values.put("notTime", "x");
    values.put("notDt", "x");
    values.put("notOff", "x");
    values.put("badUuid", "nope");
    values.put("str", "hello");
    values.put("enum", "GREEN");
    JdbcResultRow row = row(values);

    assertThrows(MappingException.class, () -> row.getByte("bigNum"));
    assertThrows(MappingException.class, () -> row.getShort("bigShort"));
    assertThrows(MappingException.class, () -> row.getLong("frac"));
    assertThrows(MappingException.class, () -> row.getLong("badNum"));
    assertThrows(MappingException.class, () -> row.getLong("badBool"));
    assertThrows(MappingException.class, () -> row.getFloat("badNum"));
    assertThrows(MappingException.class, () -> row.getFloat("badBool"));
    assertThrows(MappingException.class, () -> row.getDouble("badNum"));
    assertThrows(MappingException.class, () -> row.getDouble("badBool"));
    assertThrows(MappingException.class, () -> row.getBigDecimal("badDec"));
    assertThrows(MappingException.class, () -> row.getBigDecimal("badBool"));
    assertThrows(MappingException.class, () -> row.getBoolean("badBool"));
    assertThrows(MappingException.class, () -> row.getBytes("notBin"));
    assertThrows(MappingException.class, () -> row.getLocalDate("notDate"));
    assertThrows(MappingException.class, () -> row.getLocalTime("notTime"));
    assertThrows(MappingException.class, () -> row.getLocalDateTime("notDt"));
    assertThrows(MappingException.class, () -> row.getOffsetDateTime("notOff"));
    assertThrows(MappingException.class, () -> row.getUuid("badUuid"));
    assertThrows(MappingException.class, () -> row.get("enum", Color.class));
    assertThrows(MappingException.class, () -> row.get("str", Color.class));
    assertThrows(MappingException.class, () -> row.get("str", StringBuilder.class));
  }

  @Test
  void typedGetUsesRegisteredHandlersAndSupportedTypes() {
    TypeHandlerRegistry registry = new TypeHandlerRegistry();
    registry.register(
        StringBuilder.class,
        new io.lithe.data.TypeHandler<StringBuilder>() {
          @Override
          public StringBuilder read(io.lithe.data.ResultRow r, String column) {
            return new StringBuilder(r.getString(column));
          }

          @Override
          public void bind(io.lithe.data.ParameterBinder binder, StringBuilder value) {
            binder.bind(value.toString());
          }
        });
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("str", "hello");
    values.put("num", 7);
    values.put("dec", new BigDecimal("2.5"));
    values.put("bin", new byte[] {9});
    values.put("date", LocalDate.of(2026, 1, 2));
    values.put("time", LocalTime.of(3, 4, 5));
    values.put("dt", LocalDateTime.of(2026, 1, 2, 3, 4, 5));
    values.put("ts", Timestamp.valueOf("2026-01-02 03:04:05"));
    values.put("off", OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC));
    values.put("uuid", UUID.fromString("123e4567-e89b-12d3-a456-426614174000"));
    values.put("enum", "RED");
    values.put("none", null);
    JdbcResultRow row = row(values);

    assertEquals("hello", row.get("str", String.class));
    assertEquals((byte) 7, row.get("num", Byte.class));
    assertEquals((short) 7, row.get("num", Short.class));
    assertEquals(7, row.get("num", Integer.class));
    assertEquals(7L, row.get("num", Long.class));
    assertEquals(2.5f, row.get("dec", Float.class));
    assertEquals(2.5d, row.get("dec", Double.class));
    assertEquals(new BigDecimal("2.5"), row.get("dec", BigDecimal.class));
    assertEquals(true, row.get("num", Boolean.class));
    assertArrayEquals(new byte[] {9}, row.get("bin", byte[].class));
    assertEquals(LocalDate.of(2026, 1, 2), row.get("date", LocalDate.class));
    assertEquals(LocalTime.of(3, 4, 5), row.get("time", LocalTime.class));
    assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5), row.get("dt", LocalDateTime.class));
    assertEquals(
        Timestamp.valueOf("2026-01-02 03:04:05").toInstant(), row.get("ts", Instant.class));
    assertEquals(
        OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC),
        row.get("off", OffsetDateTime.class));
    assertEquals(
        UUID.fromString("123e4567-e89b-12d3-a456-426614174000"), row.get("uuid", UUID.class));
    assertEquals(Color.RED, row.get("enum", Color.class));
    assertNull(row.get("none", Color.class));

    // custom handler
    Map<String, Object> more = new LinkedHashMap<>();
    more.put("a", "x");
    more.put("b", 5);
    List<String> names = List.copyOf(more.keySet());
    ResultSetMetaData metadata =
        (ResultSetMetaData)
            Proxy.newProxyInstance(
                JdbcResultRowTest.class.getClassLoader(),
                new Class<?>[] {ResultSetMetaData.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getColumnCount" -> 2;
                      case "getColumnLabel" -> names.get((Integer) a[0] - 1);
                      default -> null;
                    });
    ResultSet rs =
        (ResultSet)
            Proxy.newProxyInstance(
                JdbcResultRowTest.class.getClassLoader(),
                new Class<?>[] {ResultSet.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getObject" -> more.get(names.get((Integer) a[0] - 1));
                      case "wasNull" -> false;
                      default -> null;
                    });
    JdbcResultRow custom = new JdbcResultRow(rs, ColumnResolver.of(metadata), registry);
    assertEquals("x!", custom.get("a", StringBuilder.class).append("!").toString());
    assertEquals("x", custom.getObject(1));
    assertEquals("x", custom.getString(1));
    assertEquals(5, custom.get(2, Integer.class));
  }
}
