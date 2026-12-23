package io.lithe.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DefaultBeanFactoryTest {

  interface Greeter {
    String greet();
  }

  static class GreeterImpl implements Greeter {
    @Override
    public String greet() {
      return "hi";
    }
  }

  static class FastGreeter implements Greeter {
    @Override
    public String greet() {
      return "fast";
    }
  }

  static class Service {
    final Greeter greeter;

    Service(Greeter greeter) {
      this.greeter = greeter;
    }
  }

  static class QualifiedService {
    final Greeter greeter;

    QualifiedService(@Qualifier("fast") Greeter greeter) {
      this.greeter = greeter;
    }
  }

  interface Named {
    String name();
  }

  static class NamedImpl implements Named {
    final String value;

    NamedImpl(String value) {
      this.value = value;
    }

    @Override
    public String name() {
      return value;
    }
  }

  static class Ping {}

  static class MaybePing {
    final Optional<Ping> ping;

    MaybePing(Optional<Ping> ping) {
      this.ping = ping;
    }
  }

  static class CollectionHolder {
    final List<Named> list;
    final Map<String, Named> map;

    CollectionHolder(List<Named> list, Map<String, Named> map) {
      this.list = list;
      this.map = map;
    }
  }

  static class CycleA {
    final Provider<CycleB> b;

    CycleA(Provider<CycleB> b) {
      this.b = b;
    }
  }

  static class CycleB {
    final CycleA a;

    CycleB(CycleA a) {
      this.a = a;
    }
  }

  static class PlainA {
    final PlainB b;

    PlainA(PlainB b) {
      this.b = b;
    }
  }

  static class PlainB {
    final PlainA a;

    PlainB(PlainA a) {
      this.a = a;
    }
  }

  record User(long id) {}

  record Order(long id) {}

  interface Repo<T> {
    T item();
  }

  static class UserRepo implements Repo<User> {
    @Override
    public User item() {
      return new User(1);
    }
  }

  static class OrderRepo implements Repo<Order> {
    @Override
    public Order item() {
      return new Order(2);
    }
  }

  static class UserService {
    final Repo<User> repo;

    UserService(Repo<User> repo) {
      this.repo = repo;
    }
  }

  static class PrototypeBean {}

  static class LazyBean {}

  static class FailingInit {
    FailingInit() {
      throw new IllegalStateException("boom");
    }
  }

  static class GoodBean {}

  static class DependsSecond {
    final int marker;

    DependsSecond() {
      marker = 2;
    }
  }

  static class DependsFirst {
    final int marker;

    DependsFirst() {
      marker = 1;
    }
  }

  @Test
  void constructorInjectionSingletonLifecycleAndStateRules() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    List<String> events = new java.util.ArrayList<>();
    factory.register(
        BeanDefinition.builder(GreeterImpl.class)
            .name("greeter")
            .destroy(g -> events.add("destroy-greeter"))
            .build());
    factory.register(
        BeanDefinition.builder(Service.class)
            .name("service")
            .init(s -> events.add("init-service"))
            .destroy(s -> events.add("destroy-service"))
            .build());
    assertThrows(LitheBeanException.class, () -> factory.getBean(Service.class));
    factory.initialize();
    assertEquals(BeanFactoryState.READY, factory.state());
    Service service = factory.getBean(Service.class);
    assertSame(service, factory.getBean(Service.class));
    assertEquals("hi", service.greeter.greet());
    assertTrue(factory.containsBean(Service.class));
    assertTrue(factory.containsBean("service"));
    factory.close();
    assertEquals(BeanFactoryState.STOPPED, factory.state());
    assertEquals(List.of("init-service", "destroy-service", "destroy-greeter"), events);
    LitheBeanException stopped =
        assertThrows(LitheBeanException.class, () -> factory.getBean(Service.class));
    assertEquals(LitheBeanException.Reason.CONTAINER_STOPPED, stopped.reason());
    factory.close();
  }

  @Test
  void supportsQualifiersCollectionsMapOptionalAndOrdering() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    factory.register(BeanDefinition.builder(FastGreeter.class).qualifier("fast").build());
    factory.register(BeanDefinition.builder(GreeterImpl.class).qualifier("slow").build());
    factory.register(BeanDefinition.builder(QualifiedService.class).build());
    factory.register(BeanDefinition.builder(Ping.class).build());
    factory.register(BeanDefinition.builder(MaybePing.class).build());
    factory.register(
        BeanDefinition.builder(NamedImpl.class)
            .name("a")
            .order(2)
            .creator(bf -> new NamedImpl("a"))
            .build());
    factory.register(
        BeanDefinition.builder(NamedImpl.class)
            .name("b")
            .order(1)
            .creator(bf -> new NamedImpl("b"))
            .build());
    factory.register(
        BeanDefinition.builder(NamedImpl.class)
            .name("c")
            .order(0)
            .creator(bf -> new NamedImpl("c"))
            .build());
    factory.register(BeanDefinition.builder(CollectionHolder.class).build());
    factory.initialize();

    assertEquals("fast", factory.getBean(QualifiedService.class).greeter.greet());
    assertTrue(factory.getBean(MaybePing.class).ping.isPresent());
    CollectionHolder holder = factory.getBean(CollectionHolder.class);
    assertEquals(List.of("c", "b", "a"), holder.list.stream().map(Named::name).toList());
    assertEquals(List.of("c", "b", "a"), List.copyOf(holder.map.keySet()));
    assertEquals("b", factory.getBean(Named.class, "b").name());
    List<Named> named = factory.getBeans(Named.class);
    assertEquals(3, named.size());
    Map<String, Named> map = factory.getBeansMap(Named.class);
    assertEquals("c", map.get("c").name());
    assertEquals(
        Optional.of("fast"), factory.getBeanOptional(FastGreeter.class).map(FastGreeter::greet));

    DefaultBeanFactory noPing = new DefaultBeanFactory();
    noPing.register(BeanDefinition.builder(MaybePing.class).build());
    noPing.initialize();
    assertTrue(noPing.getBean(MaybePing.class).ping.isEmpty());
  }

  @Test
  void detectsMultipleCandidatesAndMissingBeans() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    factory.register(BeanDefinition.builder(GreeterImpl.class).name("one").build());
    factory.register(BeanDefinition.builder(FastGreeter.class).name("two").build());
    factory.initialize();
    LitheBeanException multiple =
        assertThrows(LitheBeanException.class, () -> factory.getBean(Greeter.class));
    assertEquals(LitheBeanException.Reason.MULTIPLE_CANDIDATES, multiple.reason());
    assertThrows(LitheBeanException.class, () -> factory.getBean(Ping.class));
    assertThrows(LitheBeanException.class, () -> factory.getBean("missing"));
  }

  @Test
  void providerBreaksCycleWhilePlainCycleFailsAtInitialization() {
    DefaultBeanFactory providerFactory = new DefaultBeanFactory();
    providerFactory.register(BeanDefinition.builder(CycleA.class).name("a").build());
    providerFactory.register(BeanDefinition.builder(CycleB.class).name("b").build());
    providerFactory.initialize();
    CycleA a = providerFactory.getBean(CycleA.class);
    CycleB b = a.b.get();
    assertSame(a, b.a);
    providerFactory.close();

    DefaultBeanFactory cycleFactory = new DefaultBeanFactory();
    cycleFactory.register(BeanDefinition.builder(PlainA.class).build());
    cycleFactory.register(BeanDefinition.builder(PlainB.class).build());
    LitheBeanException cycle = assertThrows(LitheBeanException.class, cycleFactory::initialize);
    assertEquals(LitheBeanException.Reason.CIRCULAR_DEPENDENCY, cycle.reason());
    assertEquals(BeanFactoryState.FAILED, cycleFactory.state());
    LitheBeanException failed =
        assertThrows(LitheBeanException.class, () -> cycleFactory.getBean(PlainA.class));
    assertEquals(LitheBeanException.Reason.CONTAINER_FAILED, failed.reason());
  }

  @Test
  void genericTypeMatchingDistinguishesParameterizedRepositories() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    factory.register(BeanDefinition.builder(UserRepo.class).build());
    factory.register(BeanDefinition.builder(OrderRepo.class).build());
    factory.register(BeanDefinition.builder(UserService.class).build());
    factory.initialize();
    Repo<User> users = factory.getBean(new TypeRef<Repo<User>>() {});
    Repo<Order> orders = factory.getBean(new TypeRef<Repo<Order>>() {});
    assertTrue(users instanceof UserRepo);
    assertTrue(orders instanceof OrderRepo);
    assertEquals(1L, users.item().id());
    assertEquals(2L, orders.item().id());
    assertTrue(factory.getBean(UserService.class).repo instanceof UserRepo);
    assertThrows(LitheBeanException.class, () -> factory.getBean(Repo.class));
  }

  @Test
  void prototypesLazyAndDependsOnOrderingWork() {
    AtomicInteger prototypeCount = new AtomicInteger();
    AtomicInteger lazyCount = new AtomicInteger();
    DefaultBeanFactory factory = new DefaultBeanFactory();
    factory.register(
        BeanDefinition.builder(PrototypeBean.class)
            .scope(Scope.PROTOTYPE)
            .creator(
                bf -> {
                  prototypeCount.incrementAndGet();
                  return new PrototypeBean();
                })
            .build());
    factory.register(
        BeanDefinition.builder(LazyBean.class)
            .lazy()
            .creator(
                bf -> {
                  lazyCount.incrementAndGet();
                  return new LazyBean();
                })
            .build());
    DefaultBeanFactory ordered = new DefaultBeanFactory();
    List<String> initOrder = new java.util.ArrayList<>();
    ordered.register(
        BeanDefinition.builder(DependsFirst.class)
            .name("first")
            .init(b -> initOrder.add("first"))
            .build());
    ordered.register(
        BeanDefinition.builder(DependsSecond.class)
            .name("second")
            .dependsOn("first")
            .init(b -> initOrder.add("second"))
            .build());
    ordered.initialize();
    assertEquals(List.of("first", "second"), initOrder);

    DefaultBeanFactory bad = new DefaultBeanFactory();
    bad.register(
        BeanDefinition.builder(DependsSecond.class).name("second2").dependsOn("missing").build());
    assertThrows(LitheBeanException.class, bad::initialize);
    factory.register(BeanDefinition.builder(DependsFirst.class).name("first").build());
    factory.initialize();
    assertEquals(0, prototypeCount.get());
    assertEquals(0, lazyCount.get());
    assertNotSame(factory.getBean(PrototypeBean.class), factory.getBean(PrototypeBean.class));
    assertEquals(2, prototypeCount.get());
    assertSame(factory.getBean(LazyBean.class), factory.getBean(LazyBean.class));
    assertEquals(1, lazyCount.get());
  }

  @Test
  void initializationFailureDestroysCreatedBeansAndPreservesCause() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    List<String> destroyed = new java.util.ArrayList<>();
    factory.register(
        BeanDefinition.builder(GoodBean.class).destroy(g -> destroyed.add("good")).build());
    factory.register(BeanDefinition.builder(FailingInit.class).build());
    LitheBeanException ex = assertThrows(LitheBeanException.class, factory::initialize);
    assertEquals(LitheBeanException.Reason.CREATION_FAILED, ex.reason());
    assertEquals("boom", ex.getCause().getMessage());
    assertEquals(List.of("good"), destroyed);
    assertEquals(BeanFactoryState.FAILED, factory.state());
    assertThrows(LitheBeanException.class, () -> factory.getBean(GoodBean.class));
  }

  @Test
  void validatesDuplicatesAndFrozenDefinitions() {
    DefaultBeanFactory factory = new DefaultBeanFactory();
    factory.register(BeanDefinition.builder(GoodBean.class).name("same").build());
    assertThrows(
        LitheBeanException.class,
        () -> factory.register(BeanDefinition.builder(GoodBean.class).name("same").build()));
    factory.initialize();
    assertThrows(
        IllegalStateException.class,
        () -> factory.register(BeanDefinition.builder(GoodBean.class).name("other").build()));
    assertFalse(factory.containsBean("missing"));
  }
}
