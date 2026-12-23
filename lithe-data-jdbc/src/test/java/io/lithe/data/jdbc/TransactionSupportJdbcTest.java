package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.TransactionDefinition;
import io.lithe.data.TransactionIsolation;
import io.lithe.data.TransactionPropagation;
import io.lithe.data.TransactionSupport;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class TransactionSupportJdbcTest {

  @Test
  void transactionalDataAccessOperationsJoinActiveTransaction() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      access
          .transaction()
          .required(
              session -> {
                assertEquals(1, access.update("update t set x = 1"));
                assertEquals(1, access.operations().update("update t set x = 2"));
                return null;
              });
      assertTrue(jdbc.calls.contains("conn.commit"));
      assertFalse(jdbc.calls.contains("conn.rollback"));
      assertTrue(jdbc.autoCommit);
      assertFalse(jdbc.readOnly);
    }
  }

  @Test
  void commitsSuccessAndRollsBackRuntimeFailures() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      String value =
          TransactionSupport.execute(
              access,
              TransactionDefinition.defaultRequired(),
              new Class<?>[0],
              new Class<?>[0],
              () -> "ok");
      assertEquals("ok", value);
      assertTrue(jdbc.calls.contains("conn.commit"));
      assertFalse(jdbc.calls.contains("conn.rollback"));

      jdbc.calls.clear();
      IllegalStateException failure =
          assertThrows(
              IllegalStateException.class,
              () ->
                  TransactionSupport.execute(
                      access,
                      TransactionDefinition.defaultRequired(),
                      new Class<?>[0],
                      new Class<?>[0],
                      () -> {
                        throw new IllegalStateException("boom");
                      }));
      assertEquals("boom", failure.getMessage());
      assertTrue(jdbc.calls.contains("conn.rollback"));
      assertFalse(jdbc.calls.contains("conn.commit"));
    }
  }

  @Test
  void supportsCheckedRollbackRulesAndAttributes() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    TransactionDefinition definition =
        TransactionDefinition.builder()
            .propagation(TransactionPropagation.REQUIRES_NEW)
            .isolation(TransactionIsolation.SERIALIZABLE)
            .readOnly(true)
            .build();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      IOException checked =
          assertThrows(
              IOException.class,
              () ->
                  TransactionSupport.execute(
                      access,
                      definition,
                      new Class<?>[0],
                      new Class<?>[0],
                      () -> {
                        throw new IOException("checked");
                      }));
      assertEquals("checked", checked.getMessage());
      assertTrue(jdbc.calls.contains("conn.commit"));
      assertTrue(jdbc.isolationSetCount >= 2);
      assertEquals(java.sql.Connection.TRANSACTION_READ_COMMITTED, jdbc.isolation);
      assertFalse(jdbc.readOnly);
      assertTrue(jdbc.autoCommit);

      jdbc.calls.clear();
      assertThrows(
          IOException.class,
          () ->
              TransactionSupport.execute(
                  access,
                  definition,
                  new Class<?>[] {IOException.class},
                  new Class<?>[0],
                  () -> {
                    throw new IOException("rolled back");
                  }));
      assertTrue(jdbc.calls.contains("conn.rollback"));
      assertFalse(jdbc.calls.contains("conn.commit"));

      jdbc.calls.clear();
      assertThrows(
          IllegalStateException.class,
          () ->
              TransactionSupport.execute(
                  access,
                  TransactionDefinition.defaultRequired(),
                  new Class<?>[0],
                  new Class<?>[] {IllegalStateException.class},
                  () -> {
                    throw new IllegalStateException("commit");
                  }));
      assertTrue(jdbc.calls.contains("conn.commit"));
      assertFalse(jdbc.calls.contains("conn.rollback"));
    }
  }
}
