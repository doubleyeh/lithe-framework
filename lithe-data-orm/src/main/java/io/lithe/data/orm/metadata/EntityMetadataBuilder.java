package io.lithe.data.orm.metadata;

import io.lithe.data.orm.annotation.CascadeType;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.PostLoad;
import io.lithe.data.orm.annotation.PostPersist;
import io.lithe.data.orm.annotation.PostRemove;
import io.lithe.data.orm.annotation.PostUpdate;
import io.lithe.data.orm.annotation.PrePersist;
import io.lithe.data.orm.annotation.PreRemove;
import io.lithe.data.orm.annotation.PreUpdate;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Builder used by generated metadata providers and reflection fallback. */
public final class EntityMetadataBuilder {

  private final Class<?> entityType;
  private String tableName;
  private String idField;
  private String idColumn;
  private GenerationType idGeneration = GenerationType.ASSIGNED;
  private String idSequenceName = "";
  private String versionField;
  private String versionColumn;
  private final List<ColumnSpec> columns = new ArrayList<>();
  private final List<String> embeddedFields = new ArrayList<>();
  private final List<EntityMetadata.RelationInfo> relations = new ArrayList<>();

  private record ColumnSpec(
      String fieldName, String columnName, boolean insertable, boolean updatable) {}

  private EntityMetadataBuilder(Class<?> entityType) {
    this.entityType = Objects.requireNonNull(entityType, "entityType");
  }

  public static EntityMetadataBuilder builder(Class<?> entityType) {
    return new EntityMetadataBuilder(entityType);
  }

  public EntityMetadataBuilder table(String tableName) {
    this.tableName = tableName;
    return this;
  }

  public EntityMetadataBuilder id(String fieldName, String columnName, GenerationType generation) {
    this.idField = fieldName;
    this.idColumn = columnName;
    this.idGeneration = generation == null ? GenerationType.ASSIGNED : generation;
    return this;
  }

  /** Sets the database sequence name used for {@link GenerationType#SEQUENCE}. */
  public EntityMetadataBuilder idSequenceName(String sequenceName) {
    this.idSequenceName = sequenceName == null ? "" : sequenceName;
    return this;
  }

  public EntityMetadataBuilder version(String fieldName, String columnName) {
    this.versionField = fieldName;
    this.versionColumn = columnName;
    return this;
  }

  public EntityMetadataBuilder column(
      String fieldName, String columnName, boolean insertable, boolean updatable) {
    columns.add(new ColumnSpec(fieldName, columnName, insertable, updatable));
    return this;
  }

  public EntityMetadataBuilder embedded(String fieldName) {
    embeddedFields.add(fieldName);
    return this;
  }

  public EntityMetadataBuilder relation(
      EntityMetadata.RelationKind kind,
      String fieldName,
      Class<?> targetType,
      FetchType fetch,
      List<CascadeType> cascade,
      boolean orphanRemoval,
      boolean optional,
      String mappedBy,
      String joinColumn,
      String joinTable,
      String joinColumnName,
      String inverseJoinColumnName) {
    relations.add(
        new EntityMetadata.RelationInfo(
            fieldName,
            kind,
            targetType,
            fetch,
            List.copyOf(cascade),
            orphanRemoval,
            optional,
            mappedBy == null ? "" : mappedBy,
            joinColumn == null ? "" : joinColumn,
            joinTable == null ? "" : joinTable,
            joinColumnName == null ? "" : joinColumnName,
            inverseJoinColumnName == null ? "" : inverseJoinColumnName));
    return this;
  }

  public EntityMetadata build() {
    Map<String, Field> fields = new LinkedHashMap<>();
    java.lang.reflect.Constructor<?> constructor;
    try {
      constructor = entityType.getDeclaredConstructor();
      if (Modifier.isAbstract(entityType.getModifiers())
          || entityType.isInterface()
          || entityType.isRecord()) {
        throw new IllegalArgumentException(
            "ORM entity must be a concrete class with a no-arg constructor: "
                + entityType.getName());
      }
      constructor.setAccessible(true);
    } catch (NoSuchMethodException ex) {
      throw new IllegalArgumentException(
          "ORM entity requires a no-arg constructor: " + entityType.getName(), ex);
    }
    String resolvedTable =
        tableName == null || tableName.isBlank() ? snake(entityType.getSimpleName()) : tableName;
    String resolvedIdField = idField;
    String resolvedIdColumn = idColumn;
    EntityMetadata.ColumnInfo idInfo = null;
    EntityMetadata.ColumnInfo versionInfo = null;
    List<EntityMetadata.ColumnInfo> basicColumns = new ArrayList<>();
    List<EntityMetadata.EmbeddedInfo> embeddedInfos = new ArrayList<>();

    for (ColumnSpec spec : columns) {
      Field field = resolveField(entityType, spec.fieldName());
      fields.put(field.getName(), field);
      boolean isId = field.getName().equals(idField);
      boolean isVersion = field.getName().equals(versionField);
      EntityMetadata.ColumnInfo info =
          new EntityMetadata.ColumnInfo(
              field.getName(),
              spec.columnName(),
              field.getType(),
              spec.insertable(),
              spec.updatable(),
              isId,
              isVersion,
              isId ? idGeneration : GenerationType.ASSIGNED);
      if (isId) {
        idInfo = info;
        resolvedIdColumn = spec.columnName();
      } else if (isVersion) {
        versionInfo = info;
        versionColumn = spec.columnName();
      } else basicColumns.add(info);
    }
    for (String embeddedFieldName : embeddedFields) {
      Field field = resolveField(entityType, embeddedFieldName);
      field.setAccessible(true);
      fields.put(field.getName(), field);
      List<EntityMetadata.ColumnInfo> embeddedColumns = new ArrayList<>();
      for (Field nested : field.getType().getDeclaredFields()) {
        if (Modifier.isStatic(nested.getModifiers()) || nested.isSynthetic()) continue;
        if (nested.isAnnotationPresent(io.lithe.data.orm.annotation.Transient.class)) continue;
        nested.setAccessible(true);
        String nestedColumn = snake(nested.getName());
        embeddedColumns.add(
            new EntityMetadata.ColumnInfo(
                nested.getName(),
                nestedColumn,
                nested.getType(),
                true,
                true,
                false,
                false,
                GenerationType.ASSIGNED));
      }
      embeddedInfos.add(
          new EntityMetadata.EmbeddedInfo(field.getName(), field.getType(), embeddedColumns));
    }
    if (resolvedIdField == null) {
      throw new IllegalArgumentException("entity has no @Id field: " + entityType.getName());
    }
    if (idInfo == null) {
      Field idFieldResolved = resolveField(entityType, idField);
      idFieldResolved.setAccessible(true);
      fields.put(idFieldResolved.getName(), idFieldResolved);
      idInfo =
          new EntityMetadata.ColumnInfo(
              idField,
              resolvedIdColumn,
              idFieldResolved.getType(),
              true,
              true,
              true,
              false,
              idGeneration);
    }
    if (versionField != null && versionInfo == null) {
      Field versionFieldResolved = resolveField(entityType, versionField);
      versionFieldResolved.setAccessible(true);
      fields.put(versionFieldResolved.getName(), versionFieldResolved);
      String resolvedVersionColumn = versionColumn == null ? snake(versionField) : versionColumn;
      versionInfo =
          new EntityMetadata.ColumnInfo(
              versionField,
              resolvedVersionColumn,
              versionFieldResolved.getType(),
              true,
              true,
              false,
              true,
              GenerationType.ASSIGNED);
    }
    for (EntityMetadata.RelationInfo relation : relations) {
      Field field = resolveField(entityType, relation.fieldName());
      field.setAccessible(true);
      fields.put(field.getName(), field);
    }
    return new EntityMetadata(
        entityType,
        resolvedTable,
        idSequenceName,
        idInfo,
        versionInfo,
        basicColumns,
        embeddedInfos,
        relations,
        fields,
        constructor,
        discoverCallbacks());
  }

  private Map<LifecycleEvent, List<Method>> discoverCallbacks() {
    Map<LifecycleEvent, List<Method>> callbacks = new EnumMap<>(LifecycleEvent.class);
    List<Class<?>> hierarchy = new ArrayList<>();
    for (Class<?> current = entityType;
        current != null && current != Object.class;
        current = current.getSuperclass()) {
      hierarchy.add(0, current);
    }
    for (Class<?> type : hierarchy) {
      for (Method method : type.getDeclaredMethods()) {
        if (method.isSynthetic() || Modifier.isStatic(method.getModifiers())) continue;
        LifecycleEvent event = callbackEvent(method);
        if (event == null) continue;
        if (method.getParameterCount() != 0) {
          throw new IllegalArgumentException(
              "lifecycle callback must not declare parameters: " + method);
        }
        method.setAccessible(true);
        callbacks.computeIfAbsent(event, ignored -> new ArrayList<>()).add(method);
      }
    }
    return callbacks;
  }

  private static LifecycleEvent callbackEvent(Method method) {
    if (method.isAnnotationPresent(PrePersist.class)) return LifecycleEvent.PRE_PERSIST;
    if (method.isAnnotationPresent(PostPersist.class)) return LifecycleEvent.POST_PERSIST;
    if (method.isAnnotationPresent(PreUpdate.class)) return LifecycleEvent.PRE_UPDATE;
    if (method.isAnnotationPresent(PostUpdate.class)) return LifecycleEvent.POST_UPDATE;
    if (method.isAnnotationPresent(PreRemove.class)) return LifecycleEvent.PRE_REMOVE;
    if (method.isAnnotationPresent(PostRemove.class)) return LifecycleEvent.POST_REMOVE;
    if (method.isAnnotationPresent(PostLoad.class)) return LifecycleEvent.POST_LOAD;
    return null;
  }

  private static Field resolveField(Class<?> type, String name) {
    Class<?> current = type;
    while (current != null && current != Object.class) {
      try {
        Field field = current.getDeclaredField(name);
        field.setAccessible(true);
        return field;
      } catch (NoSuchFieldException ignored) {
        current = current.getSuperclass();
      }
    }
    throw new IllegalArgumentException("unknown entity field '" + name + "' on " + type.getName());
  }

  static String snake(String name) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isUpperCase(c)) {
        if (i > 0 && out.charAt(out.length() - 1) != '_') out.append('_');
        out.append(Character.toLowerCase(c));
      } else out.append(c);
    }
    return out.toString();
  }
}
