package io.lithe.data;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declarative transaction boundary for LITHE AOT beans.
 *
 * <p>Applied on a class, the annotation applies to all eligible instance methods declared by that
 * class. Applied on a method, it overrides class-level attributes for that method. The AOT
 * processor generates a compile-time delegate subclass; the bean definition must be able to resolve
 * a {@link DataAccess} bean from the {@code BeanFactory}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface Transactional {

  TransactionPropagation propagation() default TransactionPropagation.REQUIRED;

  TransactionIsolation isolation() default TransactionIsolation.DEFAULT;

  boolean readOnly() default false;

  /**
   * Transaction timeout in milliseconds; {@code -1} means no explicit timeout and must be greater
   * than zero when specified.
   */
  long timeoutMillis() default -1;

  /** Exceptions that always trigger rollback. */
  Class<? extends Throwable>[] rollbackFor() default {};

  /** Exceptions that never trigger rollback; takes precedence over {@link #rollbackFor()}. */
  Class<? extends Throwable>[] noRollbackFor() default {};

  /**
   * Optional {@link DataAccess} bean name/qualifier used by this transaction boundary.
   *
   * <p>When empty (the default) the AOT-generated proxy resolves the unique {@link DataAccess} bean
   * via {@code getBean(DataAccess.class)}. Set this when multiple DataAccess beans are registered
   * so the proxy resolves {@code getBean(DataAccess.class, dataSource)} instead.
   */
  String dataSource() default "";
}
