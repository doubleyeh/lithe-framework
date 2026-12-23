package io.lithe.data;

import java.util.Objects;

/** Runtime support for compile-time generated declarative transaction proxies. */
public final class TransactionSupport {

  /** Invocation of a transactional target method. */
  @FunctionalInterface
  public interface TransactionInvocation<T> {
    T proceed() throws Throwable;
  }

  private TransactionSupport() {}

  /**
   * Executes an invocation inside a transaction boundary.
   *
   * <p>Runtime exceptions and errors roll back by default; checked exceptions commit unless listed
   * in {@code rollbackFor}. {@code noRollbackFor} takes precedence over {@code rollbackFor} and
   * over the default rule.
   */
  public static <T> T execute(
      DataAccess dataAccess,
      TransactionDefinition definition,
      Class<?>[] rollbackFor,
      Class<?>[] noRollbackFor,
      TransactionInvocation<T> invocation) {
    Objects.requireNonNull(dataAccess, "dataAccess");
    Objects.requireNonNull(definition, "definition");
    Objects.requireNonNull(invocation, "invocation");
    Class<?>[] rollbackTypes = rollbackFor == null ? new Class<?>[0] : rollbackFor.clone();
    Class<?>[] noRollbackTypes = noRollbackFor == null ? new Class<?>[0] : noRollbackFor.clone();
    Throwable[] deferred = new Throwable[1];
    try {
      T result =
          dataAccess
              .transaction()
              .execute(
                  definition,
                  session -> {
                    try {
                      return invocation.proceed();
                    } catch (Throwable failure) {
                      if (shouldRollback(failure, rollbackTypes, noRollbackTypes)) {
                        throw new RollbackSignal(failure);
                      }
                      deferred[0] = failure;
                      return null;
                    }
                  });
      if (deferred[0] != null) {
        sneakyThrow(deferred[0]);
      }
      return result;
    } catch (RollbackSignal signal) {
      sneakyThrow(signal.failure);
      return null;
    }
  }

  static boolean shouldRollback(
      Throwable failure, Class<?>[] rollbackFor, Class<?>[] noRollbackFor) {
    if (matches(noRollbackFor, failure)) {
      return false;
    }
    if (matches(rollbackFor, failure)) {
      return true;
    }
    return failure instanceof RuntimeException || failure instanceof Error;
  }

  private static boolean matches(Class<?>[] types, Throwable failure) {
    for (Class<?> type : types) {
      if (type != null && type.isInstance(failure)) {
        return true;
      }
    }
    return false;
  }

  @SuppressWarnings("unchecked")
  private static <E extends Throwable> void sneakyThrow(Throwable failure) throws E {
    throw (E) failure;
  }

  private static final class RollbackSignal extends RuntimeException {
    private final Throwable failure;

    private RollbackSignal(Throwable failure) {
      super(null, failure, false, false);
      this.failure = failure;
    }
  }
}
