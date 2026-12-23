package io.lithe.data.mapping;

import io.lithe.data.MappingException;
import io.lithe.data.ResultRow;
import io.lithe.data.RowMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Cached strict DTO RowMapper factories for records, beans and explicit constructors. */
public final class DtoMappers {

  private enum Kind {
    RECORD,
    BEAN,
    CONSTRUCTOR
  }

  private record MapperKey(Kind kind, Class<?> type, List<Class<?>> parameterTypes) {}

  private static final Map<MapperKey, RowMapper<?>> CACHE = new ConcurrentHashMap<>();
  private static final Map<MapperKey, RowMapper<?>> GENERATED = new ConcurrentHashMap<>();
  private static final Set<ClassLoader> SCANNED_LOADERS =
      Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

  private DtoMappers() {}

  public static void clearCache() {
    CACHE.clear();
    GENERATED.clear();
    synchronized (SCANNED_LOADERS) {
      SCANNED_LOADERS.clear();
    }
  }

  public static <T> RowMapper<T> record(Class<T> type) {
    Objects.requireNonNull(type, "type");
    if (!type.isRecord()) {
      throw new MappingException("DTO record mapping requires a record type: " + type.getName());
    }
    MapperKey key = new MapperKey(Kind.RECORD, type, List.of());
    RowMapper<T> generated = generated(key);
    if (generated != null) {
      return generated;
    }
    return cached(key, () -> buildRecord(type));
  }

  public static <T> RowMapper<T> bean(Class<T> type) {
    Objects.requireNonNull(type, "type");
    MapperKey key = new MapperKey(Kind.BEAN, type, List.of());
    RowMapper<T> generated = generated(key);
    if (generated != null) {
      return generated;
    }
    return cached(key, () -> buildBean(type));
  }

  public static <T> RowMapper<T> constructor(Class<T> type, Class<?>... parameterTypes) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(parameterTypes, "parameterTypes");
    List<Class<?>> params = List.of(parameterTypes);
    MapperKey key = new MapperKey(Kind.CONSTRUCTOR, type, params);
    RowMapper<T> generated = generated(key);
    if (generated != null) {
      return generated;
    }
    return cached(key, () -> buildConstructor(type, parameterTypes));
  }

  @SuppressWarnings("unchecked")
  private static <T> RowMapper<T> generated(MapperKey key) {
    RowMapper<?> found = GENERATED.get(key);
    if (found != null) {
      return (RowMapper<T>) found;
    }
    ClassLoader loader = key.type().getClassLoader();
    if (loader == null) {
      loader = DtoMappers.class.getClassLoader();
    }
    synchronized (SCANNED_LOADERS) {
      if (SCANNED_LOADERS.add(loader)) {
        loadGenerated(loader);
      }
    }
    return (RowMapper<T>) GENERATED.get(key);
  }

  private static void loadGenerated(ClassLoader loader) {
    try {
      Enumeration<URL> resources = loader.getResources("META-INF/lithe/data/dto-mappers.index");
      while (resources.hasMoreElements()) {
        URL resource = resources.nextElement();
        try (BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(resource.openStream(), StandardCharsets.UTF_8))) {
          String line;
          while ((line = reader.readLine()) != null) {
            String providerName = line.trim();
            if (!providerName.isEmpty()) {
              registerGenerated(loader, providerName);
            }
          }
        }
      }
    } catch (IOException ex) {
      throw new MappingException("failed to load generated DTO mappers", ex);
    }
  }

  private static void registerGenerated(ClassLoader loader, String providerName) {
    Class<?> providerType;
    try {
      providerType = Class.forName(providerName, true, loader);
    } catch (ClassNotFoundException | LinkageError ex) {
      throw new MappingException("generated DTO mapper not found: " + providerName, ex);
    }
    if (!DtoMapperProvider.class.isAssignableFrom(providerType)) {
      throw new MappingException(
          "generated DTO mapper does not implement DtoMapperProvider: " + providerName);
    }
    DtoMapperProvider<?> provider;
    try {
      provider = (DtoMapperProvider<?>) providerType.getDeclaredConstructor().newInstance();
    } catch (ReflectiveOperationException ex) {
      throw new MappingException("cannot instantiate generated DTO mapper: " + providerName, ex);
    }
    Kind kind =
        switch (provider.kind()) {
          case RECORD -> Kind.RECORD;
          case BEAN -> Kind.BEAN;
          case CONSTRUCTOR -> Kind.CONSTRUCTOR;
        };
    MapperKey key =
        new MapperKey(kind, provider.dtoType(), List.of(provider.constructorParameterTypes()));
    GENERATED.put(key, Objects.requireNonNull(provider.mapper(), "generated mapper"));
  }

  @SuppressWarnings("unchecked")
  private static <T> RowMapper<T> cached(
      MapperKey key, java.util.function.Supplier<RowMapper<T>> factory) {
    return (RowMapper<T>) CACHE.computeIfAbsent(key, ignored -> factory.get());
  }

  private static <T> RowMapper<T> buildRecord(Class<T> type) {
    RecordComponent[] components = type.getRecordComponents();
    Class<?>[] parameterTypes = new Class<?>[components.length];
    ColumnBinding[] bindings = new ColumnBinding[components.length];
    for (int i = 0; i < components.length; i++) {
      RecordComponent component = components[i];
      String column = columnName(component.getName(), component.getAnnotation(DtoColumn.class));
      Class<?> componentType = component.getType();
      validateType(componentType, component.getName());
      parameterTypes[i] = componentType;
      bindings[i] = new ColumnBinding(column, componentType, component.getName());
    }
    Constructor<T> constructor;
    try {
      constructor = type.getDeclaredConstructor(parameterTypes);
      constructor.setAccessible(true);
    } catch (NoSuchMethodException ex) {
      throw new MappingException(
          "cannot access canonical record constructor for " + type.getName(), ex);
    }
    return row -> {
      Object[] args = readArguments(row, bindings);
      return instantiate(constructor, args, type);
    };
  }

  private static <T> RowMapper<T> buildBean(Class<T> type) {
    Constructor<T> constructor;
    try {
      constructor = type.getDeclaredConstructor();
      constructor.setAccessible(true);
    } catch (NoSuchMethodException ex) {
      throw new MappingException("DTO bean requires a no-arg constructor: " + type.getName(), ex);
    }
    List<FieldBinding> fields = new ArrayList<>();
    for (Field field : type.getDeclaredFields()) {
      if (Modifier.isStatic(field.getModifiers())
          || Modifier.isTransient(field.getModifiers())
          || field.isSynthetic()) {
        continue;
      }
      if (Modifier.isFinal(field.getModifiers())) {
        throw new MappingException(
            "DTO bean field must not be final: " + type.getName() + "." + field.getName());
      }
      String column = columnName(field.getName(), field.getAnnotation(DtoColumn.class));
      validateType(field.getType(), field.getName());
      field.setAccessible(true);
      fields.add(new FieldBinding(column, field));
    }
    if (fields.isEmpty()) {
      throw new MappingException("DTO bean has no persistent fields: " + type.getName());
    }
    return row -> {
      T instance = instantiate(constructor, new Object[0], type);
      for (FieldBinding binding : fields) {
        Object value =
            readValue(row, binding.column(), binding.field().getType(), binding.field().getName());
        try {
          binding.field().set(instance, value);
        } catch (IllegalAccessException ex) {
          throw new MappingException("cannot set field " + binding.field().getName(), ex);
        }
      }
      return instance;
    };
  }

  private static <T> RowMapper<T> buildConstructor(Class<T> type, Class<?>[] parameterTypes) {
    Constructor<T> constructor;
    try {
      constructor = type.getDeclaredConstructor(parameterTypes);
      constructor.setAccessible(true);
    } catch (NoSuchMethodException ex) {
      throw new MappingException("cannot find DTO constructor for " + type.getName(), ex);
    }
    Parameter[] parameters = constructor.getParameters();
    ColumnBinding[] bindings = new ColumnBinding[parameters.length];
    for (int i = 0; i < parameters.length; i++) {
      Parameter parameter = parameters[i];
      DtoColumn annotation = parameter.getAnnotation(DtoColumn.class);
      String column;
      if (annotation != null) {
        column = annotation.value();
      } else {
        if (!parameter.isNamePresent()) {
          throw new MappingException(
              "constructor parameter names unavailable for "
                  + type.getName()
                  + "; annotate parameters with @DtoColumn or compile with -parameters");
        }
        column = columnName(parameter.getName(), null);
      }
      validateType(parameter.getType(), parameter.getName());
      bindings[i] = new ColumnBinding(column, parameter.getType(), parameter.getName());
    }
    return row -> instantiate(constructor, readArguments(row, bindings), type);
  }

  private static Object[] readArguments(ResultRow row, ColumnBinding[] bindings) {
    Object[] args = new Object[bindings.length];
    for (int i = 0; i < bindings.length; i++) {
      ColumnBinding binding = bindings[i];
      args[i] = readValue(row, binding.column(), binding.type(), binding.name());
    }
    return args;
  }

  private static Object readValue(ResultRow row, String column, Class<?> type, String fieldName) {
    Object value;
    try {
      value = row.get(column, type);
    } catch (RuntimeException ex) {
      if (ex instanceof MappingException mapping) throw mapping;
      throw new MappingException("failed to map column '" + column + "' to " + fieldName, ex);
    }
    if (value == null && type.isPrimitive()) {
      throw new MappingException(
          "NULL column '" + column + "' cannot be assigned to primitive " + fieldName);
    }
    return value;
  }

  private static <T> T instantiate(Constructor<T> constructor, Object[] args, Class<T> type) {
    try {
      return constructor.newInstance(args);
    } catch (InvocationTargetException ex) {
      Throwable target = ex.getTargetException() == null ? ex : ex.getTargetException();
      throw new MappingException(
          "DTO constructor failed for " + type.getName() + ": " + target.getMessage(), target);
    } catch (ReflectiveOperationException ex) {
      throw new MappingException("cannot instantiate DTO " + type.getName(), ex);
    }
  }

  private static void validateType(Class<?> type, String name) {
    Class<?> boxed = box(type);
    if (boxed == String.class
        || boxed == Byte.class
        || boxed == Short.class
        || boxed == Integer.class
        || boxed == Long.class
        || boxed == Float.class
        || boxed == Double.class
        || boxed == java.math.BigDecimal.class
        || boxed == Boolean.class
        || boxed == byte[].class
        || boxed == java.time.LocalDate.class
        || boxed == java.time.LocalTime.class
        || boxed == java.time.LocalDateTime.class
        || boxed == java.time.Instant.class
        || boxed == java.time.OffsetDateTime.class
        || boxed == java.util.UUID.class
        || boxed.isEnum()) {
      return;
    }
    throw new MappingException("unsupported DTO field type " + type.getName() + " for " + name);
  }

  private static Class<?> box(Class<?> type) {
    if (!type.isPrimitive()) return type;
    if (type == int.class) return Integer.class;
    if (type == long.class) return Long.class;
    if (type == boolean.class) return Boolean.class;
    if (type == byte.class) return Byte.class;
    if (type == short.class) return Short.class;
    if (type == float.class) return Float.class;
    if (type == double.class) return Double.class;
    if (type == char.class) return Character.class;
    return type;
  }

  private static String columnName(String memberName, DtoColumn annotation) {
    if (annotation != null && !annotation.value().isBlank()) return annotation.value();
    return toSnakeCase(memberName);
  }

  private static String toSnakeCase(String name) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isUpperCase(c)) {
        if (i > 0 && out.charAt(out.length() - 1) != '_') out.append('_');
        out.append(Character.toLowerCase(c));
      } else {
        out.append(c);
      }
    }
    return out.toString();
  }

  private record ColumnBinding(String column, Class<?> type, String name) {}

  private record FieldBinding(String column, Field field) {}
}
