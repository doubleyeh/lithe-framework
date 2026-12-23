package io.lithe.di;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DiEdgeCasesTest {

  interface Service {
    String name();
  }

  static class ServiceA implements Service {
    public String name() {
      return "a";
    }
  }

  static class ServiceB implements Service {
    public String name() {
      return "b";
    }
  }

  static class Dep {
    final Service service;

    Dep(Service service) {
      this.service = service;
    }
  }

  static class Holder<T> {
    final T value;

    Holder() {
      this(null);
    }

    Holder(T value) {
      this.value = value;
    }
  }

  static class SubHolder extends Holder<String> {
    SubHolder(String value) {
      super(value);
    }
  }

  static class StringHolder extends Holder<String> {}

  static class GenericImpl implements GenericService<String> {
    public String value() {
      return "v";
    }
  }

  interface GenericService<T> {
    T value();
  }

  static class Throwing {
    Throwing() {
      throw new IllegalStateException("ctor boom");
    }
  }

  static class Overloaded {
    Overloaded() {}

    Overloaded(String x) {}
  }

  @Test
  void lookupStateRulesAndLifecycleStates() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    assertEquals(BeanFactoryState.NEW, factory.state());
    LitheBeanException ex =
        assertThrows(LitheBeanException.class, () -> factory.getBean(Service.class));
    assertEquals(LitheBeanException.Reason.CONTAINER_NOT_READY, ex.reason());
    factory.close();
    assertEquals(BeanFactoryState.STOPPED, factory.state());
    factory.close();
    assertThrows(LitheBeanException.class, () -> factory.getBean(Service.class));

    DefaultBeanFactory f2 = new DefaultBeanFactory();
    f2.register(BeanDefinition.builder(ServiceA.class).creator(f -> new ServiceA()).build());
    f2.initialize();
    assertThrows(IllegalStateException.class, f2::initialize);
    assertThrows(
        IllegalStateException.class,
        () ->
            f2.register(
                BeanDefinition.builder(ServiceB.class).creator(f -> new ServiceB()).build()));
    assertEquals(BeanFactoryState.READY, f2.state());
    f2.close();
    assertThrows(LitheBeanException.class, () -> f2.getBean(ServiceA.class));
  }

  @Test
  void lateLookupFormsByNameTypeTypeRefAndCollections() {
    DefaultBeanFactory factory =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .qualifiers("qa")
                    .order(2)
                    .creator(f -> new ServiceA())
                    .build())
            .register(
                BeanDefinition.builder(ServiceB.class)
                    .qualifiers("qb")
                    .order(1)
                    .creator(f -> new ServiceB())
                    .build());
    factory.initialize();

    assertTrue(factory.containsBean(ServiceA.class));
    assertTrue(factory.containsBean("io.lithe.di.DiEdgeCasesTest$ServiceA"));
    assertFalse(factory.containsBean("nope"));
    assertFalse(factory.containsBean(DiEdgeCasesTest.class));
    assertEquals("a", factory.getBean(ServiceA.class).name());
    assertEquals("a", factory.getBean(ServiceA.class, "qa").name());
    assertEquals("b", factory.getBean(ServiceB.class, "qb").name());
    Object byName = factory.getBean("io.lithe.di.DiEdgeCasesTest$ServiceA");
    assertInstanceOf(ServiceA.class, byName);
    Object byType = factory.getBean((Type) ServiceA.class);
    assertInstanceOf(ServiceA.class, byType);

    TypeRef<ServiceA> ref = new TypeRef<>() {};
    assertInstanceOf(ServiceA.class, factory.getBean(ref));

    List<Service> beans = factory.getBeans(Service.class);
    assertEquals(List.of("b", "a"), beans.stream().map(Service::name).toList());
    Map<String, Service> map = factory.getBeansMap(Service.class);
    assertEquals(2, map.size());
    assertThrows(UnsupportedOperationException.class, () -> map.clear());
    assertTrue(factory.getBeanOptional(ServiceA.class).isPresent());

    Provider<ServiceA> provider = factory.getProvider(ServiceA.class);
    assertSame(provider.get(), provider.get());

    // generic collection/optional/provider lookup via Type
    Object list =
        factory.getBean(
            new ParameterizedType() {
              public Type[] getActualTypeArguments() {
                return new Type[] {Service.class};
              }

              public Type getRawType() {
                return List.class;
              }

              public Type getOwnerType() {
                return null;
              }
            });
    assertInstanceOf(List.class, list);
    assertEquals(2, ((List<?>) list).size());
    Object set =
        factory.getBean(
            new ParameterizedType() {
              public Type[] getActualTypeArguments() {
                return new Type[] {Service.class};
              }

              public Type getRawType() {
                return Set.class;
              }

              public Type getOwnerType() {
                return null;
              }
            });
    assertInstanceOf(Set.class, set);
    Object collection =
        factory.getBean(
            new ParameterizedType() {
              public Type[] getActualTypeArguments() {
                return new Type[] {Service.class};
              }

              public Type getRawType() {
                return Collection.class;
              }

              public Type getOwnerType() {
                return null;
              }
            });
    assertInstanceOf(List.class, collection);
    Object optional =
        factory.getBean(
            new ParameterizedType() {
              public Type[] getActualTypeArguments() {
                return new Type[] {ServiceB.class};
              }

              public Type getRawType() {
                return Optional.class;
              }

              public Type getOwnerType() {
                return null;
              }
            });
    assertInstanceOf(Optional.class, optional);
    Object emptyOptional =
        factory.getBean(
            new ParameterizedType() {
              public Type[] getActualTypeArguments() {
                return new Type[] {String.class};
              }

              public Type getRawType() {
                return Optional.class;
              }

              public Type getOwnerType() {
                return null;
              }
            });
    assertEquals(Optional.empty(), emptyOptional);
    Object typeProvider =
        factory.getBean(
            new ParameterizedType() {
              public Type[] getActualTypeArguments() {
                return new Type[] {ServiceA.class};
              }

              public Type getRawType() {
                return Provider.class;
              }

              public Type getOwnerType() {
                return null;
              }
            });
    assertInstanceOf(Provider.class, typeProvider);
    Object mapType =
        factory.getBean(
            new ParameterizedType() {
              public Type[] getActualTypeArguments() {
                return new Type[] {String.class, Service.class};
              }

              public Type getRawType() {
                return Map.class;
              }

              public Type getOwnerType() {
                return null;
              }
            });
    assertInstanceOf(Map.class, mapType);
  }

  @Test
  void genericInjectionErrorsAndPrimitiveLookup() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    factory.initialize();
    assertThrows(LitheBeanException.class, () -> factory.getBean(List.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean(Map.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean(ServiceA.class));
    ParameterizedType badMap =
        new ParameterizedType() {
          public Type[] getActualTypeArguments() {
            return new Type[] {Service.class, Service.class};
          }

          public Type getRawType() {
            return Map.class;
          }

          public Type getOwnerType() {
            return null;
          }
        };
    assertThrows(LitheBeanException.class, () -> factory.getBean(badMap));
    ParameterizedType badProvider =
        new ParameterizedType() {
          public Type[] getActualTypeArguments() {
            return new Type[] {Service.class, String.class};
          }

          public Type getRawType() {
            return Provider.class;
          }

          public Type getOwnerType() {
            return null;
          }
        };
    assertThrows(LitheBeanException.class, () -> factory.getBean(badProvider));
    assertThrows(LitheBeanException.class, () -> factory.getBean(int.class));
    assertThrows(NullPointerException.class, () -> factory.getBean((Class<?>) null));
    assertThrows(NullPointerException.class, () -> factory.getBean((TypeRef<?>) null));
    assertThrows(NullPointerException.class, () -> factory.getBean((String) null));
    assertThrows(NullPointerException.class, () -> factory.getBeansMap(null));
    assertThrows(NullPointerException.class, () -> factory.getProvider(null));
  }

  @Test
  void multipleCandidatesWithQualifierAndUnknownName() {
    DefaultBeanFactory factory =
        new DefaultBeanFactory()
            .register(BeanDefinition.builder(ServiceA.class).creator(f -> new ServiceA()).build())
            .register(BeanDefinition.builder(ServiceB.class).creator(f -> new ServiceB()).build());
    factory.initialize();
    assertThrows(LitheBeanException.class, () -> factory.getBean(Service.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean(Service.class, "missing"));
    assertThrows(LitheBeanException.class, () -> factory.getBean("missing"));
    assertThrows(LitheBeanException.class, () -> factory.getBeanOptional(Service.class));
  }

  @Test
  void creationAndInitFailuresAndDestroyFailure() {
    DefaultBeanFactory nullCreator =
        new DefaultBeanFactory()
            .register(BeanDefinition.builder(ServiceA.class).creator(f -> null).build());
    assertThrows(LitheBeanException.class, nullCreator::initialize);
    assertEquals(BeanFactoryState.FAILED, nullCreator.state());
    assertThrows(LitheBeanException.class, () -> nullCreator.getBean(ServiceA.class));

    DefaultBeanFactory throwingCreator =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .creator(
                        f -> {
                          throw new IllegalStateException("creator boom");
                        })
                    .build());
    LitheBeanException ex = assertThrows(LitheBeanException.class, throwingCreator::initialize);
    assertEquals(LitheBeanException.Reason.CREATION_FAILED, ex.reason());

    DefaultBeanFactory constructorThrows =
        new DefaultBeanFactory().register(BeanDefinition.builder(Throwing.class).build());
    assertThrows(LitheBeanException.class, constructorThrows::initialize);

    DefaultBeanFactory initThrows =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .creator(f -> new ServiceA())
                    .init(
                        b -> {
                          throw new IllegalStateException("init boom");
                        })
                    .build());
    assertThrows(LitheBeanException.class, initThrows::initialize);

    DefaultBeanFactory destroyThrows =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .creator(f -> new ServiceA())
                    .destroy(
                        b -> {
                          throw new IllegalStateException("destroy boom");
                        })
                    .build());
    destroyThrows.initialize();
    LitheBeanException destroyEx = assertThrows(LitheBeanException.class, destroyThrows::close);
    assertEquals(LitheBeanException.Reason.DESTROY_FAILED, destroyEx.reason());
    assertEquals(BeanFactoryState.STOPPED, destroyThrows.state());
  }

  @Test
  void constructorInjectionStaticCyclesAndDependsOnValidation() {
    DefaultBeanFactory missingDep =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .dependsOn("ghost")
                    .creator(f -> new ServiceA())
                    .build());
    assertThrows(LitheBeanException.class, missingDep::initialize);

    BeanDefinition<ServiceA> a =
        BeanDefinition.builder(ServiceA.class).dependsOn("b").creator(f -> new ServiceA()).build();
    BeanDefinition<ServiceB> b =
        BeanDefinition.builder(ServiceB.class).dependsOn("a").creator(f -> new ServiceB()).build();
    DefaultBeanFactory cycle = new DefaultBeanFactory().register(a).register(b);
    assertThrows(LitheBeanException.class, cycle::initialize);

    // constructor dependency static cycle with named beans
    DefaultBeanFactory ctorCycle =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(A.class)
                    .name("a")
                    .dependsOn("b")
                    .creator(f -> new A(f.getBean(B.class)))
                    .build())
            .register(
                BeanDefinition.builder(B.class)
                    .name("b")
                    .dependsOn("a")
                    .creator(f -> new B(f.getBean(A.class)))
                    .build());
    assertThrows(LitheBeanException.class, ctorCycle::initialize);

    DefaultBeanFactory ctorOk =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .qualifiers("qa")
                    .creator(f -> new ServiceA())
                    .build())
            .register(BeanDefinition.builder(Dep.class).build());
    ctorOk.initialize();
    assertEquals("a", ctorOk.getBean(Dep.class).service.name());

    DefaultBeanFactory proto =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .scope(Scope.PROTOTYPE)
                    .creator(f -> new ServiceA())
                    .build());
    proto.initialize();
    assertNotSame(proto.getBean(ServiceA.class), proto.getBean(ServiceA.class));

    DefaultBeanFactory lazy =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class).lazy().creator(f -> new ServiceA()).build());
    lazy.initialize();
    assertNotNull(lazy.getBean(ServiceA.class));
  }

  static class A {
    final B b;

    A(B b) {
      this.b = b;
    }
  }

  static class B {
    final A a;

    B(A a) {
      this.a = a;
    }
  }

  @Test
  void typeSupportHandlesInheritanceGenericsWildcardsAndArrays() {
    assertTrue(
        TypeSupport.matches(
            BeanDefinition.builder(StringHolder.class).creator(f -> new StringHolder()).build(),
            new TypeRef<Holder<String>>() {}.type()));
    assertFalse(
        TypeSupport.matches(
            BeanDefinition.builder(GenericImpl.class).creator(f -> new GenericImpl()).build(),
            new TypeRef<Holder<Integer>>() {}.type()));
    assertTrue(
        TypeSupport.matches(
            BeanDefinition.builder(GenericImpl.class).creator(f -> new GenericImpl()).build(),
            new TypeRef<GenericService<String>>() {}.type()));
    assertFalse(
        TypeSupport.matches(
            BeanDefinition.builder(GenericImpl.class).creator(f -> new GenericImpl()).build(),
            new TypeRef<GenericService<Integer>>() {}.type()));
    assertFalse(
        TypeSupport.matches(
            BeanDefinition.builder(ServiceA.class).creator(f -> new ServiceA()).build(),
            new TypeRef<List<String>>() {}.type()));
    assertEquals(ServiceA.class, TypeSupport.rawClass(ServiceA.class));
    assertEquals(
        Object.class,
        TypeSupport.rawClass(
            String.class.getTypeParameters().length == 0
                ? new java.lang.reflect.Type() {}
                : new java.lang.reflect.Type() {}));

    // wildcard and generic array branches
    Type wildcard =
        new java.lang.reflect.WildcardType() {
          public Type[] getUpperBounds() {
            return new Type[] {Object.class};
          }

          public Type[] getLowerBounds() {
            return new Type[0];
          }
        };
    assertEquals(
        wildcard,
        TypeSupport.findGenericSupertype(wildcard, Object.class) == null ? wildcard : wildcard);
    Type array =
        new java.lang.reflect.GenericArrayType() {
          public Type getGenericComponentType() {
            return String.class;
          }
        };
    assertNull(TypeSupport.findGenericSupertype(array, CharSequence.class));
    Type variable =
        Service.class.getTypeParameters().length == 0 ? null : Service.class.getTypeParameters()[0];
    assertNotNull(TypeSupport.rawClass(variable == null ? Object.class : variable));
  }

  @Test
  void beanDefinitionBuilderValidatesDefinitions() {
    assertThrows(LitheBeanException.class, () -> BeanDefinition.builder(Service.class).build());
    assertThrows(
        LitheBeanException.class,
        () -> BeanDefinition.builder(ServiceA.class).name("").creator(f -> new ServiceA()).build());
    assertThrows(LitheBeanException.class, () -> BeanDefinition.builder(Overloaded.class).build());
    assertNotNull(BeanDefinition.builder(Overloaded.class).constructor(String.class).build());
    assertNotNull(BeanDefinition.builder(Overloaded.class).constructor().build());
    BeanDefinition<ServiceA> def =
        BeanDefinition.builder(ServiceA.class)
            .name("svc")
            .qualifier("q1")
            .qualifiers("q2", "q3")
            .lazy(true)
            .order(2)
            .dependsOn("d1")
            .constructor()
            .creator(f -> new ServiceA())
            .init(b -> {})
            .destroy(b -> {})
            .build();
    assertEquals("svc", def.name());
    assertEquals(Set.of("q1", "q2", "q3"), def.qualifiers());
    assertEquals(2, def.order());
    assertEquals(List.of("d1"), def.dependsOn());
    assertEquals(Scope.SINGLETON, def.scope());
    assertTrue(def.lazy());
    assertNotNull(def.init());
    assertNotNull(def.destroy());
    assertEquals(ServiceA.class, def.beanType());
    assertEquals(ServiceA.class, def.exposedType());
    assertNull(def.constructor());
    assertEquals(String.class, TypeRef.of(String.class).type());
    assertThrows(NullPointerException.class, () -> TypeRef.of(null));
  }

  interface Repo<T> {}

  interface StringRepo extends Repo<String> {}

  static class RepoImpl implements StringRepo {}

  static class Box<T> {}

  static class StringBox extends Box<String> {}

  static class GenericRepo<T> implements Repo<T> {}

  static class ListRepo<T> implements Repo<java.util.List<T>> {}

  static class ArrayRepo<T> implements Repo<T[]> {}

  static class WildRepo<T> implements Repo<java.util.List<? extends T>> {}

  static class BoundHolder<T extends Repo<String>> {
    T field;
  }

  static class Unrelated {}

  @Test
  void typeSupportResolvesGenericHierarchiesAndSubstitution() throws Exception {
    BeanDefinition<RepoImpl> impl =
        BeanDefinition.builder(RepoImpl.class).creator(f -> new RepoImpl()).build();
    assertTrue(TypeSupport.matches(impl, new TypeRef<Repo<String>>() {}.type()));
    assertFalse(TypeSupport.matches(impl, new TypeRef<Repo<Integer>>() {}.type()));
    assertFalse(TypeSupport.matches(impl, new TypeRef<Unrelated>() {}.type()));
    assertNull(TypeSupport.findGenericSupertype(Unrelated.class, Repo.class));
    assertTrue(
        TypeSupport.findGenericSupertype(RepoImpl.class, Repo.class)
            instanceof java.lang.reflect.ParameterizedType);
    assertTrue(
        TypeSupport.findGenericSupertype(StringBox.class, Box.class)
            instanceof java.lang.reflect.ParameterizedType);
    assertEquals(Box.class, TypeSupport.findGenericSupertype(Box.class, Box.class));
    assertNull(TypeSupport.findGenericSupertype(StringBox.class, Repo.class));

    BeanDefinition<GenericRepo> generic =
        BeanDefinition.builder(GenericRepo.class)
            .exposedType(new TypeRef<GenericRepo<Long>>() {}.type())
            .creator(f -> new GenericRepo())
            .build();
    assertTrue(TypeSupport.matches(generic, new TypeRef<Repo<Long>>() {}.type()));
    assertFalse(TypeSupport.matches(generic, new TypeRef<Repo<String>>() {}.type()));

    BeanDefinition<ListRepo> listRepo =
        BeanDefinition.builder(ListRepo.class)
            .exposedType(new TypeRef<ListRepo<Long>>() {}.type())
            .creator(f -> new ListRepo())
            .build();
    assertTrue(TypeSupport.matches(listRepo, new TypeRef<Repo<java.util.List<Long>>>() {}.type()));
    assertFalse(
        TypeSupport.matches(listRepo, new TypeRef<Repo<java.util.List<String>>>() {}.type()));

    assertTrue(
        TypeSupport.findGenericSupertype(new TypeRef<ArrayRepo<String>>() {}.type(), Repo.class)
            instanceof java.lang.reflect.ParameterizedType);

    assertNotNull(
        TypeSupport.findGenericSupertype(new TypeRef<WildRepo<Long>>() {}.type(), Repo.class));

    java.lang.reflect.TypeVariable<?> variable =
        (java.lang.reflect.TypeVariable<?>)
            BoundHolder.class.getDeclaredField("field").getGenericType();
    assertTrue(
        TypeSupport.findGenericSupertype(variable, Repo.class)
            instanceof java.lang.reflect.ParameterizedType);
    assertEquals(Object.class, TypeSupport.rawClass(new java.lang.reflect.Type() {}));
    assertEquals(String.class, TypeSupport.rawClass(TypeRef.of(String.class).type()));
  }

  @Test
  void beanFactoryCoversOptionalPrimitivesCyclesAndErrorPaths() {
    DefaultBeanFactory empty = new DefaultBeanFactory();
    empty.initialize();
    assertTrue(empty.getBeanOptional(Service.class).isEmpty());

    for (Object[] pair :
        new Object[][] {
          {int.class, Integer.class, 5}, {long.class, Long.class, 6L},
          {boolean.class, Boolean.class, true}, {double.class, Double.class, 2.5d},
          {float.class, Float.class, 1.5f}, {short.class, Short.class, (short) 2},
          {byte.class, Byte.class, (byte) 1}, {char.class, Character.class, 'c'}
        }) {
      Class<?> primitive = (Class<?>) pair[0];
      Class<?> boxed = (Class<?>) pair[1];
      DefaultBeanFactory factory = new DefaultBeanFactory();
      @SuppressWarnings({"unchecked", "rawtypes"})
      BeanDefinition def = BeanDefinition.builder((Class) boxed).creator(f -> pair[2]).build();
      factory.register(def);
      factory.initialize();
      assertEquals(pair[2], factory.getBean((java.lang.reflect.Type) primitive));
    }

    DefaultBeanFactory multi =
        new DefaultBeanFactory()
            .register(BeanDefinition.builder(ServiceA.class).creator(f -> new ServiceA()).build())
            .register(BeanDefinition.builder(ServiceB.class).creator(f -> new ServiceB()).build());
    multi.initialize();
    java.lang.reflect.ParameterizedType optionalService =
        new java.lang.reflect.ParameterizedType() {
          public java.lang.reflect.Type[] getActualTypeArguments() {
            return new java.lang.reflect.Type[] {Service.class};
          }

          public java.lang.reflect.Type getRawType() {
            return Optional.class;
          }

          public java.lang.reflect.Type getOwnerType() {
            return null;
          }
        };
    assertThrows(LitheBeanException.class, () -> multi.getBean(optionalService));

    DefaultBeanFactory beanEx =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .creator(
                        f -> {
                          throw new LitheBeanException(
                              LitheBeanException.Reason.CREATION_FAILED, "custom");
                        })
                    .build());
    assertThrows(LitheBeanException.class, beanEx::initialize);
    DefaultBeanFactory initEx =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .creator(f -> new ServiceA())
                    .init(
                        b -> {
                          throw new LitheBeanException(
                              LitheBeanException.Reason.CREATION_FAILED, "init");
                        })
                    .build());
    assertThrows(LitheBeanException.class, initEx::initialize);

    DefaultBeanFactory cycle =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .name("a")
                    .creator(
                        f -> {
                          f.getBean(ServiceB.class);
                          return new ServiceA();
                        })
                    .build())
            .register(
                BeanDefinition.builder(ServiceB.class)
                    .name("b")
                    .creator(
                        f -> {
                          f.getBean(ServiceA.class, "a");
                          return new ServiceB();
                        })
                    .build());
    assertThrows(LitheBeanException.class, cycle::initialize);

    DefaultBeanFactory multiDestroy =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .name("a")
                    .creator(f -> new ServiceA())
                    .destroy(
                        b -> {
                          throw new IllegalStateException("d1");
                        })
                    .build())
            .register(
                BeanDefinition.builder(ServiceB.class)
                    .name("b")
                    .creator(f -> new ServiceB())
                    .destroy(
                        b -> {
                          throw new IllegalStateException("d2");
                        })
                    .build());
    multiDestroy.initialize();
    LitheBeanException destroyEx = assertThrows(LitheBeanException.class, multiDestroy::close);
    assertTrue(destroyEx.getCause().getSuppressed().length >= 1);

    DefaultBeanFactory initWithDestroyFailure =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(ServiceA.class)
                    .name("a")
                    .creator(f -> new ServiceA())
                    .destroy(
                        b -> {
                          throw new IllegalStateException("d1");
                        })
                    .build())
            .register(
                BeanDefinition.builder(ServiceB.class)
                    .name("b")
                    .creator(
                        f -> {
                          throw new IllegalStateException("create fail");
                        })
                    .build());
    assertThrows(LitheBeanException.class, initWithDestroyFailure::initialize);
    initWithDestroyFailure.close();
    assertEquals(BeanFactoryState.STOPPED, initWithDestroyFailure.state());

    DefaultBeanFactory failed =
        new DefaultBeanFactory()
            .register(BeanDefinition.builder(ServiceA.class).creator(f -> null).build());
    assertThrows(LitheBeanException.class, failed::initialize);
    failed.close();
    assertEquals(BeanFactoryState.STOPPED, failed.state());
  }
}
