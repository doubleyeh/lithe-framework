package io.lithe.data.orm;

import io.lithe.data.NonUniqueResultException;
import io.lithe.data.PersistenceException;
import io.lithe.data.RowMapper;
import io.lithe.data.mapping.DtoMappers;
import io.lithe.data.orm.metadata.EntityMetadata;
import io.lithe.data.orm.metadata.EntityMetadata.ColumnInfo;
import io.lithe.data.orm.metadata.EntityMetadata.EmbeddedInfo;
import io.lithe.data.orm.metadata.EntityMetadata.RelationInfo;
import io.lithe.data.orm.metadata.EntityMetadata.RelationKind;
import io.lithe.data.query.QueryBuilder;
import io.lithe.data.query.SqlQuery;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

final class SimpleOrmQuery<T> implements OrmQuery<T> {

  private record Condition(
      String property, String operator, Object value, Collection<?> values, String connector) {}

  private final SimpleEntityManager entityManager;
  private final Class<T> type;
  private final List<Condition> conditions = new ArrayList<>();
  private final List<Order> orders = new ArrayList<>();
  private final Set<String> fetchAssociations = new LinkedHashSet<>();
  private final List<String> joinFetches = new ArrayList<>();
  private Integer limit;
  private Integer offset;

  private record Order(String property, boolean ascending) {}

  SimpleOrmQuery(SimpleEntityManager entityManager, Class<T> type) {
    this.entityManager = entityManager;
    this.type = type;
  }

  @Override
  public OrmQuery<T> where(String property, Object value) {
    conditions.add(new Condition(property, "eq", value, null, "AND"));
    return this;
  }

  @Override
  public OrmQuery<T> and(String property, Object value) {
    return compare(property, "=", value);
  }

  @Override
  public OrmQuery<T> or(String property, Object value) {
    conditions.add(new Condition(property, "eq", value, null, "OR"));
    return this;
  }

  @Override
  public OrmQuery<T> compare(String property, String operator, Object value) {
    Objects.requireNonNull(operator, "operator");
    String normalized = operator.trim().toLowerCase();
    if (normalized.equals("eq")) normalized = "=";
    if (normalized.equals("ne")) normalized = "<>";
    if (normalized.equals("isnull")) normalized = "isNull";
    if (normalized.equals("in") && value instanceof Collection<?> values) {
      conditions.add(new Condition(property, "in", null, List.copyOf(values), "AND"));
      return this;
    }
    conditions.add(new Condition(property, normalized, value, null, "AND"));
    return this;
  }

  @Override
  public OrmQuery<T> in(String property, Collection<?> values) {
    conditions.add(
        new Condition(
            property, "in", null, List.copyOf(Objects.requireNonNull(values, "values")), "AND"));
    return this;
  }

  @Override
  public OrmQuery<T> isNull(String property) {
    conditions.add(new Condition(property, "isNull", null, null, "AND"));
    return this;
  }

  @Override
  public OrmQuery<T> orderBy(String property, boolean ascending) {
    orders.add(new Order(property, ascending));
    return this;
  }

  @Override
  public OrmQuery<T> limit(int limit) {
    if (limit < 0) throw new IllegalArgumentException("limit must not be negative");
    this.limit = limit;
    return this;
  }

  @Override
  public OrmQuery<T> offset(int offset) {
    if (offset < 0) throw new IllegalArgumentException("offset must not be negative");
    this.offset = offset;
    return this;
  }

  @Override
  public OrmQuery<T> fetch(String association) {
    if (association == null || association.isBlank()) {
      throw new PersistenceException("fetch association must not be blank");
    }
    fetchAssociations.add(association);
    return this;
  }

  @Override
  public OrmQuery<T> joinFetch(String association) {
    if (association == null || association.isBlank()) {
      throw new PersistenceException("joinFetch association must not be blank");
    }
    joinFetches.add(association);
    return this;
  }

  @Override
  public List<T> getResultList() {
    EntityMetadata metadata = entityManager.metadataOf(type);
    if (!joinFetches.isEmpty()) return getJoinFetchedResultList(metadata);
    QueryBuilder builder =
        QueryBuilder.select(dialect(), rawColumns(metadata)).from(metadata.tableName());
    applyConditions(metadata, builder, null);
    applyOrderAndPaging(metadata, builder, null);
    SqlQuery query = builder.build();
    List<PersistenceContext.Entry> loaded = new ArrayList<>();
    entityManager.recordQuery();
    List<T> result =
        entityManager
            .sqlOperations()
            .query(
                query.sql(),
                row -> entityManager.materializeQueryRow(type, row, loaded),
                query.parameters().toArray());
    entityManager.finishQuery(type, loaded);
    entityManager.initializeFetchAssociations(type, loaded, fetchAssociations);
    return result;
  }

  private record JoinFetch(
      RelationInfo relation, EntityMetadata target, String alias, String prefix) {}

  private List<T> getJoinFetchedResultList(EntityMetadata metadata) {
    List<JoinFetch> joins = new ArrayList<>();
    List<String> inverseCollections = new ArrayList<>();
    for (int i = 0; i < joinFetches.size(); i++) {
      String association = joinFetches.get(i);
      RelationInfo relation = metadata.relation(association);
      if (relation == null) {
        throw new PersistenceException("unknown relation for joinFetch: " + association);
      }
      boolean owningToOne =
          relation.kind() == RelationKind.MANY_TO_ONE
              || (relation.kind() == RelationKind.ONE_TO_ONE && relation.mappedBy().isEmpty());
      if (owningToOne) {
        joins.add(
            new JoinFetch(
                relation,
                entityManager.metadataOf(relation.targetType()),
                "jf" + i,
                "__lithe_jf" + i + "_"));
      } else if (relation.kind() == RelationKind.ONE_TO_MANY
          || relation.kind() == RelationKind.MANY_TO_MANY) {
        // Inverse collections are fetched in one batch query after the owners are loaded,
        // avoiding duplicate parent rows and cartesian products in the join result.
        inverseCollections.add(association);
      } else {
        throw new PersistenceException("joinFetch does not support relation: " + association);
      }
    }
    QueryBuilder builder = QueryBuilder.select(dialect());
    for (String column : rawColumns(metadata)) {
      builder.selectAliased("o." + column, column);
    }
    for (JoinFetch join : joins) {
      for (String column : rawColumns(join.target)) {
        builder.selectAliased(join.alias + "." + column, join.prefix + column);
      }
    }
    builder.from(metadata.tableName(), "o");
    for (JoinFetch join : joins) {
      builder.leftJoin(
          join.target.tableName(),
          join.alias,
          "o." + join.relation.joinColumn(),
          join.alias + "." + join.target.id().columnName());
    }
    applyConditions(metadata, builder, "o.");
    applyOrderAndPaging(metadata, builder, "o.");
    SqlQuery query = builder.build();
    List<PersistenceContext.Entry> loadedOwners = new ArrayList<>();
    Map<Class<?>, List<PersistenceContext.Entry>> loadedTargets = new LinkedHashMap<>();
    for (JoinFetch join : joins) {
      loadedTargets.computeIfAbsent(join.target.entityType(), key -> new ArrayList<>());
    }
    entityManager.recordQuery();
    for (int i = 0; i < joins.size() + inverseCollections.size(); i++) {
      entityManager.recordJoinFetch();
    }
    List<T> result =
        entityManager
            .sqlOperations()
            .query(
                query.sql(),
                row -> {
                  for (JoinFetch join : joins) {
                    entityManager.materializeFetchedTarget(
                        join.target, row, join.prefix, loadedTargets.get(join.target.entityType()));
                  }
                  return entityManager.materializeQueryRow(type, row, loadedOwners);
                },
                query.parameters().toArray());
    for (Map.Entry<Class<?>, List<PersistenceContext.Entry>> target : loadedTargets.entrySet()) {
      entityManager.finishQuery(target.getKey(), target.getValue());
    }
    entityManager.finishQuery(type, loadedOwners);
    entityManager.initializeFetchAssociations(type, loadedOwners, inverseCollections);
    entityManager.initializeFetchAssociations(type, loadedOwners, fetchAssociations);
    return result;
  }

  @Override
  public <R> List<R> getResultList(Class<R> dtoType) {
    Objects.requireNonNull(dtoType, "dtoType");
    EntityMetadata metadata = entityManager.metadataOf(type);
    QueryBuilder builder =
        QueryBuilder.select(dialect(), rawColumns(metadata)).from(metadata.tableName());
    applyConditions(metadata, builder, null);
    applyOrderAndPaging(metadata, builder, null);
    SqlQuery query = builder.build();
    RowMapper<R> mapper =
        dtoType.isRecord() ? DtoMappers.record(dtoType) : DtoMappers.bean(dtoType);
    entityManager.recordQuery();
    return entityManager.sqlOperations().query(query.sql(), mapper, query.parameters().toArray());
  }

  @Override
  public Optional<T> getSingleResult() {
    List<T> rows = limit(2).getResultList();
    if (rows.size() > 1) throw new NonUniqueResultException("query returned more than one entity");
    return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
  }

  @Override
  public long count() {
    EntityMetadata metadata = entityManager.metadataOf(type);
    QueryBuilder builder = QueryBuilder.select(dialect(), "COUNT(*)").from(metadata.tableName());
    applyConditions(metadata, builder, null);
    SqlQuery query = builder.build();
    entityManager.recordQuery();
    return entityManager.sqlOperations().queryForLong(query.sql(), query.parameters().toArray());
  }

  private io.lithe.data.dialect.Dialect dialect() {
    return entityManager.factoryAccess().factory.dialect();
  }

  private void applyConditions(EntityMetadata metadata, QueryBuilder builder, String columnPrefix) {
    boolean first = true;
    for (Condition condition : conditions) {
      String column = columnPrefix(columnPrefix, columnForProperty(metadata, condition.property()));
      QueryBuilder.Where where =
          first
              ? builder.where(column)
              : "OR".equals(condition.connector())
                  ? builder.orWhere(column)
                  : builder.andWhere(column);
      first = false;
      switch (condition.operator()) {
        case "=", "eq" -> where.eq(condition.value());
        case "<>", "!=", "ne" -> where.ne(condition.value());
        case ">" -> where.gt(condition.value());
        case ">=" -> where.gte(condition.value());
        case "<" -> where.lt(condition.value());
        case "<=" -> where.lte(condition.value());
        case "like" -> where.like((String) condition.value());
        case "between" -> {
          if (!(condition.value() instanceof List<?> range) || range.size() != 2) {
            throw new PersistenceException("between requires a two-element value list");
          }
          where.between(range.get(0), range.get(1));
        }
        case "in" -> where.in(condition.values());
        case "isNull" -> where.isNull();
        default ->
            throw new PersistenceException("unsupported query operator: " + condition.operator());
      }
    }
  }

  private void applyOrderAndPaging(
      EntityMetadata metadata, QueryBuilder builder, String columnPrefix) {
    for (Order order : orders) {
      String column = columnPrefix(columnPrefix, columnForProperty(metadata, order.property()));
      if (order.ascending()) builder.orderByAsc(column);
      else builder.orderByDesc(column);
    }
    if (limit != null) builder.limit(limit);
    if (offset != null) builder.offset(offset);
  }

  private static String columnPrefix(String prefix, String column) {
    return prefix == null ? column : prefix + column;
  }

  private static String columnForProperty(EntityMetadata metadata, String property) {
    if (property == null || property.isBlank())
      throw new PersistenceException("query property must not be blank");
    if (metadata.id().fieldName().equals(property)) return metadata.id().columnName();
    if (metadata.version() != null && metadata.version().fieldName().equals(property)) {
      return metadata.version().columnName();
    }
    for (ColumnInfo column : metadata.columns()) {
      if (column.fieldName().equals(property)) return column.columnName();
    }
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      for (ColumnInfo column : embedded.columns()) {
        if ((embedded.fieldName() + "." + column.fieldName()).equals(property))
          return column.columnName();
      }
    }
    for (RelationInfo relation : metadata.relations()) {
      if ((relation.kind() == EntityMetadata.RelationKind.MANY_TO_ONE
              || (relation.kind() == EntityMetadata.RelationKind.ONE_TO_ONE
                  && relation.mappedBy().isEmpty()))
          && relation.fieldName().equals(property)) {
        return relation.joinColumn();
      }
    }
    throw new PersistenceException("unknown query property: " + property);
  }

  private static String[] rawColumns(EntityMetadata metadata) {
    List<String> columns = new ArrayList<>();
    columns.add(metadata.id().columnName());
    if (metadata.version() != null) columns.add(metadata.version().columnName());
    for (ColumnInfo column : metadata.columns()) columns.add(column.columnName());
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      for (ColumnInfo column : embedded.columns()) columns.add(column.columnName());
    }
    for (RelationInfo relation : metadata.relations()) {
      if (relation.kind() == EntityMetadata.RelationKind.MANY_TO_ONE
          || (relation.kind() == EntityMetadata.RelationKind.ONE_TO_ONE
              && relation.mappedBy().isEmpty())) {
        columns.add(relation.joinColumn());
      }
    }
    return columns.toArray(String[]::new);
  }
}
