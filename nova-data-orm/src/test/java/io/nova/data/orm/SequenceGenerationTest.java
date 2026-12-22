package io.nova.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.data.DataAccess;
import io.nova.data.DataTransaction;
import io.nova.data.SqlOperations;
import io.nova.data.TransactionContext;
import io.nova.data.TransactionIsolation;
import io.nova.data.dialect.Dialect;
import io.nova.data.dialect.DialectCapabilities;
import io.nova.data.orm.annotation.Entity;
import io.nova.data.orm.annotation.GeneratedValue;
import io.nova.data.orm.annotation.GenerationType;
import io.nova.data.orm.annotation.Id;
import io.nova.data.orm.annotation.Table;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Verifies GenerationType.SEQUENCE fetches the next sequence value before insert. */
class SequenceGenerationTest {

  @Entity
  @Table(name = "seq_items")
  public static class SeqItem {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, sequenceName = "seq_items_id_seq")
    Long id;

    String name;
  }

  /** Minimal dialect that supports sequences (for example PostgreSQL). */
  private static final Dialect SEQ_DIALECT =
      new Dialect() {
        @Override
        public String name() {
          return "TestSeq";
        }

        @Override
        public String quoteIdentifier(String identifier) {
          return "\"" + identifier + "\"";
        }

        @Override
        public String paginate(String sql, long limit, long offset) {
          return sql + " LIMIT " + limit + " OFFSET " + offset;
        }

        @Override
        public String escapeLike(String literal) {
          return literal;
        }

        @Override
        public String forUpdateClause() {
          return "FOR UPDATE";
        }

        @Override
        public String forShareClause() {
          return "FOR SHARE";
        }

        @Override
        public String sequenceNextValSql(String sequenceName) {
          return "SELECT nextval('" + sequenceName + "')";
        }

        @Override
        public DialectCapabilities capabilities() {
          return new DialectCapabilities(
              true,
              false,
              true,
              true,
              false,
              Set.of(TransactionIsolation.READ_COMMITTED));
        }
      };

  private static final class FakeAccess implements DataAccess {
    final AtomicLong sequence = new AtomicLong(100);
    final List<String> executed = new java.util.ArrayList<>();
    private final SqlOperations sql =
        (SqlOperations)
            Proxy.newProxyInstance(
                SqlOperations.class.getClassLoader(),
                new Class<?>[] {SqlOperations.class},
                (proxy, method, args) -> {
                  String name = method.getName();
                  if (args != null
                      && args.length > 0
                      && args[0] instanceof String statement) {
                    executed.add(statement);
                    if (name.equals("queryForLong")) {
                      return sequence.incrementAndGet();
                    }
                  }
                  Class<?> r = method.getReturnType();
                  if (r == Optional.class) return Optional.empty();
                  if (r == List.class) return List.of();
                  if (r == Stream.class) return Stream.empty();
                  if (r == boolean.class) return false;
                  if (r == int.class) return 1;
                  if (r == long.class) return 0L;
                  if (r == int[].class) return new int[0];
                  if (r == SqlOperations.class) return proxy;
                  return null;
                });

    @Override
    public SqlOperations sql() {
      return sql;
    }

    @Override
    public DataTransaction transaction() {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<TransactionContext> currentTransaction() {
      return Optional.empty();
    }

    @Override
    public void close() {}
  }

  @Test
  void persistFetchesSequenceValueAndWritesId() {
    FakeAccess access = new FakeAccess();
    EntityManagerFactory factory =
        EntityManagerFactory.builder(access, SEQ_DIALECT)
            .loadGeneratedMetadata(SequenceGenerationTest.class.getClassLoader())
            .build();
    EntityManager em = factory.createEntityManager(access.sql());
    SeqItem item = new SeqItem();
    item.name = "seq";
    em.persist(item);
    em.flush();

    assertEquals(101L, item.id, "sequence value must be assigned to the id field");
    assertTrue(
        access.executed.stream().anyMatch(s -> s.contains("nextval('seq_items_id_seq')")),
        "sequence SQL must be executed: " + access.executed);
    assertTrue(
        access.executed.stream().anyMatch(s -> s.startsWith("INSERT")),
        "insert must be executed after sequence fetch: " + access.executed);
  }
}
