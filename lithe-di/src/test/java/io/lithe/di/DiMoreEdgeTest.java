package io.lithe.di;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import org.junit.jupiter.api.Test;

class DiMoreEdgeTest {

  interface Repo<T> {}

  static class RawRepo implements Repo {}

  static class ImplRepo implements Repo<String> {}

  static class GenericRepo<T> implements Repo<T> {}

  static class SubGenericRepo<T> extends GenericRepo<T> {}

  static class FixedRepo implements Repo<String> {}

  static class Service {}

  static class MissingService {}

  @Test
  void typeSupportRemainingBranches() {
    BeanDefinition<ImplRepo> impl =
        BeanDefinition.builder(ImplRepo.class).creator(f -> new ImplRepo()).build();
    assertFalse(TypeSupport.matches(impl, new TypeRef<java.util.List<String>>() {}.type()));
    assertFalse(TypeSupport.matches(impl, new TypeRef<RawRepo>() {}.type()));
    assertFalse(TypeSupport.matches(impl, new Type() {}));

    BeanDefinition<RawRepo> raw =
        BeanDefinition.builder(RawRepo.class).creator(f -> new RawRepo()).build();
    assertFalse(TypeSupport.matches(raw, new TypeRef<Repo<String>>() {}.type()));

    BeanDefinition<SubGenericRepo> sub =
        BeanDefinition.builder(SubGenericRepo.class)
            .exposedType(new TypeRef<SubGenericRepo<Long>>() {}.type())
            .creator(f -> new SubGenericRepo())
            .build();
    assertTrue(TypeSupport.matches(sub, new TypeRef<Repo<Long>>() {}.type()));

    ParameterizedType wrongArity =
        new ParameterizedType() {
          public Type[] getActualTypeArguments() {
            return new Type[] {Long.class, String.class};
          }

          public Type getRawType() {
            return Repo.class;
          }

          public Type getOwnerType() {
            return null;
          }
        };
    assertFalse(TypeSupport.matches(sub, wrongArity));

    BeanDefinition<String> wild =
        BeanDefinition.builder(String.class)
            .exposedType(new TypeRef<java.util.List<? extends String>>() {}.type())
            .creator(f -> "x")
            .build();
    assertFalse(
        TypeSupport.matches(wild, new TypeRef<java.util.List<? extends Integer>>() {}.type()));
    assertNull(
        TypeSupport.findGenericSupertype(
            new TypeRef<java.util.List<String>>() {}.type(), Repo.class));
    assertNull(TypeSupport.findGenericSupertype(String.class, Repo.class));
    assertEquals(FixedRepo.class, TypeSupport.rawClass(FixedRepo.class));
  }

  @Test
  void beanFactoryCreatorErrorRawGenericAndVoidLookup() {
    DefaultBeanFactory errorFactory =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(Service.class)
                    .creator(
                        f -> {
                          throw new AssertionError("fatal");
                        })
                    .build());
    LitheBeanException errorEx = assertThrows(LitheBeanException.class, errorFactory::initialize);
    assertInstanceOf(AssertionError.class, errorEx.getCause());
    assertEquals(BeanFactoryState.FAILED, errorFactory.state());

    DefaultBeanFactory factory =
        new DefaultBeanFactory()
            .register(BeanDefinition.builder(Service.class).creator(f -> new Service()).build());
    factory.initialize();
    assertThrows(LitheBeanException.class, () -> factory.getBean((Type) java.util.List.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean((Type) java.util.Map.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean((Type) java.util.Optional.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean((Type) new Type() {}));
    assertThrows(LitheBeanException.class, () -> factory.getBean((Type) void.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean(MissingService.class));

    BeanDefinition<Service> unnamed =
        BeanDefinition.builder(Service.class).name("custom").creator(f -> new Service()).build();
    DefaultBeanFactory sorted =
        new DefaultBeanFactory()
            .register(
                BeanDefinition.builder(Service.class).order(2).creator(f -> new Service()).build())
            .register(unnamed);
    sorted.initialize();
    assertEquals(2, sorted.getBeans(Service.class).size());
  }
}
