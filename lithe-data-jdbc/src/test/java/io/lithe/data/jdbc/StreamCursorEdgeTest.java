package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.SqlEvent;
import io.lithe.data.SqlOperations;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Spliterator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class StreamCursorEdgeTest {

  @Test
  void streamLifecycleEventsAndFailurePaths() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    jdbc.rows = List.<Object[]>of(new Object[] {1}, new Object[] {2}, new Object[] {3});
    List<SqlEvent> events = new ArrayList<>();
    try (JdbcDataAccess access =
        JdbcDataAccess.builder(jdbc.dataSource()).fetchSize(10).sqlListener(events::add).build()) {
      SqlOperations sql = access.sql();
      // normal stream with events
      List<Object> collected = sql.stream("select c1 from t", r -> r.getObject(1)).toList();
      assertEquals(List.of(1, 2, 3), collected);
      assertTrue(events.stream().anyMatch(SqlEvent::success));

      // closed cursor rejects advance
      Stream<Object> stream = sql.stream("select c1 from t", r -> r.getObject(1));
      Spliterator<Object> spliterator = stream.spliterator();
      assertTrue(spliterator.tryAdvance(x -> {}));
      stream.close();
      assertThrows(IllegalStateException.class, () -> spliterator.tryAdvance(x -> {}));

      // exhausted cursor stops
      jdbc.rows = new ArrayList<>();
      assertEquals(0, sql.stream("select c1 from t", r -> r.getObject(1)).count());

      // mapper failure closes quietly and rethrows
      jdbc.rows = List.<Object[]>of(new Object[] {1});
      assertThrows(
          IllegalStateException.class,
          () ->
              sql.stream(
                      "select c1 from t",
                      r -> {
                        throw new IllegalStateException("map");
                      })
                  .toList());

      // open failure emits failure event and throws SqlExecutionException
      events.clear();
      jdbc.rows = List.<Object[]>of(new Object[] {1});
      jdbc.failExecute = true;
      assertThrows(
          RuntimeException.class,
          () -> {
            try (Stream<Object> s = sql.stream("select c1 from t", r -> r.getObject(1))) {
              s.findFirst();
            }
          });
      assertTrue(events.stream().anyMatch(e -> !e.success()));
      jdbc.failExecute = false;

      // forEach success and consumer failure with cleanup failure suppression
      jdbc.rows = List.<Object[]>of(new Object[] {1}, new Object[] {2});
      AtomicInteger seen = new AtomicInteger();
      assertDoesNotThrow(
          () -> sql.forEach("select c1 from t", r -> r.getObject(1), x -> seen.incrementAndGet()));
      assertEquals(2, seen.get());

      jdbc.failStatementClose = true;
      assertThrows(
          IllegalStateException.class,
          () ->
              sql.forEach(
                  "select c1 from t",
                  r -> r.getObject(1),
                  x -> {
                    throw new IllegalStateException("consumer");
                  }));
      // close failure without primary propagates when closing an open cursor
      assertThrows(
          RuntimeException.class,
          () -> {
            try (Stream<Object> s = sql.stream("select c1 from t", r -> r.getObject(1))) {
              s.findFirst();
            }
          });
      jdbc.failStatementClose = false;

      // combined close failures: resultSet + statement + connection
      jdbc.failResultClose = true;
      jdbc.failStatementClose = true;
      jdbc.failClose = true;
      jdbc.closeSqlException = new java.sql.SQLException("conn close", "S20", 20);
      assertThrows(
          RuntimeException.class,
          () -> {
            try (Stream<Object> s = sql.stream("select c1 from t", r -> r.getObject(1))) {
              s.findFirst();
            }
          });
      jdbc.failResultClose = false;
      jdbc.failStatementClose = false;
      jdbc.failClose = false;
      jdbc.closeSqlException = null;

      // try-with-resources iterator path
      jdbc.rows = List.<Object[]>of(new Object[] {4});
      try (Stream<Object> s = sql.stream("select c1 from t", r -> r.getObject(1))) {
        Iterator<Object> it = s.iterator();
        assertEquals(4, it.next());
        assertFalse(it.hasNext());
      }
    }
  }
}
