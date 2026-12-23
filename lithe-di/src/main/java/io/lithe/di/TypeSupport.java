package io.lithe.di;

import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.HashMap;
import java.util.Map;

final class TypeSupport {

  private TypeSupport() {}

  static Class<?> rawClass(Type type) {
    if (type instanceof Class<?> clazz) {
      return clazz;
    }
    if (type instanceof ParameterizedType parameterized) {
      return (Class<?>) parameterized.getRawType();
    }
    return Object.class;
  }

  static boolean matches(BeanDefinition<?> definition, Type requested) {
    Type defined = definition.exposedType();
    if (requested instanceof Class<?> requestedClass) {
      return requestedClass.isAssignableFrom(rawClass(defined));
    }
    if (!(requested instanceof ParameterizedType requestedParameterized)) {
      return false;
    }
    Class<?> requestedRaw = (Class<?>) requestedParameterized.getRawType();
    if (!requestedRaw.isAssignableFrom(rawClass(defined))) {
      return false;
    }
    Type actual = findGenericSupertype(defined, requestedRaw);
    if (actual == null) {
      return false;
    }
    if (!(actual instanceof ParameterizedType actualParameterized)) {
      return false;
    }
    return typesEqual(actualParameterized, requestedParameterized);
  }

  static Type findGenericSupertype(Type source, Class<?> target) {
    if (source instanceof Class<?> clazz) {
      if (clazz == target) {
        return clazz;
      }
      if (!target.isAssignableFrom(clazz)) {
        return null;
      }
      Type superclass = clazz.getGenericSuperclass();
      if (superclass != null) {
        Type found = findGenericSupertype(superclass, target);
        if (found != null) {
          return found;
        }
      }
      for (Type iface : clazz.getGenericInterfaces()) {
        Type found = findGenericSupertype(iface, target);
        if (found != null) {
          return found;
        }
      }
      return null;
    }
    if (source instanceof ParameterizedType parameterized) {
      Class<?> raw = (Class<?>) parameterized.getRawType();
      if (raw == target) {
        return parameterized;
      }
      if (!target.isAssignableFrom(raw)) {
        return null;
      }
      Map<TypeVariable<?>, Type> mapping = new HashMap<>();
      TypeVariable<?>[] variables = raw.getTypeParameters();
      Type[] arguments = parameterized.getActualTypeArguments();
      for (int i = 0; i < variables.length && i < arguments.length; i++) {
        mapping.put(variables[i], arguments[i]);
      }
      Type superclass = raw.getGenericSuperclass();
      if (superclass != null) {
        Type found = findGenericSupertype(substitute(superclass, mapping), target);
        if (found != null) {
          return found;
        }
      }
      for (Type iface : raw.getGenericInterfaces()) {
        Type found = findGenericSupertype(substitute(iface, mapping), target);
        if (found != null) {
          return found;
        }
      }
      return null;
    }
    if (source instanceof TypeVariable<?> variable) {
      for (Type bound : variable.getBounds()) {
        Type found = findGenericSupertype(bound, target);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  private static Type substitute(Type type, Map<TypeVariable<?>, Type> mapping) {
    if (type instanceof TypeVariable<?> variable) {
      return mapping.getOrDefault(variable, variable);
    }
    if (type instanceof ParameterizedType parameterized) {
      Type owner = parameterized.getOwnerType();
      Type[] arguments = parameterized.getActualTypeArguments();
      Type[] substituted = new Type[arguments.length];
      boolean changed = false;
      for (int i = 0; i < arguments.length; i++) {
        substituted[i] = substitute(arguments[i], mapping);
        changed |= substituted[i] != arguments[i];
      }
      if (!changed) {
        return type;
      }
      return new SimpleParameterizedType(owner, (Class<?>) parameterized.getRawType(), substituted);
    }
    if (type instanceof GenericArrayType array) {
      Type component = substitute(array.getGenericComponentType(), mapping);
      if (component == array.getGenericComponentType()) {
        return type;
      }
      return new SimpleGenericArrayType(component);
    }
    if (type instanceof WildcardType wildcard) {
      return type;
    }
    return type;
  }

  private static boolean typesEqual(Type left, Type right) {
    if (left == right) {
      return true;
    }
    if (left instanceof Class<?> leftClass && right instanceof Class<?> rightClass) {
      return leftClass == rightClass;
    }
    if (left instanceof ParameterizedType a && right instanceof ParameterizedType b) {
      if (a.getRawType() != b.getRawType()) {
        return false;
      }
      Type[] aArgs = a.getActualTypeArguments();
      Type[] bArgs = b.getActualTypeArguments();
      if (aArgs.length != bArgs.length) {
        return false;
      }
      for (int i = 0; i < aArgs.length; i++) {
        if (!typesEqual(aArgs[i], bArgs[i])) {
          return false;
        }
      }
      return true;
    }
    if (left instanceof WildcardType || right instanceof WildcardType) {
      return left.getTypeName().equals(right.getTypeName());
    }
    return left.equals(right);
  }

  private record SimpleParameterizedType(Type owner, Class<?> raw, Type[] arguments)
      implements ParameterizedType {
    @Override
    public Type[] getActualTypeArguments() {
      return arguments.clone();
    }

    @Override
    public Type getRawType() {
      return raw;
    }

    @Override
    public Type getOwnerType() {
      return owner;
    }
  }

  private record SimpleGenericArrayType(Type component) implements GenericArrayType {
    @Override
    public Type getGenericComponentType() {
      return component;
    }
  }
}
