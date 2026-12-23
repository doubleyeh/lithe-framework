package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.TransactionDefinition;
import io.lithe.data.TransactionException;
import io.lithe.data.TransactionIsolation;
import io.lithe.data.TransactionPropagation;
import org.junit.jupiter.api.Test;

class JdbcTransactionMoreTest {

  @Test
  void topLevelPropagationsAndParticipateCheckedFailure() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      assertEquals("r", access.transaction().requiresNew(s -> "r"));
      assertEquals("n", access.transaction().nested(s -> "n"));
      assertEquals("s", access.transaction().supports(s -> "s"));
      assertEquals("v", access.transaction().never(s -> "v"));
      assertThrows(TransactionException.class, () -> access.transaction().mandatory(s -> "m"));

      TransactionException ex =
          assertThrows(
              TransactionException.class,
              () ->
                  access
                      .transaction()
                      .required(
                          outer -> {
                            access
                                .transaction()
                                .required(
                                    inner -> {
                                      throw new Exception("checked");
                                    });
                            return null;
                          }));
      assertEquals("transaction failed", ex.getMessage());

      // rollback failure suppressed when callback throws primary
      jdbc.failRollback = true;
      assertThrows(
          IllegalStateException.class,
          () ->
              access
                  .transaction()
                  .required(
                      s -> {
                        throw new IllegalStateException("primary");
                      }));
      jdbc.failRollback = false;
    }
  }

  @Test
  void restoreFailuresAreSuppressedAndBeginFailureCloseIsIgnored() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    jdbc.failAutoCommitRestore = true;
    jdbc.failIsolationRestore = true;
    jdbc.failReadOnlyRestore = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      TransactionDefinition def =
          TransactionDefinition.builder()
              .propagation(TransactionPropagation.REQUIRED)
              .isolation(TransactionIsolation.SERIALIZABLE)
              .readOnly(true)
              .build();
      IllegalStateException ex =
          assertThrows(
              IllegalStateException.class,
              () ->
                  access
                      .transaction()
                      .execute(
                          def,
                          s -> {
                            throw new IllegalStateException("primary");
                          }));
      assertEquals(3, ex.getSuppressed().length);
    }

    JdbcEdgeTest.FakeJdbc beginFail = new JdbcEdgeTest.FakeJdbc();
    beginFail.failSetAutoCommit = true;
    beginFail.failClose = true;
    beginFail.closeSqlException = new java.sql.SQLException("close", "S", 1);
    try (JdbcDataAccess access = JdbcDataAccess.create(beginFail.dataSource())) {
      assertThrows(TransactionException.class, () -> access.transaction().required(s -> null));
      // close failures during restore also suppressed if begin changed isolation first
      beginFail.failSetAutoCommit = false;
      beginFail.failIsolationRestore = true;
      beginFail.isolationSetCount = 1;
      // begin failure at readOnly change? use failSetReadOnly
      beginFail.failSetReadOnly = true;
      assertThrows(
          TransactionException.class,
          () ->
              access
                  .transaction()
                  .execute(
                      TransactionDefinition.builder()
                          .propagation(TransactionPropagation.REQUIRED)
                          .isolation(TransactionIsolation.SERIALIZABLE)
                          .readOnly(true)
                          .build(),
                      s -> null));
    }
  }
}
