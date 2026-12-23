package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.PersistenceException;
import io.lithe.data.orm.annotation.Column;
import io.lithe.data.orm.annotation.Embeddable;
import io.lithe.data.orm.annotation.Embedded;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.JoinTable;
import io.lithe.data.orm.annotation.ManyToMany;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.OneToOne;
import io.lithe.data.orm.annotation.PostPersist;
import io.lithe.data.orm.annotation.Transient;
import io.lithe.data.orm.annotation.Version;
import io.lithe.data.orm.cache.SimpleSecondLevelCache;
import io.lithe.data.orm.metadata.EntityMetadata;
import io.lithe.data.orm.metadata.EntityMetadataBuilder;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OrmEdgeTest {

  static final class MutableClock extends Clock {
    Instant now = Instant.parse("2026-01-01T00:00:00Z");

    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    public Instant instant() {
      return now;
    }
  }

  @Embeddable
  public static class Address {
    String city;
    String zip;
    static String ignored = "x";
    @Transient String skipped;
  }

  @Entity
  public static class Sample {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Version Long version;
    String name;

    @Column(name = "nick_name")
    String nickname;

    @Transient String ignored;
    static String constant = "c";
    @Embedded Address address;

    @ManyToOne(fetch = FetchType.LAZY)
    Sample parent;

    @ManyToOne
    @JoinColumn(name = "owner_id")
    Sample owner;

    @OneToOne Sample twin;

    @OneToOne(mappedBy = "twin")
    Sample reverseTwin;

    @OneToMany(mappedBy = "parent")
    List<Sample> children = new ArrayList<>();

    @OneToMany(mappedBy = "parent")
    List rawChildren;

    @ManyToMany List<Sample> tags = new ArrayList<>();

    @ManyToMany
    @JoinTable(name = "jt", joinColumn = "a", inverseJoinColumn = "b")
    List<Sample> labels = new ArrayList<>();

    public String greet() {
      return "hi";
    }

    void persistCallback() {}
  }

  @Entity
  public static class MinimalId {
    @Id Long id;
  }

  @Entity
  public static class DefaultTableNameEntity {
    @Id Long myId;
  }

  @Entity
  public static class ThrowingCtor {
    @Id Long id;

    ThrowingCtor() {
      throw new IllegalStateException("boom");
    }
  }

  public abstract static class AbstractEntity {
    @Id Long id;
  }

  public static class NoCtor {
    Long id;
  }

  public static class BadCallback {
    @Id Long id;

    @PostPersist
    void bad(String x) {}
  }

  @Test
  void secondLevelCacheBranches() {
    assertThrows(
        IllegalArgumentException.class, () -> new SimpleSecondLevelCache(0, Duration.ofSeconds(1)));
    assertThrows(IllegalArgumentException.class, () -> new SimpleSecondLevelCache(1, null));
    assertThrows(
        IllegalArgumentException.class, () -> new SimpleSecondLevelCache(1, Duration.ZERO));
    assertThrows(
        IllegalArgumentException.class,
        () -> new SimpleSecondLevelCache(1, Duration.ofSeconds(-1)));
    assertThrows(
        NullPointerException.class,
        () -> new SimpleSecondLevelCache(1, Duration.ofSeconds(1), null));
    MutableClock clock = new MutableClock();
    SimpleSecondLevelCache cache = new SimpleSecondLevelCache(2, Duration.ofSeconds(10), clock);
    cache.put(String.class, 1L, "a");
    cache.put(String.class, 2L, "b");
    assertEquals(Optional.of("a"), cache.get(String.class, 1L));
    cache.put(String.class, 3L, "c");
    assertEquals(2, cache.size());
    cache.evict(String.class, 3L);
    assertEquals(1, cache.size());
    cache.clear();
    cache.put(Integer.class, 1L, 7);
    cache.evict(Integer.class);
    assertEquals(0, cache.size());
    cache.put(String.class, 1L, "x");
    clock.now = clock.now.plusSeconds(20);
    assertTrue(cache.get(String.class, 1L).isEmpty());
    cache.put(String.class, 1L, "x");
    cache.clear();
    assertEquals(0, cache.size());
  }

  @Test
  void metadataRegistryReflectiveAndGeneratedPaths() throws Exception {
    EntityMetadataRegistry registry = EntityMetadataRegistry.reflectOnly();
    assertNotNull(registry);
    assertThrows(NullPointerException.class, () -> registry.register(null));
    EntityMetadata metadata = registry.metadata(Sample.class);
    registry.register(metadata);
    assertTrue(registry.isEntity(Sample.class));
    assertTrue(registry.isEntity(null) == false);
    assertFalse(registry.isEntity(String.class));
    assertTrue(registry.find(Sample.class).isPresent());
    assertTrue(registry.find(String.class).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> registry.metadata(String.class));
    assertFalse(registry.allMetadata().isEmpty());

    assertEquals("sample", metadata.tableName());
    assertNotNull(metadata.version());
    assertEquals(
        "nick_name",
        metadata.columns().stream()
            .filter(c -> c.fieldName().equals("nickname"))
            .findFirst()
            .orElseThrow()
            .columnName());
    assertEquals(1, metadata.embeddeds().size());
    assertEquals("city", metadata.embeddeds().get(0).columns().get(0).columnName());
    assertNotNull(metadata.embeddedField("address"));
    assertThrows(IllegalArgumentException.class, () -> metadata.field("missing"));
    assertThrows(IllegalArgumentException.class, () -> metadata.embeddedField("missing"));
    assertNotNull(metadata.newInstance());
    assertEquals("hi", ((Sample) metadata.newInstance()).greet());
    assertNotNull(metadata.noArgConstructor());
    assertEquals(
        "default_table_name_entity", registry.metadata(DefaultTableNameEntity.class).tableName());
    // raw collection relation element type falls back to Object
    assertTrue(
        registry.metadata(Sample.class).relations().stream()
            .anyMatch(r -> r.fieldName().equals("rawChildren") && r.targetType() == Object.class));

    EntityMetadata throwing = registry.metadata(ThrowingCtor.class);
    assertThrows(IllegalStateException.class, throwing::newInstance);
    assertThrows(IllegalArgumentException.class, () -> registry.metadata(AbstractEntity.class));
    assertThrows(IllegalArgumentException.class, () -> registry.metadata(NoCtor.class));

    // corrupt generated index
    Path dir = Files.createTempDirectory("ormidx");
    Path index = dir.resolve("META-INF/lithe/data/entities.index");
    Files.createDirectories(index.getParent());
    Files.writeString(index, "com.example.Missing\n", StandardCharsets.UTF_8);
    try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
      assertThrows(
          IllegalStateException.class, () -> new EntityMetadataRegistry().loadGenerated(loader));
    }
  }

  @Test
  void metadataBuilderErrorsAndCallbackDiscovery() {
    assertThrows(NullPointerException.class, () -> EntityMetadataBuilder.builder(null));
    assertThrows(
        IllegalArgumentException.class,
        () -> EntityMetadataBuilder.builder(AbstractEntity.class).id("id", "id", null).build());
    assertThrows(
        IllegalArgumentException.class, () -> EntityMetadataBuilder.builder(NoCtor.class).build());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            EntityMetadataBuilder.builder(BadCallback.class)
                .id("id", "id", null)
                .column("id", "id", true, false)
                .build());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            EntityMetadataBuilder.builder(Sample.class).column("missing", "m", true, true).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> EntityMetadataBuilder.builder(MinimalId.class).build());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            EntityMetadataBuilder.builder(Sample.class)
                .relation(
                    EntityMetadata.RelationKind.MANY_TO_ONE,
                    "missing",
                    Sample.class,
                    FetchType.EAGER,
                    List.of(),
                    false,
                    true,
                    "",
                    "",
                    "",
                    "",
                    "")
                .build());

    EntityMetadata metadata =
        EntityMetadataBuilder.builder(Sample.class)
            .table("custom")
            .column("id", "id", true, false)
            .column("version", "version", true, false)
            .embedded("address")
            .id("id", "id", GenerationType.IDENTITY)
            .version("version", "version")
            .build();
    assertEquals("custom", metadata.tableName());
    assertNotNull(metadata.id());
    assertNotNull(metadata.version());
    assertNotNull(metadata.newInstance());
  }

  @Test
  void lazyProxyFactoryCreatesProxyAndRejectsFinalTypes() {
    Object proxy = LazyProxyFactory.create(Sample.class, null);
    assertTrue(proxy instanceof Sample);
    assertEquals("hi", ((Sample) proxy).greet());
    assertEquals(System.identityHashCode(proxy), proxy.hashCode());
    assertTrue(proxy.equals(proxy));
    assertFalse(proxy.equals(new Object()));
    try {
      var hash = Object.class.getMethod("hashCode");
      var equals = Object.class.getMethod("equals", Object.class);
      var toString = Object.class.getMethod("toString");
      var getClass = Object.class.getMethod("getClass");
      assertEquals(
          System.identityHashCode(proxy),
          LazyProxyInterceptor.intercept(() -> "super", hash, new Object[0], proxy, null));
      assertEquals(
          true,
          LazyProxyInterceptor.intercept(() -> false, equals, new Object[] {proxy}, proxy, null));
      assertEquals(
          "LazyProxy[?:?]",
          LazyProxyInterceptor.intercept(() -> "super", toString, new Object[0], proxy, null));
      assertEquals(
          "cls", LazyProxyInterceptor.intercept(() -> "cls", getClass, new Object[0], proxy, null));
      var greet = Sample.class.getMethod("greet");
      assertEquals(
          "hi", LazyProxyInterceptor.intercept(() -> "hi", greet, new Object[0], proxy, null));
    } catch (Exception ex) {
      fail(ex);
    }
    assertThrows(
        PersistenceException.class, () -> LazyProxyFactory.create(FinalEntity.class, null));
    assertThrows(NullPointerException.class, () -> LazyProxyFactory.create(null, null));
    assertThrows(NullPointerException.class, () -> LazyProxyFactory.attach(null, null));
  }

  public static final class FinalEntity {
    public FinalEntity() {}
  }
}
