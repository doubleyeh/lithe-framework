package io.lithe.data.orm;

import java.lang.reflect.Method;
import java.util.concurrent.Callable;
import net.bytebuddy.implementation.bind.annotation.AllArguments;
import net.bytebuddy.implementation.bind.annotation.FieldValue;
import net.bytebuddy.implementation.bind.annotation.Origin;
import net.bytebuddy.implementation.bind.annotation.RuntimeType;
import net.bytebuddy.implementation.bind.annotation.SuperCall;
import net.bytebuddy.implementation.bind.annotation.This;

/** ByteBuddy method delegation interceptor that initializes lazy to-one proxies. */
public final class LazyProxyInterceptor {

  private LazyProxyInterceptor() {}

  @RuntimeType
  public static Object intercept(
      @SuperCall Callable<?> superCall,
      @Origin Method method,
      @AllArguments Object[] args,
      @This Object self,
      @FieldValue("__litheLazyState") LazyToOneState state)
      throws Exception {
    if (method.getDeclaringClass() == Object.class) {
      return switch (method.getName()) {
        case "hashCode" -> System.identityHashCode(self);
        case "equals" -> self == args[0];
        case "toString" ->
            "LazyProxy["
                + (state == null ? "?" : state.entry.metadata.entityType().getSimpleName())
                + ":"
                + (state == null ? "?" : state.targetId())
                + "]";
        default -> superCall.call();
      };
    }
    if (state != null) state.ensureInitialized();
    return superCall.call();
  }
}
