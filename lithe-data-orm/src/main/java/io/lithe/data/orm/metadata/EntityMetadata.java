package io.lithe.data.orm.metadata;

import io.lithe.data.orm.annotation.CascadeType;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GenerationType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Immutable entity mapping metadata; stable after registration/caching. */
public final class EntityMetadata {

  public record ColumnInfo(
      String fieldName,
      String columnName,
      Class<?> javaType,
      boolean insertable,
      boolean updatable,
      boolean id,
      boolean version,
      GenerationType generation) {}

  public record EmbeddedInfo(String fieldName, Class<?> embeddableType, List<ColumnInfo> columns) {}

  public enum RelationKind {
    MANY_TO_ONE,
    ONE_TO_MANY,
    ONE_TO_ONE,
    MANY_TO_MANY
  }

  public record RelationInfo(
      String fieldName,
      RelationKind kind,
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
    public boolean cascades(CascadeType type) {
      return cascade.contains(type);
    }
  }

  private final Class<?> entityType;
  private final String tableName;
  private final String idSequenceName;
  private final ColumnInfo id;
  private final ColumnInfo version;
  private final List<ColumnInfo> columns;
  private final List<EmbeddedInfo> embeddeds;
  private final List<RelationInfo> relations;
  private final Map<String, Field> fields;
  private final java.lang.reflect.Constructor<?> noArgConstructor;
  private final Map<LifecycleEvent, List<Method>> lifecycleCallbacks;

  EntityMetadata(
      Class<?> entityType,
      String tableName,
      ColumnInfo id,
      ColumnInfo version,
      List<ColumnInfo> columns,
      List<EmbeddedInfo> embeddeds,
      List<RelationInfo> relations,
      Map<String, Field> fields,
      java.lang.reflect.Constructor<?> noArgConstructor) {
    this(
        entityType,
        tableName,
        "",
        id,
        version,
        columns,
        embeddeds,
        relations,
        fields,
        noArgConstructor,
        Map.of());
  }

  EntityMetadata(
      Class<?> entityType,
      String tableName,
      ColumnInfo id,
      ColumnInfo version,
      List<ColumnInfo> columns,
      List<EmbeddedInfo> embeddeds,
      List<RelationInfo> relations,
      Map<String, Field> fields,
      java.lang.reflect.Constructor<?> noArgConstructor,
      Map<LifecycleEvent, List<Method>> lifecycleCallbacks) {
    this(
        entityType,
        tableName,
        "",
        id,
        version,
        columns,
        embeddeds,
        relations,
        fields,
        noArgConstructor,
        lifecycleCallbacks);
  }

  EntityMetadata(
      Class<?> entityType,
      String tableName,
      String idSequenceName,
      ColumnInfo id,
      ColumnInfo version,
      List<ColumnInfo> columns,
      List<EmbeddedInfo> embeddeds,
      List<RelationInfo> relations,
      Map<String, Field> fields,
      java.lang.reflect.Constructor<?> noArgConstructor,
      Map<LifecycleEvent, List<Method>> lifecycleCallbacks) {
    this.entityType = entityType;
    this.tableName = tableName;
    this.idSequenceName = idSequenceName;
    this.id = id;
    this.version = version;
    this.columns = List.copyOf(columns);
    this.embeddeds = List.copyOf(embeddeds);
    this.relations = List.copyOf(relations);
    this.fields = Map.copyOf(fields);
    this.noArgConstructor = noArgConstructor;
    EnumMap<LifecycleEvent, List<Method>> copy = new EnumMap<>(LifecycleEvent.class);
    if (lifecycleCallbacks != null) {
      for (Map.Entry<LifecycleEvent, List<Method>> entry : lifecycleCallbacks.entrySet()) {
        copy.put(entry.getKey(), List.copyOf(entry.getValue()));
      }
    }
    this.lifecycleCallbacks = Map.copyOf(copy);
  }

  public Class<?> entityType() {
    return entityType;
  }

  public String tableName() {
    return tableName;
  }

  public ColumnInfo id() {
    return id;
  }

  /** Database sequence name for {@code GenerationType.SEQUENCE}, empty when not configured. */
  public String idSequenceName() {
    return idSequenceName;
  }

  public ColumnInfo version() {
    return version;
  }

  public List<ColumnInfo> columns() {
    return columns;
  }

  public List<EmbeddedInfo> embeddeds() {
    return embeddeds;
  }

  public List<RelationInfo> relations() {
    return relations;
  }

  public java.lang.reflect.Constructor<?> noArgConstructor() {
    return noArgConstructor;
  }

  public Field field(String name) {
    Field field = fields.get(name);
    if (field == null) throw new IllegalArgumentException("unknown entity field: " + name);
    return field;
  }

  /** All mapped fields (basic, embedded and relation fields), keyed by field name. */
  public Map<String, Field> fields() {
    return fields;
  }

  public List<Method> callbacks(LifecycleEvent event) {
    return lifecycleCallbacks.getOrDefault(event, List.of());
  }

  public RelationInfo relation(String fieldName) {
    for (RelationInfo relation : relations)
      if (relation.fieldName().equals(fieldName)) return relation;
    return null;
  }

  public Field embeddedField(String embeddedField) {
    return field(embeddedField);
  }

  public Object readField(Object entity, Field field) {
    try {
      return field.get(entity);
    } catch (IllegalAccessException ex) {
      throw new IllegalStateException("cannot read entity field " + field.getName(), ex);
    }
  }

  public void writeField(Object entity, Field field, Object value) {
    try {
      field.set(entity, value);
    } catch (IllegalAccessException ex) {
      throw new IllegalStateException("cannot write entity field " + field.getName(), ex);
    }
  }

  public Object newInstance() {
    try {
      return noArgConstructor.newInstance();
    } catch (ReflectiveOperationException ex) {
      throw new IllegalStateException("cannot instantiate entity " + entityType.getName(), ex);
    }
  }
}
