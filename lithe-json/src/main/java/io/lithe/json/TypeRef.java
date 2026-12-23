package io.lithe.json;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Objects;

/** Captures a generic Java type for JSON decoding. */
public abstract class TypeRef<T> {

  private final Type type;

  protected TypeRef() {
    Type superclass = getClass().getGenericSuperclass();
    if (!(superclass instanceof ParameterizedType parameterized)) {
      throw new IllegalStateException("TypeRef must be subclassed with a concrete type argument");
    }
    this.type = parameterized.getActualTypeArguments()[0];
  }

  private TypeRef(Type type) {
    this.type = Objects.requireNonNull(type, "type");
  }

  public Type type() {
    return type;
  }

  /**
   * Creates a type reference for a non-generic class.
   *
   * @param type class token
   * @param <T> target type
   * @return type reference
   */
  public static <T> TypeRef<T> of(Class<T> type) {
    Objects.requireNonNull(type, "type");
    return new SimpleTypeRef<>(type);
  }

  private static final class SimpleTypeRef<T> extends TypeRef<T> {
    private SimpleTypeRef(Type type) {
      super(type);
    }
  }
}
