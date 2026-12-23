package io.lithe.data.orm.metadata;

import io.lithe.data.orm.annotation.Column;
import io.lithe.data.orm.annotation.Embedded;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.JoinTable;
import io.lithe.data.orm.annotation.ManyToMany;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.OneToOne;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.orm.annotation.Transient;
import io.lithe.data.orm.annotation.Version;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cached EntityMetadata registry; loads generated providers from index with reflection fallback.
 */
public final class EntityMetadataRegistry {

  private static final String INDEX = "META-INF/lithe/data/entities.index";

  private final Map<Class<?>, EntityMetadata> cache = new ConcurrentHashMap<>();
  private final Set<String> generatedProviderNames = new LinkedHashSet<>();
  private final Map<String, EntityMetadata> generatedProviders = new ConcurrentHashMap<>();
  private volatile boolean generatedLoaded;

  public EntityMetadataRegistry() {}

  public static EntityMetadataRegistry reflectOnly() {
    return new EntityMetadataRegistry();
  }

  public EntityMetadataRegistry loadGenerated(ClassLoader classLoader) {
    ClassLoader loader =
        classLoader == null ? EntityMetadataRegistry.class.getClassLoader() : classLoader;
    synchronized (this) {
      if (generatedLoaded) return this;
      try {
        Enumeration<URL> urls = loader.getResources(INDEX);
        while (urls.hasMoreElements()) {
          URL url = urls.nextElement();
          try (InputStream in = url.openStream();
              BufferedReader reader =
                  new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
              String name = line.trim();
              if (!name.isEmpty() && generatedProviderNames.add(name)) {
                Class<?> type = Class.forName(name, true, loader);
                EntityMetadataProvider provider =
                    (EntityMetadataProvider) type.getDeclaredConstructor().newInstance();
                EntityMetadata metadata = provider.metadata();
                generatedProviders.put(metadata.entityType().getName(), metadata);
                cache.put(metadata.entityType(), metadata);
              }
            }
          }
        }
      } catch (IOException | ReflectiveOperationException ex) {
        throw new IllegalStateException("failed to load generated entity metadata", ex);
      }
      generatedLoaded = true;
    }
    return this;
  }

  public void register(EntityMetadata metadata) {
    Objects.requireNonNull(metadata, "metadata");
    cache.put(metadata.entityType(), metadata);
  }

  public EntityMetadata metadata(Class<?> entityType) {
    Objects.requireNonNull(entityType, "entityType");
    return cache.computeIfAbsent(entityType, this::buildReflective);
  }

  public boolean isEntity(Class<?> type) {
    if (type == null) return false;
    if (generatedProviders.containsKey(type.getName())) return true;
    if (cache.containsKey(type)) return true;
    return type.isAnnotationPresent(Entity.class);
  }

  public Optional<EntityMetadata> find(Class<?> entityType) {
    if (!isEntity(entityType)) return Optional.empty();
    return Optional.of(metadata(entityType));
  }

  public java.util.Collection<EntityMetadata> allMetadata() {
    return List.copyOf(cache.values());
  }

  private EntityMetadata buildReflective(Class<?> type) {
    Entity entityAnnotation = type.getAnnotation(Entity.class);
    if (entityAnnotation == null) {
      throw new IllegalArgumentException("not an @Entity type: " + type.getName());
    }
    Table table = type.getAnnotation(Table.class);
    String tableName =
        table != null && !table.name().isBlank()
            ? table.name()
            : EntityMetadataBuilder.snake(type.getSimpleName());
    EntityMetadataBuilder builder = EntityMetadataBuilder.builder(type).table(tableName);
    List<Field> allFields = collectFields(type);
    for (Field field : allFields) {
      if (Modifier.isStatic(field.getModifiers())
          || field.isSynthetic()
          || field.isAnnotationPresent(Transient.class)) {
        continue;
      }
      Column column = field.getAnnotation(Column.class);
      String columnName =
          column != null && !column.name().isBlank()
              ? column.name()
              : EntityMetadataBuilder.snake(field.getName());
      boolean insertable = column == null || column.insertable();
      boolean updatable = column == null || column.updatable();
      if (field.isAnnotationPresent(Embedded.class)) {
        builder.embedded(field.getName());
        continue;
      }
      if (field.isAnnotationPresent(Id.class)) {
        GeneratedValue generated = field.getAnnotation(GeneratedValue.class);
        GenerationType generation =
            generated == null ? GenerationType.ASSIGNED : generated.strategy();
        builder.id(field.getName(), columnName, generation);
        if (generated != null && !generated.sequenceName().isEmpty()) {
          builder.idSequenceName(generated.sequenceName());
        }
        continue;
      }
      if (field.isAnnotationPresent(Version.class)) {
        builder.version(field.getName(), columnName);
        continue;
      }
      ManyToOne manyToOne = field.getAnnotation(ManyToOne.class);
      if (manyToOne != null) {
        JoinColumn join = field.getAnnotation(JoinColumn.class);
        String joinColumn =
            join != null && !join.name().isBlank()
                ? join.name()
                : EntityMetadataBuilder.snake(field.getName()) + "_id";
        builder.relation(
            EntityMetadata.RelationKind.MANY_TO_ONE,
            field.getName(),
            field.getType(),
            manyToOne.fetch(),
            List.of(manyToOne.cascade()),
            false,
            manyToOne.optional(),
            "",
            joinColumn,
            "",
            "",
            "");
        continue;
      }
      OneToOne oneToOne = field.getAnnotation(OneToOne.class);
      if (oneToOne != null) {
        JoinColumn join = field.getAnnotation(JoinColumn.class);
        String joinColumn =
            oneToOne.mappedBy().isBlank()
                ? (join != null && !join.name().isBlank()
                    ? join.name()
                    : EntityMetadataBuilder.snake(field.getName()) + "_id")
                : "";
        builder.relation(
            EntityMetadata.RelationKind.ONE_TO_ONE,
            field.getName(),
            field.getType(),
            oneToOne.fetch(),
            List.of(oneToOne.cascade()),
            oneToOne.orphanRemoval(),
            oneToOne.optional(),
            oneToOne.mappedBy(),
            joinColumn,
            "",
            "",
            "");
        continue;
      }
      OneToMany oneToMany = field.getAnnotation(OneToMany.class);
      if (oneToMany != null) {
        builder.relation(
            EntityMetadata.RelationKind.ONE_TO_MANY,
            field.getName(),
            elementType(field), // placeholder
            oneToMany.fetch(),
            List.of(oneToMany.cascade()),
            oneToMany.orphanRemoval(),
            true,
            oneToMany.mappedBy(),
            "",
            "",
            "",
            "");
        continue;
      }
      ManyToMany manyToMany = field.getAnnotation(ManyToMany.class);
      if (manyToMany != null) {
        JoinTable joinTable = field.getAnnotation(JoinTable.class);
        String jt =
            joinTable != null && !joinTable.name().isBlank()
                ? joinTable.name()
                : tableName + "_" + EntityMetadataBuilder.snake(field.getName());
        builder.relation(
            EntityMetadata.RelationKind.MANY_TO_MANY,
            field.getName(),
            elementType(field), // placeholder
            manyToMany.fetch(),
            List.of(manyToMany.cascade()),
            false,
            true,
            manyToMany.mappedBy(),
            "",
            jt,
            joinTable != null && !joinTable.joinColumn().isBlank()
                ? joinTable.joinColumn()
                : tableName + "_id",
            joinTable != null && !joinTable.inverseJoinColumn().isBlank()
                ? joinTable.inverseJoinColumn()
                : "target_id");
        continue;
      }
      builder.column(field.getName(), columnName, insertable, updatable);
    }
    return builder.build();
  }

  private static Class<?> elementType(Field field) {
    java.lang.reflect.Type generic = field.getGenericType();
    if (generic instanceof java.lang.reflect.ParameterizedType pt) {
      java.lang.reflect.Type arg = pt.getActualTypeArguments()[0];
      if (arg instanceof Class<?> c) return c;
    }
    return Object.class;
  }

  private static List<Field> collectFields(Class<?> type) {
    List<Field> fields = new ArrayList<>();
    Class<?> current = type;
    while (current != null && current != Object.class) {
      for (Field field : current.getDeclaredFields()) fields.add(field);
      current = current.getSuperclass();
    }
    return fields;
  }
}
