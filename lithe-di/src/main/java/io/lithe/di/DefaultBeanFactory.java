package io.lithe.di;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/** Default explicit, constructor-injection-first dependency container. */
public final class DefaultBeanFactory implements BeanFactory {

  private final Map<String, BeanDefinition<?>> definitionsByName = new LinkedHashMap<>();
  private final List<BeanDefinition<?>> definitions = new ArrayList<>();
  private final Map<String, Integer> registrationOrder = new HashMap<>();
  private final Map<String, Object> singletons = new ConcurrentHashMap<>();
  private final Map<String, ReentrantLock> singletonLocks = new ConcurrentHashMap<>();
  private final List<BeanDefinition<?>> creationOrder =
      Collections.synchronizedList(new ArrayList<>());
  private final ThreadLocal<Deque<String>> creationStack = ThreadLocal.withInitial(ArrayDeque::new);
  private final Object lifecycleLock = new Object();
  private volatile BeanFactoryState state = BeanFactoryState.NEW;

  public DefaultBeanFactory() {}

  public DefaultBeanFactory register(BeanDefinition<?> definition) {
    Objects.requireNonNull(definition, "definition");
    synchronized (lifecycleLock) {
      if (state != BeanFactoryState.NEW) {
        throw new IllegalStateException("bean definitions are frozen after initialization starts");
      }
      if (definitionsByName.containsKey(definition.name())) {
        throw new LitheBeanException(
            LitheBeanException.Reason.DUPLICATE_BEAN, "duplicate bean name: " + definition.name());
      }
      registrationOrder.put(definition.name(), definitions.size());
      definitionsByName.put(definition.name(), definition);
      definitions.add(definition);
    }
    return this;
  }

  public BeanFactoryState state() {
    return state;
  }

  /** Freezes definitions, validates dependency graph and eagerly creates non-lazy singletons. */
  public void initialize() {
    synchronized (lifecycleLock) {
      if (state != BeanFactoryState.NEW) {
        throw new IllegalStateException("bean factory can only be initialized once from NEW");
      }
      state = BeanFactoryState.INITIALIZING;
      try {
        validateDependsOn();
        detectStaticCycles();
        for (BeanDefinition<?> definition : List.copyOf(definitions)) {
          if (definition.scope() == Scope.SINGLETON && !definition.lazy()) {
            getSingleton(definition);
          }
        }
        state = BeanFactoryState.READY;
      } catch (Throwable failure) {
        destroyCreatedQuietly(failure);
        state = BeanFactoryState.FAILED;
        if (failure instanceof Error error) {
          throw error;
        }
        if (failure instanceof LitheBeanException beanException) {
          throw beanException;
        }
        throw new LitheBeanException(
            LitheBeanException.Reason.INITIALIZATION_FAILED,
            "bean container initialization failed",
            failure);
      }
    }
  }

  /** Destroys created singletons in reverse creation order; idempotent. */
  public void close() {
    synchronized (lifecycleLock) {
      if (state == BeanFactoryState.STOPPED) {
        return;
      }
      if (state == BeanFactoryState.NEW) {
        state = BeanFactoryState.STOPPED;
        return;
      }
      if (state == BeanFactoryState.FAILED) {
        destroyCreatedQuietly(null);
        state = BeanFactoryState.STOPPED;
        return;
      }
      state = BeanFactoryState.STOPPING;
      Throwable firstFailure = destroyCreated(null);
      state = BeanFactoryState.STOPPED;
      if (firstFailure != null) {
        throw new LitheBeanException(
            LitheBeanException.Reason.DESTROY_FAILED, "bean destruction failed", firstFailure);
      }
    }
  }

  @Override
  public <T> T getBean(Class<T> type) {
    Objects.requireNonNull(type, "type");
    ensureLookupAllowed();
    return cast(resolveBeanByType(type, null), type);
  }

  @Override
  public <T> T getBean(Class<T> type, String qualifier) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(qualifier, "qualifier");
    ensureLookupAllowed();
    return cast(resolveBeanByType(type, qualifier), type);
  }

  @Override
  public Object getBean(Type type) {
    Objects.requireNonNull(type, "type");
    ensureLookupAllowed();
    return resolveType(type, null);
  }

  @Override
  public <T> T getBean(TypeRef<T> typeRef) {
    Objects.requireNonNull(typeRef, "typeRef");
    ensureLookupAllowed();
    return cast(resolveType(typeRef.type(), null), rawClass(typeRef.type()));
  }

  @Override
  public Object getBean(String name) {
    Objects.requireNonNull(name, "name");
    ensureLookupAllowed();
    return getBeanByName(name);
  }

  @Override
  public <T> Optional<T> getBeanOptional(Class<T> type) {
    Objects.requireNonNull(type, "type");
    ensureLookupAllowed();
    List<BeanDefinition<?>> candidates = findCandidates(type, null);
    if (candidates.isEmpty()) {
      return Optional.empty();
    }
    if (candidates.size() > 1) {
      throw multipleCandidates(type, candidates);
    }
    return Optional.of(cast(getBeanByDefinition(candidates.get(0)), type));
  }

  @Override
  public <T> List<T> getBeans(Class<T> type) {
    Objects.requireNonNull(type, "type");
    ensureLookupAllowed();
    List<BeanDefinition<?>> candidates = sortedForCollection(findCandidates(type, null));
    List<T> result = new ArrayList<>(candidates.size());
    for (BeanDefinition<?> candidate : candidates) {
      result.add(cast(getBeanByDefinition(candidate), type));
    }
    return List.copyOf(result);
  }

  @Override
  public <T> Map<String, T> getBeansMap(Class<T> type) {
    Objects.requireNonNull(type, "type");
    ensureLookupAllowed();
    List<BeanDefinition<?>> candidates = sortedForCollection(findCandidates(type, null));
    Map<String, T> result = new LinkedHashMap<>();
    for (BeanDefinition<?> candidate : candidates) {
      result.put(candidate.name(), cast(getBeanByDefinition(candidate), type));
    }
    return Collections.unmodifiableMap(result);
  }

  @Override
  public <T> Provider<T> getProvider(Class<T> type) {
    Objects.requireNonNull(type, "type");
    ensureLookupAllowed();
    return () -> {
      ensureLookupAllowed();
      return cast(resolveBeanByType(type, null), type);
    };
  }

  @Override
  public boolean containsBean(Class<?> type) {
    Objects.requireNonNull(type, "type");
    return !findCandidates(type, null).isEmpty();
  }

  @Override
  public boolean containsBean(String name) {
    Objects.requireNonNull(name, "name");
    return definitionsByName.containsKey(name);
  }

  private void ensureLookupAllowed() {
    BeanFactoryState current = state;
    switch (current) {
      case READY, INITIALIZING -> {
        return;
      }
      case FAILED ->
          throw new LitheBeanException(
              LitheBeanException.Reason.CONTAINER_FAILED, "bean container is in FAILED state");
      case STOPPING, STOPPED ->
          throw new LitheBeanException(
              LitheBeanException.Reason.CONTAINER_STOPPED, "bean container is stopped");
      case NEW ->
          throw new LitheBeanException(
              LitheBeanException.Reason.CONTAINER_NOT_READY, "bean container is not initialized");
      default ->
          throw new LitheBeanException(
              LitheBeanException.Reason.CONTAINER_NOT_READY, "bean container is not ready");
    }
  }

  private Object resolveType(Type type, String qualifier) {
    if (type instanceof ParameterizedType parameterized) {
      Class<?> raw = (Class<?>) parameterized.getRawType();
      Type[] arguments = parameterized.getActualTypeArguments();
      if (raw == Provider.class) {
        requireTypeArgument(parameterized, 1);
        Type target = arguments[0];
        return (Provider<Object>)
            () -> {
              ensureLookupAllowed();
              return resolveType(target, qualifier);
            };
      }
      if (raw == Optional.class) {
        requireTypeArgument(parameterized, 1);
        return resolveOptional(arguments[0], qualifier);
      }
      if (raw == List.class || raw == Collection.class || raw == Set.class) {
        requireTypeArgument(parameterized, 1);
        List<Object> beans = resolveAll(arguments[0], qualifier);
        if (raw == Set.class) {
          return Collections.unmodifiableSet(new LinkedHashSet<>(beans));
        }
        return List.copyOf(beans);
      }
      if (raw == Map.class) {
        if (arguments.length != 2 || arguments[0] != String.class) {
          throw new LitheBeanException(
              LitheBeanException.Reason.INVALID_DEFINITION,
              "Map injection requires Map<String, T> type arguments");
        }
        List<BeanDefinition<?>> candidates =
            sortedForCollection(findCandidates(arguments[1], qualifier));
        Map<String, Object> map = new LinkedHashMap<>();
        for (BeanDefinition<?> candidate : candidates) {
          map.put(candidate.name(), getBeanByDefinition(candidate));
        }
        return Collections.unmodifiableMap(map);
      }
      return resolveBeanByType(type, qualifier);
    }
    if (type instanceof Class<?> clazz) {
      if (clazz == Provider.class
          || clazz == Optional.class
          || clazz == List.class
          || clazz == Collection.class
          || clazz == Set.class
          || clazz == Map.class) {
        throw new LitheBeanException(
            LitheBeanException.Reason.INVALID_DEFINITION,
            "generic injection type " + clazz.getName() + " requires explicit type arguments");
      }
      if (clazz.isPrimitive()) {
        clazz = boxed(clazz);
      }
      return resolveBeanByType(clazz, qualifier);
    }
    return resolveBeanByType(type, qualifier);
  }

  private Optional<Object> resolveOptional(Type target, String qualifier) {
    List<BeanDefinition<?>> candidates = findCandidates(target, qualifier);
    if (candidates.isEmpty()) {
      return Optional.empty();
    }
    if (candidates.size() > 1) {
      throw multipleCandidates(target, candidates);
    }
    return Optional.of(getBeanByDefinition(candidates.get(0)));
  }

  private List<Object> resolveAll(Type target, String qualifier) {
    List<BeanDefinition<?>> candidates = sortedForCollection(findCandidates(target, qualifier));
    List<Object> beans = new ArrayList<>(candidates.size());
    for (BeanDefinition<?> candidate : candidates) {
      beans.add(getBeanByDefinition(candidate));
    }
    return beans;
  }

  private Object resolveBeanByType(Type type, String qualifier) {
    List<BeanDefinition<?>> candidates = findCandidates(type, qualifier);
    if (candidates.isEmpty()) {
      throw new LitheBeanException(
          LitheBeanException.Reason.NO_SUCH_BEAN,
          "no bean found for type "
              + type.getTypeName()
              + (qualifier == null ? "" : " and qualifier '" + qualifier + "'"));
    }
    if (candidates.size() > 1) {
      throw multipleCandidates(type, candidates);
    }
    return getBeanByDefinition(candidates.get(0));
  }

  private Object getBeanByName(String name) {
    BeanDefinition<?> definition = definitionsByName.get(name);
    if (definition == null) {
      throw new LitheBeanException(
          LitheBeanException.Reason.NO_SUCH_BEAN, "no bean found with name '" + name + "'");
    }
    return getBeanByDefinition(definition);
  }

  private Object getBeanByDefinition(BeanDefinition<?> definition) {
    if (definition.scope() == Scope.PROTOTYPE) {
      return createInstance(definition);
    }
    return getSingleton(definition);
  }

  private Object getSingleton(BeanDefinition<?> definition) {
    Object existing = singletons.get(definition.name());
    if (existing != null) {
      return existing;
    }
    ReentrantLock lock =
        singletonLocks.computeIfAbsent(definition.name(), key -> new ReentrantLock());
    lock.lock();
    try {
      existing = singletons.get(definition.name());
      if (existing != null) {
        return existing;
      }
      Object created = createInstance(definition);
      singletons.put(definition.name(), created);
      creationOrder.add(definition);
      return created;
    } finally {
      lock.unlock();
    }
  }

  private Object createInstance(BeanDefinition<?> definition) {
    Deque<String> stack = creationStack.get();
    if (stack.contains(definition.name())) {
      List<String> chain = new ArrayList<>(stack);
      chain.add(definition.name());
      throw new LitheBeanException(
          LitheBeanException.Reason.CIRCULAR_DEPENDENCY,
          "circular dependency detected: " + String.join(" -> ", chain));
    }
    stack.addLast(definition.name());
    try {
      for (String dependencyName : definition.dependsOn()) {
        BeanDefinition<?> dependency = definitionsByName.get(dependencyName);
        if (dependency == null) {
          throw new LitheBeanException(
              LitheBeanException.Reason.NO_SUCH_BEAN,
              "bean '" + definition.name() + "' depends on unknown bean '" + dependencyName + "'");
        }
        getBeanByDefinition(dependency);
      }
      Object instance;
      try {
        if (definition.creator() != null) {
          instance = definition.creator().create(this);
        } else {
          instance = instantiateByConstructor(definition);
        }
      } catch (LitheBeanException ex) {
        throw ex;
      } catch (InvocationTargetException ex) {
        Throwable target = ex.getTargetException() == null ? ex : ex.getTargetException();
        throw new LitheBeanException(
            LitheBeanException.Reason.CREATION_FAILED,
            "failed to create bean '" + definition.name() + "': " + target.getMessage(),
            target);
      } catch (Throwable ex) {
        throw new LitheBeanException(
            LitheBeanException.Reason.CREATION_FAILED,
            "failed to create bean '" + definition.name() + "': " + ex.getMessage(),
            ex);
      }
      if (instance == null) {
        throw new LitheBeanException(
            LitheBeanException.Reason.CREATION_FAILED,
            "bean '" + definition.name() + "' creator returned null");
      }
      if (definition.init() != null) {
        try {
          definition.init().accept(cast(instance, rawClass(definition.exposedType())));
        } catch (LitheBeanException ex) {
          throw ex;
        } catch (RuntimeException ex) {
          throw new LitheBeanException(
              LitheBeanException.Reason.CREATION_FAILED,
              "failed to initialize bean '" + definition.name() + "': " + ex.getMessage(),
              ex);
        }
      }
      return instance;
    } finally {
      stack.removeLast();
      if (stack.isEmpty()) {
        creationStack.remove();
      }
    }
  }

  @SuppressWarnings("unchecked")
  private Object instantiateByConstructor(BeanDefinition<?> definition)
      throws ReflectiveOperationException {
    Constructor<?> constructor = definition.constructor();
    Parameter[] parameters = constructor.getParameters();
    Object[] arguments = new Object[parameters.length];
    for (int i = 0; i < parameters.length; i++) {
      arguments[i] = resolveParameter(parameters[i]);
    }
    return constructor.newInstance(arguments);
  }

  private Object resolveParameter(Parameter parameter) {
    Qualifier qualifierAnnotation = parameter.getAnnotation(Qualifier.class);
    String qualifier = qualifierAnnotation == null ? null : qualifierAnnotation.value();
    return resolveType(parameter.getParameterizedType(), qualifier);
  }

  private List<BeanDefinition<?>> findCandidates(Type requested, String qualifier) {
    List<BeanDefinition<?>> candidates = new ArrayList<>();
    for (BeanDefinition<?> definition : definitions) {
      if (!TypeSupport.matches(definition, requested)) {
        continue;
      }
      if (qualifier != null && !matchesQualifier(definition, qualifier)) {
        continue;
      }
      candidates.add(definition);
    }
    return candidates;
  }

  private static boolean matchesQualifier(BeanDefinition<?> definition, String qualifier) {
    return definition.name().equals(qualifier) || definition.qualifiers().contains(qualifier);
  }

  private List<BeanDefinition<?>> sortedForCollection(List<BeanDefinition<?>> candidates) {
    List<BeanDefinition<?>> sorted = new ArrayList<>(candidates);
    sorted.sort(
        Comparator.comparingInt((BeanDefinition<?> def) -> def.order())
            .thenComparingInt(
                def -> registrationOrder.getOrDefault(def.name(), Integer.MAX_VALUE)));
    return sorted;
  }

  private static LitheBeanException multipleCandidates(
      Type requested, List<BeanDefinition<?>> candidates) {
    List<String> names = candidates.stream().map(BeanDefinition::name).toList();
    return new LitheBeanException(
        LitheBeanException.Reason.MULTIPLE_CANDIDATES,
        "multiple beans found for type " + requested.getTypeName() + ": " + names);
  }

  private void validateDependsOn() {
    for (BeanDefinition<?> definition : definitions) {
      for (String dependency : definition.dependsOn()) {
        if (!definitionsByName.containsKey(dependency)) {
          throw new LitheBeanException(
              LitheBeanException.Reason.NO_SUCH_BEAN,
              "bean '" + definition.name() + "' depends on unknown bean '" + dependency + "'");
        }
      }
    }
  }

  private void detectStaticCycles() {
    Map<String, Integer> marks = new HashMap<>();
    Deque<String> path = new ArrayDeque<>();
    for (BeanDefinition<?> definition : definitions) {
      visit(definition.name(), marks, path);
    }
  }

  private void visit(String name, Map<String, Integer> marks, Deque<String> path) {
    Integer mark = marks.get(name);
    if (mark != null) {
      if (mark == 1) {
        List<String> cycle = new ArrayList<>();
        boolean started = false;
        for (String node : path) {
          if (node.equals(name)) {
            started = true;
          }
          if (started) {
            cycle.add(node);
          }
        }
        cycle.add(name);
        throw new LitheBeanException(
            LitheBeanException.Reason.CIRCULAR_DEPENDENCY,
            "circular dependency detected: " + String.join(" -> ", cycle));
      }
      return;
    }
    marks.put(name, 1);
    path.addLast(name);
    BeanDefinition<?> definition = definitionsByName.get(name);
    for (String dependency : staticDependencies(definition)) {
      if (definitionsByName.containsKey(dependency)) {
        visit(dependency, marks, path);
      }
    }
    path.removeLast();
    marks.put(name, 2);
  }

  private List<String> staticDependencies(BeanDefinition<?> definition) {
    List<String> dependencies = new ArrayList<>(definition.dependsOn());
    if (definition.creator() != null || definition.constructor() == null) {
      return dependencies;
    }
    for (Parameter parameter : definition.constructor().getParameters()) {
      Type type = parameter.getParameterizedType();
      if (isDelayedOrCollectionType(type)) {
        continue;
      }
      Qualifier annotation = parameter.getAnnotation(Qualifier.class);
      String qualifier = annotation == null ? null : annotation.value();
      for (BeanDefinition<?> candidate : findCandidates(type, qualifier)) {
        dependencies.add(candidate.name());
      }
    }
    return dependencies;
  }

  private static boolean isDelayedOrCollectionType(Type type) {
    if (!(type instanceof ParameterizedType parameterized)) {
      Class<?> raw = type instanceof Class<?> clazz ? clazz : null;
      return raw == Provider.class
          || raw == Optional.class
          || raw == List.class
          || raw == Collection.class
          || raw == Set.class
          || raw == Map.class;
    }
    Class<?> raw = (Class<?>) parameterized.getRawType();
    return raw == Provider.class
        || raw == Optional.class
        || raw == List.class
        || raw == Collection.class
        || raw == Set.class
        || raw == Map.class;
  }

  private Throwable destroyCreated(Throwable primary) {
    Throwable failure = primary;
    List<BeanDefinition<?>> copy;
    synchronized (creationOrder) {
      copy = new ArrayList<>(creationOrder);
      creationOrder.clear();
    }
    for (int i = copy.size() - 1; i >= 0; i--) {
      BeanDefinition<?> definition = copy.get(i);
      Object instance = singletons.remove(definition.name());
      if (instance == null || definition.destroy() == null) {
        continue;
      }
      try {
        definition.destroy().accept(cast(instance, rawClass(definition.exposedType())));
      } catch (Throwable ex) {
        if (failure == null) {
          failure = ex;
        } else {
          failure.addSuppressed(ex);
        }
      }
    }
    return failure;
  }

  private void destroyCreatedQuietly(Throwable primary) {
    Throwable failure = destroyCreated(primary);
    if (primary != null && failure != primary && failure != null) {
      primary.addSuppressed(failure);
    }
  }

  @SuppressWarnings("unchecked")
  private static <T> T cast(Object value, Class<?> type) {
    return (T) value;
  }

  private static void requireTypeArgument(ParameterizedType type, int expected) {
    if (type.getActualTypeArguments().length != expected) {
      throw new LitheBeanException(
          LitheBeanException.Reason.INVALID_DEFINITION,
          "invalid generic injection type: " + type.getTypeName());
    }
  }

  private static Class<?> rawClass(Type type) {
    return TypeSupport.rawClass(type);
  }

  private static Class<?> boxed(Class<?> primitive) {
    if (primitive == int.class) {
      return Integer.class;
    }
    if (primitive == long.class) {
      return Long.class;
    }
    if (primitive == boolean.class) {
      return Boolean.class;
    }
    if (primitive == double.class) {
      return Double.class;
    }
    if (primitive == float.class) {
      return Float.class;
    }
    if (primitive == short.class) {
      return Short.class;
    }
    if (primitive == byte.class) {
      return Byte.class;
    }
    if (primitive == char.class) {
      return Character.class;
    }
    return primitive;
  }
}
