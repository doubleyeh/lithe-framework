package io.lithe.di;

import java.lang.reflect.Constructor;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/** Immutable bean definition supporting constructor injection or explicit factory creation. */
public final class BeanDefinition<T> {

  private final Class<T> beanType;
  private final Type exposedType;
  private final String name;
  private final Set<String> qualifiers;
  private final Scope scope;
  private final boolean lazy;
  private final int order;
  private final List<String> dependsOn;
  private final Constructor<T> constructor;
  private final BeanCreator<T> creator;
  private final Consumer<T> init;
  private final Consumer<T> destroy;

  private BeanDefinition(Builder<T> builder, Constructor<T> constructor) {
    this.beanType = builder.beanType;
    this.exposedType = builder.exposedType == null ? builder.beanType : builder.exposedType;
    this.name = builder.name == null ? builder.beanType.getName() : builder.name;
    this.qualifiers = Set.copyOf(builder.qualifiers);
    this.scope = builder.scope;
    this.lazy = builder.lazy;
    this.order = builder.order;
    this.dependsOn = List.copyOf(builder.dependsOn);
    this.constructor = constructor;
    this.creator = builder.creator;
    this.init = builder.init;
    this.destroy = builder.destroy;
  }

  public static <T> Builder<T> builder(Class<T> beanType) {
    return new Builder<>(beanType);
  }

  public Class<T> beanType() {
    return beanType;
  }

  /** Exposed type used for matching; defaults to the bean class, may be a parameterized type. */
  public Type exposedType() {
    return exposedType;
  }

  public String name() {
    return name;
  }

  public Set<String> qualifiers() {
    return qualifiers;
  }

  public Scope scope() {
    return scope;
  }

  public boolean lazy() {
    return lazy;
  }

  public int order() {
    return order;
  }

  public List<String> dependsOn() {
    return dependsOn;
  }

  public Constructor<T> constructor() {
    return constructor;
  }

  public BeanCreator<T> creator() {
    return creator;
  }

  public Consumer<T> init() {
    return init;
  }

  public Consumer<T> destroy() {
    return destroy;
  }

  /** Builder for {@link BeanDefinition}. */
  public static final class Builder<T> {
    private final Class<T> beanType;
    private Type exposedType;
    private String name;
    private final Set<String> qualifiers = new LinkedHashSet<>();
    private Scope scope = Scope.SINGLETON;
    private boolean lazy;
    private int order;
    private final List<String> dependsOn = new ArrayList<>();
    private Class<?>[] constructorParameterTypes;
    private BeanCreator<T> creator;
    private Consumer<T> init;
    private Consumer<T> destroy;

    private Builder(Class<T> beanType) {
      this.beanType = Objects.requireNonNull(beanType, "beanType");
    }

    public Builder<T> name(String name) {
      this.name = Objects.requireNonNull(name, "name");
      return this;
    }

    public Builder<T> qualifiers(String... qualifiers) {
      Objects.requireNonNull(qualifiers, "qualifiers");
      for (String qualifier : qualifiers) {
        Objects.requireNonNull(qualifier, "qualifier");
        this.qualifiers.add(qualifier);
      }
      return this;
    }

    public Builder<T> qualifier(String qualifier) {
      qualifiers.add(Objects.requireNonNull(qualifier, "qualifier"));
      return this;
    }

    public Builder<T> exposedType(Type exposedType) {
      this.exposedType = Objects.requireNonNull(exposedType, "exposedType");
      return this;
    }

    public Builder<T> scope(Scope scope) {
      this.scope = Objects.requireNonNull(scope, "scope");
      return this;
    }

    public Builder<T> lazy() {
      this.lazy = true;
      return this;
    }

    public Builder<T> lazy(boolean lazy) {
      this.lazy = lazy;
      return this;
    }

    public Builder<T> order(int order) {
      this.order = order;
      return this;
    }

    public Builder<T> dependsOn(String... names) {
      Objects.requireNonNull(names, "names");
      for (String dep : names) {
        dependsOn.add(Objects.requireNonNull(dep, "dependency name"));
      }
      return this;
    }

    public Builder<T> constructor(Class<?>... parameterTypes) {
      this.constructorParameterTypes = Objects.requireNonNull(parameterTypes, "parameterTypes");
      return this;
    }

    public Builder<T> creator(BeanCreator<T> creator) {
      this.creator = Objects.requireNonNull(creator, "creator");
      return this;
    }

    public Builder<T> init(Consumer<T> init) {
      this.init = Objects.requireNonNull(init, "init");
      return this;
    }

    public Builder<T> destroy(Consumer<T> destroy) {
      this.destroy = Objects.requireNonNull(destroy, "destroy");
      return this;
    }

    @SuppressWarnings("unchecked")
    public BeanDefinition<T> build() {
      if (name != null && name.isEmpty()) {
        throw new LitheBeanException(
            LitheBeanException.Reason.INVALID_DEFINITION, "bean name must not be empty");
      }
      if (creator == null && beanType.isInterface()) {
        throw new LitheBeanException(
            LitheBeanException.Reason.INVALID_DEFINITION,
            "interface bean " + beanType.getName() + " requires an explicit creator");
      }
      Constructor<T> constructor = null;
      if (creator == null) {
        try {
          if (constructorParameterTypes != null) {
            constructor =
                (Constructor<T>) beanType.getDeclaredConstructor(constructorParameterTypes);
          } else {
            Constructor<?>[] constructors = beanType.getDeclaredConstructors();
            if (constructors.length == 1) {
              constructor = (Constructor<T>) constructors[0];
            } else {
              throw new LitheBeanException(
                  LitheBeanException.Reason.INVALID_DEFINITION,
                  "bean "
                      + beanType.getName()
                      + " has multiple constructors; select one explicitly");
            }
          }
          constructor.setAccessible(true);
        } catch (NoSuchMethodException | SecurityException ex) {
          throw new LitheBeanException(
              LitheBeanException.Reason.INVALID_DEFINITION,
              "cannot resolve constructor for bean " + beanType.getName(),
              ex);
        }
      }
      return new BeanDefinition<>(this, constructor);
    }
  }
}
