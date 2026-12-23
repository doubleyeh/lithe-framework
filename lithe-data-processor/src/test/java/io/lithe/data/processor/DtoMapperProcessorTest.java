package io.lithe.data.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.MappingException;
import io.lithe.data.ResultRow;
import io.lithe.data.RowMapper;
import io.lithe.data.mapping.Dto;
import io.lithe.data.mapping.DtoMappers;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DtoMapperProcessorTest {

  @TempDir Path tempDir;

  private record Result(boolean success, String diagnostics, Path classes, Path generated) {}

  private Result compile(String relative, String source) throws Exception {
    Path src = tempDir.resolve("src");
    Path file = src.resolve(relative);
    Files.createDirectories(file.getParent());
    Files.writeString(file, source, StandardCharsets.UTF_8);
    Path work = tempDir.resolve("work-" + System.nanoTime());
    Path classes = work.resolve("classes");
    Path generated = work.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<JavaFileObject> units = new java.util.ArrayList<>();
      for (Path sourceFile :
          Files.walk(src).filter(path -> path.toString().endsWith(".java")).toList()) {
        manager.getJavaFileObjects(sourceFile.toFile()).forEach(units::add);
      }
      List<String> options =
          List.of("-classpath", classpath(), "-d", classes.toString(), "-s", generated.toString());
      JavaCompiler.CompilationTask task =
          compiler.getTask(null, manager, diagnostics, options, null, units);
      task.setProcessors(List.of(new DtoMapperProcessor()));
      success = task.call();
    }
    StringBuilder text = new StringBuilder();
    for (Diagnostic<?> diagnostic : diagnostics.getDiagnostics()) {
      text.append(diagnostic.getMessage(null)).append('\n');
    }
    return new Result(success, text.toString(), classes, generated);
  }

  private static String classpath() throws Exception {
    Set<Path> jars = new LinkedHashSet<>();
    for (Class<?> type :
        List.of(
            Dto.class,
            DtoMappers.class,
            ResultRow.class,
            RowMapper.class,
            MappingException.class,
            io.lithe.common.LitheException.class)) {
      jars.add(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()));
    }
    StringBuilder path = new StringBuilder();
    for (Path jar : jars) {
      if (path.length() > 0) {
        path.append(java.io.File.pathSeparatorChar);
      }
      path.append(jar);
    }
    return path.toString();
  }

  private void assertFails(String source, String messageFragment) throws Exception {
    Result result = compile("com/example/Bad.java", source);
    assertFalse(result.success(), "expected failure: " + result.diagnostics());
    assertTrue(
        result.diagnostics().contains(messageFragment),
        "expected '" + messageFragment + "' in: " + result.diagnostics());
  }

  @Test
  void generatesAndLoadsRecordBeanAndConstructorMappers() throws Exception {
    String source =
        """
        package com.example;
        import io.lithe.data.mapping.*;
        public class Models {
          public enum Color { RED, BLUE }
          @Dto
          public record UserView(
              @DtoColumn("user_id") long id,
              String userName,
              Color color,
              java.time.LocalDateTime createTime,
              byte[] avatar) {}

          @Dto
          public static class BeanDto {
            private long id;
            private String userName;
            @DtoColumn("active_flag") private boolean active;
            public BeanDto() {}
            public void setId(long id) { this.id = id; }
            public void setUserName(String userName) { this.userName = userName; }
            public void setActive(boolean active) { this.active = active; }
            public long getId() { return id; }
            public String getUserName() { return userName; }
            public boolean isActive() { return active; }
          }

          @Dto
          public static final class CtorDto {
            private final long id;
            private final String userName;
            public CtorDto(@DtoColumn("user_id") long id, @DtoColumn("user_name") String userName) {
              this.id = id;
              this.userName = userName;
            }
            public long getId() { return id; }
            public String getUserName() { return userName; }
          }

          @Dto
          public static class PublicFieldBean {
            public String label;
            public int count;
            public PublicFieldBean() {}
          }
        }
        """;
    Result result = compile("com/example/Models.java", source);
    assertTrue(result.success(), result.diagnostics());

    String index =
        Files.readString(result.classes().resolve("META-INF/lithe/data/dto-mappers.index"));
    assertTrue(index.contains("com.example.Models_UserView_LitheDtoMapper"), index);
    assertTrue(index.contains("com.example.Models_BeanDto_LitheDtoMapper"), index);
    assertTrue(index.contains("com.example.Models_CtorDto_LitheDtoMapper"), index);
    assertTrue(index.contains("com.example.Models_PublicFieldBean_LitheDtoMapper"), index);
    String generated =
        Files.readString(
            result.generated().resolve("com/example/Models_UserView_LitheDtoMapper.java"));
    assertTrue(generated.contains("DtoMapperSupport.read"), generated);
    assertTrue(generated.contains("Kind.RECORD"), generated);

    DtoMappers.clearCache();
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {result.classes().toUri().toURL()}, getClass().getClassLoader())) {
      Class<?> userView = Class.forName("com.example.Models$UserView", true, loader);
      Class<?> colorType = Class.forName("com.example.Models$Color", true, loader);
      @SuppressWarnings({"unchecked", "rawtypes"})
      Object red = Enum.valueOf((Class<? extends Enum>) colorType, "RED");
      LocalDateTime now = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
      byte[] avatar = new byte[] {1, 2, 3};
      Row row =
          new Row(
              Map.of(
                  "user_id",
                  7L,
                  "user_name",
                  "alice",
                  "color",
                  red,
                  "create_time",
                  now,
                  "avatar",
                  avatar));
      RowMapper<?> mapper = DtoMappers.record(userView);
      Object dto = mapper.map(row);
      assertEquals(7L, invoke(dto, "id"));
      assertEquals("alice", invoke(dto, "userName"));
      assertEquals(red, invoke(dto, "color"));
      assertEquals(now, invoke(dto, "createTime"));
      assertEquals(avatar, invoke(dto, "avatar"));
      assertThrows(
          MappingException.class,
          () ->
              mapper.map(
                  new Row(
                      Map.of(
                          "user_name",
                          "alice",
                          "color",
                          red,
                          "create_time",
                          now,
                          "avatar",
                          avatar))));

      Class<?> beanType = Class.forName("com.example.Models$BeanDto", true, loader);
      Object bean =
          DtoMappers.bean(beanType)
              .map(new Row(Map.of("id", 9L, "user_name", "bob", "active_flag", true)));
      assertEquals(9L, invoke(bean, "getId"));
      assertEquals("bob", invoke(bean, "getUserName"));
      assertEquals(true, invoke(bean, "isActive"));

      Class<?> ctorType = Class.forName("com.example.Models$CtorDto", true, loader);
      Object ctor =
          DtoMappers.constructor(ctorType, long.class, String.class)
              .map(new Row(Map.of("user_id", 11L, "user_name", "carol")));
      assertEquals(11L, invoke(ctor, "getId"));
      assertEquals("carol", invoke(ctor, "getUserName"));

      Class<?> publicBeanType = Class.forName("com.example.Models$PublicFieldBean", true, loader);
      Object publicBean =
          DtoMappers.bean(publicBeanType).map(new Row(Map.of("label", "x", "count", 3)));
      assertEquals("x", publicBeanType.getField("label").get(publicBean));
      assertEquals(3, publicBeanType.getField("count").get(publicBean));
    }
  }

  @Test
  void generatedMappersSupportAllScalarTypesAndRejectNullPrimitive() throws Exception {
    String source =
        """
        package com.example;
        import io.lithe.data.mapping.*;
        @Dto
        public record Scalars(
            byte b,
            short s,
            int i,
            long l,
            float f,
            double d,
            boolean bool,
            Byte boxedByte,
            java.lang.String text,
            java.math.BigDecimal amount,
            java.time.LocalDate date,
            java.time.LocalTime time,
            java.time.LocalDateTime dateTime,
            java.time.Instant instant,
            java.time.OffsetDateTime offset,
            java.util.UUID uuid) {}
        """;
    Result result = compile("com/example/Scalars.java", source);
    assertTrue(result.success(), result.diagnostics());
    DtoMappers.clearCache();
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {result.classes().toUri().toURL()}, getClass().getClassLoader())) {
      Class<?> scalars = Class.forName("com.example.Scalars", true, loader);
      LocalDate date = LocalDate.of(2026, 1, 2);
      LocalTime time = LocalTime.of(3, 4);
      LocalDateTime dateTime = LocalDateTime.of(2026, 1, 2, 3, 4);
      Instant instant = Instant.parse("2026-01-02T03:04:05Z");
      OffsetDateTime offset = OffsetDateTime.parse("2026-01-02T03:04:05+08:00");
      UUID uuid = UUID.randomUUID();
      Row row =
          new Row(
              Map.ofEntries(
                  Map.entry("b", (byte) 1),
                  Map.entry("s", (short) 2),
                  Map.entry("i", 3),
                  Map.entry("l", 4L),
                  Map.entry("f", 5.5f),
                  Map.entry("d", 6.5d),
                  Map.entry("bool", true),
                  Map.entry("boxed_byte", (byte) 7),
                  Map.entry("text", "t"),
                  Map.entry("amount", new BigDecimal("1.25")),
                  Map.entry("date", date),
                  Map.entry("time", time),
                  Map.entry("date_time", dateTime),
                  Map.entry("instant", instant),
                  Map.entry("offset", offset),
                  Map.entry("uuid", uuid)));
      Object dto = DtoMappers.record(scalars).map(row);
      assertEquals((byte) 1, invoke(dto, "b"));
      assertEquals((short) 2, invoke(dto, "s"));
      assertEquals(3, invoke(dto, "i"));
      assertEquals(4L, invoke(dto, "l"));
      assertEquals(5.5f, invoke(dto, "f"));
      assertEquals(6.5d, invoke(dto, "d"));
      assertEquals(true, invoke(dto, "bool"));
      assertEquals((byte) 7, invoke(dto, "boxedByte"));
      assertEquals("t", invoke(dto, "text"));
      assertEquals(new BigDecimal("1.25"), invoke(dto, "amount"));
      assertEquals(date, invoke(dto, "date"));
      assertEquals(time, invoke(dto, "time"));
      assertEquals(dateTime, invoke(dto, "dateTime"));
      assertEquals(instant, invoke(dto, "instant"));
      assertEquals(offset, invoke(dto, "offset"));
      assertEquals(uuid, invoke(dto, "uuid"));
      assertThrows(
          MappingException.class,
          () ->
              DtoMappers.record(scalars)
                  .map(
                      new Row(
                          Map.ofEntries(
                              Map.entry("s", (short) 2),
                              Map.entry("i", 3),
                              Map.entry("l", 4L),
                              Map.entry("f", 5.5f),
                              Map.entry("d", 6.5d),
                              Map.entry("bool", true),
                              Map.entry("boxed_byte", (byte) 7),
                              Map.entry("text", "t"),
                              Map.entry("amount", new BigDecimal("1.25")),
                              Map.entry("date", date),
                              Map.entry("time", time),
                              Map.entry("date_time", dateTime),
                              Map.entry("instant", instant),
                              Map.entry("offset", offset),
                              Map.entry("uuid", uuid)))));
    }
  }

  @Test
  void reportsDtoMappingErrors() throws Exception {
    assertFails(
        """
        package com.example;
        import io.lithe.data.mapping.*;
        @Dto public interface Bad {}
        """,
        "can only be applied to a record or class");
    assertFails(
        """
        package com.example;
        import io.lithe.data.mapping.*;
        @Dto public record Bad(Object value) {}
        """,
        "unsupported DTO field type java.lang.Object for value");
    assertFails(
        """
        package com.example;
        import io.lithe.data.mapping.*;
        @Dto public class Bad {
          private String name;
          public Bad() {}
        }
        """,
        "private field has no setter");
    assertFails(
        """
        package com.example;
        import io.lithe.data.mapping.*;
        @Dto public class Bad {
          private final String name = "x";
          public Bad() {}
        }
        """,
        "field must not be final");
    assertFails(
        """
        package com.example;
        import io.lithe.data.mapping.*;
        @Dto public class Bad {
          public Bad(String a) {}
          public Bad(String a, String b) {}
        }
        """,
        "must have a no-arg constructor or a single constructor");
    assertFails(
        """
        package com.example;
        import io.lithe.data.mapping.*;
        @Dto public class Bad {
          private Bad() {}
          public void work() {}
        }
        """,
        "no-arg constructor must not be private");
  }

  private static Object invoke(Object target, String method) throws Exception {
    Method found = target.getClass().getMethod(method);
    return found.invoke(target);
  }

  private static final class Row implements ResultRow {
    private final Map<String, Object> values;

    private Row(Map<String, Object> values) {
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
      return (Byte) values.get(column);
    }

    @Override
    public Short getShort(String column) {
      return (Short) values.get(column);
    }

    @Override
    public Integer getInteger(String column) {
      return (Integer) values.get(column);
    }

    @Override
    public Long getLong(String column) {
      return (Long) values.get(column);
    }

    @Override
    public Float getFloat(String column) {
      return (Float) values.get(column);
    }

    @Override
    public Double getDouble(String column) {
      return (Double) values.get(column);
    }

    @Override
    public BigDecimal getBigDecimal(String column) {
      return (BigDecimal) values.get(column);
    }

    @Override
    public Boolean getBoolean(String column) {
      return (Boolean) values.get(column);
    }

    @Override
    public byte[] getBytes(String column) {
      return (byte[]) values.get(column);
    }

    @Override
    public LocalDate getLocalDate(String column) {
      return (LocalDate) values.get(column);
    }

    @Override
    public LocalTime getLocalTime(String column) {
      return (LocalTime) values.get(column);
    }

    @Override
    public LocalDateTime getLocalDateTime(String column) {
      return (LocalDateTime) values.get(column);
    }

    @Override
    public Instant getInstant(String column) {
      return (Instant) values.get(column);
    }

    @Override
    public OffsetDateTime getOffsetDateTime(String column) {
      return (OffsetDateTime) values.get(column);
    }

    @Override
    public UUID getUuid(String column) {
      return (UUID) values.get(column);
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
    @SuppressWarnings("unchecked")
    public <T> T get(String column, Class<T> type) {
      Object value = values.get(column);
      if (value == null) {
        if (type.isPrimitive()) {
          throw new MappingException("null primitive");
        }
        return null;
      }
      if (type.isEnum()) {
        return (T) value;
      }
      if (type == long.class || type == Long.class)
        return (T) Long.valueOf(((Number) value).longValue());
      if (type == int.class || type == Integer.class)
        return (T) Integer.valueOf(((Number) value).intValue());
      if (type == short.class || type == Short.class)
        return (T) Short.valueOf(((Number) value).shortValue());
      if (type == byte.class || type == Byte.class)
        return (T) Byte.valueOf(((Number) value).byteValue());
      if (type == float.class || type == Float.class)
        return (T) Float.valueOf(((Number) value).floatValue());
      if (type == double.class || type == Double.class)
        return (T) Double.valueOf(((Number) value).doubleValue());
      if (type == boolean.class || type == Boolean.class) return (T) value;
      return type.cast(value);
    }
  }
}
