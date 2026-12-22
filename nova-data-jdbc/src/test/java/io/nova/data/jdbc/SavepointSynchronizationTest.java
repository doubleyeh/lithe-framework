package io.nova.data.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.data.TransactionSynchronization;
import org.junit.jupiter.api.Test;

/** Verifies that nested and explicit savepoints notify registered synchronizations. */
class SavepointSynchronizationTest {

  private static final class Sync implements TransactionSynchronization {
    int before;
    int released;
    int rolledBack;
    Object token = new Object();

    @Override
    public Object beforeSavepoint(String name) {
      before++;
      return token;
    }

    @Override
    public void afterSavepointRelease(String name, Object token) {
      released++;
    }

    @Override
    public void afterSavepointRollback(String name, Object token, boolean committed) {
      rolledBack++;
    }
  }

  @Test
  void nestedFailureNotifiesSavepointRollback() {
    JdbcEdgeTest.FakeJdbc fake = new JdbcEdgeTest.FakeJdbc();
    Sync sync = new Sync();
    try (JdbcDataAccess access = JdbcDataAccess.create(fake.dataSource())) {
      access
          .transaction()
          .required(
              session -> {
                access.currentTransaction().orElseThrow().registerSynchronization(sync);
                assertThrows(
                    IllegalStateException.class,
                    () ->
                        access
                            .transaction()
                            .nested(
                                inner -> {
                                  throw new IllegalStateException("boom");
                                }));
                return null;
              });
      assertEquals(1, sync.before);
      assertEquals(1, sync.rolledBack);
      assertEquals(0, sync.released);
    }
  }

  @Test
  void nestedSuccessNotifiesSavepointRelease() {
    JdbcEdgeTest.FakeJdbc fake = new JdbcEdgeTest.FakeJdbc();
    Sync sync = new Sync();
    try (JdbcDataAccess access = JdbcDataAccess.create(fake.dataSource())) {
      access
          .transaction()
          .required(
              session -> {
                access.currentTransaction().orElseThrow().registerSynchronization(sync);
                String result =
                    access.transaction().nested(inner -> "ok");
                assertEquals("ok", result);
                return null;
              });
      assertEquals(1, sync.before);
      assertEquals(1, sync.released);
      assertEquals(0, sync.rolledBack);
    }
  }

  @Test
  void explicitSavepointApiNotifiesSynchronizations() {
    JdbcEdgeTest.FakeJdbc fake = new JdbcEdgeTest.FakeJdbc();
    Sync sync = new Sync();
    try (JdbcDataAccess access = JdbcDataAccess.create(fake.dataSource())) {
      access
          .transaction()
          .required(
              session -> {
                access.currentTransaction().orElseThrow().registerSynchronization(sync);
                session.createSavepoint("sp");
                session.rollbackToSavepoint("sp");
                session.releaseSavepoint("sp");
                return null;
              });
      assertEquals(1, sync.before);
      assertEquals(1, sync.rolledBack);
      assertEquals(1, sync.released);
      assertTrue(fake.calls.contains("conn.setSavepoint"));
    }
  }
}
