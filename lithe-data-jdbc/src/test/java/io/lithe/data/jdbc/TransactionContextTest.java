package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.TransactionContext;
import io.lithe.data.TransactionDefinition;
import io.lithe.data.TransactionPropagation;
import io.lithe.data.TransactionSynchronization;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TransactionContextTest {

  @Test
  void exposesResourcesAndSynchronizationCallbacks() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    List<String> events = new ArrayList<>();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      assertTrue(access.currentTransaction().isEmpty());
      access
          .transaction()
          .required(
              session -> {
                TransactionContext context = access.currentTransaction().orElseThrow();
                assertFalse(context.isReadOnly());
                assertTrue(context.getResource(String.class).isEmpty());
                context.setResource(String.class, "resource");
                assertEquals("resource", context.getResource(String.class).orElseThrow());
                context.registerSynchronization(
                    new TransactionSynchronization() {
                      @Override
                      public void beforeCommit(boolean readOnly) {
                        events.add("before:" + readOnly);
                        assertTrue(access.currentTransaction().isPresent());
                      }

                      @Override
                      public void afterCompletion(boolean committed) {
                        events.add("after:" + committed);
                        assertTrue(access.currentTransaction().isEmpty());
                        assertTrue(jdbc.calls.contains("conn.commit"));
                      }
                    });
                return null;
              });
      assertEquals(List.of("before:false", "after:true"), events);
      assertTrue(access.currentTransaction().isEmpty());
    }
  }

  @Test
  void runsCompletionOnRollbackAndBeforeCommitFailure() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    List<Boolean> committed = new ArrayList<>();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      assertThrows(
          IllegalStateException.class,
          () ->
              access
                  .transaction()
                  .required(
                      session -> {
                        access
                            .currentTransaction()
                            .orElseThrow()
                            .registerSynchronization(
                                new TransactionSynchronization() {
                                  @Override
                                  public void afterCompletion(boolean value) {
                                    committed.add(value);
                                  }
                                });
                        throw new IllegalStateException("rollback");
                      }));
      assertEquals(List.of(false), committed);
      assertTrue(jdbc.calls.contains("conn.rollback"));
      assertFalse(jdbc.calls.contains("conn.commit"));

      jdbc.calls.clear();
      committed.clear();
      IllegalStateException failure =
          assertThrows(
              IllegalStateException.class,
              () ->
                  access
                      .transaction()
                      .required(
                          session -> {
                            TransactionContext context = access.currentTransaction().orElseThrow();
                            context.setResource(Integer.class, 7);
                            assertEquals(
                                Integer.valueOf(7),
                                context.getResource(Integer.class).orElseThrow());
                            context.registerSynchronization(
                                new TransactionSynchronization() {
                                  @Override
                                  public void beforeCommit(boolean readOnly) {
                                    throw new IllegalStateException("flush failed");
                                  }
                                });
                            context.registerSynchronization(
                                new TransactionSynchronization() {
                                  @Override
                                  public void beforeCommit(boolean readOnly) {
                                    throw new AssertionError("must stop after first failure");
                                  }

                                  @Override
                                  public void afterCompletion(boolean value) {
                                    committed.add(value);
                                  }
                                });
                            return null;
                          }));
      assertEquals("flush failed", failure.getMessage());
      assertTrue(jdbc.calls.contains("conn.rollback"));
      assertFalse(jdbc.calls.contains("conn.commit"));
      assertEquals(List.of(false), committed);
    }
  }

  @Test
  void requiresNewHasIndependentContextAndRestoresOuter() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    List<String> events = new ArrayList<>();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      TransactionDefinition readOnly =
          TransactionDefinition.builder()
              .propagation(TransactionPropagation.REQUIRES_NEW)
              .readOnly(true)
              .build();
      access
          .transaction()
          .required(
              outer -> {
                TransactionContext outerContext = access.currentTransaction().orElseThrow();
                assertFalse(outerContext.isReadOnly());
                outerContext.registerSynchronization(
                    new TransactionSynchronization() {
                      @Override
                      public void afterCompletion(boolean value) {
                        events.add("outer:" + value);
                      }
                    });
                access
                    .transaction()
                    .execute(
                        readOnly,
                        inner -> {
                          TransactionContext innerContext =
                              access.currentTransaction().orElseThrow();
                          assertNotSame(outerContext, innerContext);
                          assertTrue(innerContext.isReadOnly());
                          innerContext.registerSynchronization(
                              new TransactionSynchronization() {
                                @Override
                                public void afterCompletion(boolean value) {
                                  events.add("inner:" + value);
                                }
                              });
                          return null;
                        });
                assertEquals(outerContext, access.currentTransaction().orElseThrow());
                return null;
              });
      assertEquals(List.of("inner:true", "outer:true"), events);
      int neverResult =
          access
              .transaction()
              .never(
                  session -> {
                    assertTrue(access.currentTransaction().isEmpty());
                    return 0;
                  });
      assertEquals(0, neverResult);
    }
  }
}
