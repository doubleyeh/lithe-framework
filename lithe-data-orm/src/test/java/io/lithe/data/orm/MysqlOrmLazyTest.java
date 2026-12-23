package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.LazyInitializationException;
import io.lithe.data.PersistenceException;
import io.lithe.data.SqlEvent;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToOne;
import io.lithe.data.orm.annotation.Table;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlOrmLazyTest {
  private static String url;
  private static String user;
  private static String password;

  @Entity
  @Table(name = "lazy_regions")
  public static class Region {
    @Id Long id;
    String name;

    public String getName() {
      return name;
    }
  }

  @Entity
  @Table(name = "lazy_customers")
  public static class Customer {
    @Id Long id;
    String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "region_id")
    Region region;

    public String getName() {
      return name;
    }

    public Region getRegion() {
      return region;
    }
  }

  @Entity
  @Table(name = "lazy_profiles")
  public static class Profile {
    @Id Long id;
    String bio;

    public String getBio() {
      return bio;
    }
  }

  @Entity
  @Table(name = "lazy_accounts")
  public static class Account {
    @Id Long id;
    String nick;

    @OneToOne(mappedBy = "account", fetch = FetchType.LAZY)
    Card card;

    public String getNick() {
      return nick;
    }

    public Card getCard() {
      return card;
    }
  }

  @Entity
  @Table(name = "lazy_cards")
  public static class Card {
    @Id Long id;
    String code;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    Account account;

    public String getCode() {
      return code;
    }

    public Account getAccount() {
      return account;
    }
  }

  @Entity
  @Table(name = "lazy_orders")
  public static class Order {
    @Id Long id;
    String code;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    Customer customer;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profile_id")
    Profile profile;

    public String getCode() {
      return code;
    }

    public Customer getCustomer() {
      return customer;
    }

    public Profile getProfile() {
      return profile;
    }
  }

  private DataAccess data;
  private EntityManagerFactory emf;
  private List<SqlEvent> events;
  private String suffix;

  @BeforeAll
  static void env() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null, "Set LITHE_TEST_MYSQL_* env");
    if (password == null) password = "";
  }

  @BeforeEach
  void setUp() {
    suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    events = new CopyOnWriteArrayList<>();
    data =
        JdbcDataAccess.builder(MySqlDataSources.create(url, user, password))
            .sqlListener(events::add)
            .build();
    data.sql().execute("DROP TABLE IF EXISTS lazy_orders");
    data.sql().execute("DROP TABLE IF EXISTS lazy_cards");
    data.sql().execute("DROP TABLE IF EXISTS lazy_accounts");
    data.sql().execute("DROP TABLE IF EXISTS lazy_profiles");
    data.sql().execute("DROP TABLE IF EXISTS lazy_customers");
    data.sql().execute("DROP TABLE IF EXISTS lazy_regions");
    data.sql().execute("CREATE TABLE lazy_regions (id BIGINT PRIMARY KEY, name VARCHAR(50))");
    data.sql()
        .execute(
            "CREATE TABLE lazy_customers (id BIGINT PRIMARY KEY, name VARCHAR(50), region_id BIGINT)");
    data.sql().execute("CREATE TABLE lazy_profiles (id BIGINT PRIMARY KEY, bio VARCHAR(50))");
    data.sql()
        .execute(
            "CREATE TABLE lazy_orders (id BIGINT PRIMARY KEY, code VARCHAR(50), customer_id BIGINT, profile_id BIGINT)");
    data.sql().execute("CREATE TABLE lazy_accounts (id BIGINT PRIMARY KEY, nick VARCHAR(50))");
    data.sql()
        .execute(
            "CREATE TABLE lazy_cards (id BIGINT PRIMARY KEY, code VARCHAR(50), account_id BIGINT)");
    emf = EntityManagerFactory.builder(data, MySqlDialect.INSTANCE).build();
    emf.inTransaction(
        em -> {
          Region region = new Region();
          region.id = 9L;
          region.name = "East";
          Customer customer = new Customer();
          customer.id = 1L;
          customer.name = "Alice";
          customer.region = region;
          Customer other = new Customer();
          other.id = 2L;
          other.name = "Bob";
          other.region = region;
          Profile profile = new Profile();
          profile.id = 5L;
          profile.bio = "bio-5";
          Order order = new Order();
          order.id = 10L;
          order.code = "O10";
          order.customer = customer;
          order.profile = profile;
          Order second = new Order();
          second.id = 11L;
          second.code = "O11";
          second.customer = customer;
          second.profile = profile;
          em.persist(region);
          em.persist(customer);
          em.persist(other);
          em.persist(profile);
          em.persist(order);
          em.persist(second);
          Account account = new Account();
          account.id = 20L;
          account.nick = "acct-20";
          Card card = new Card();
          card.id = 30L;
          card.code = "card-30";
          card.account = account;
          account.card = card;
          em.persist(account);
          em.persist(card);
          return null;
        });
    events.clear();
  }

  @AfterEach
  void tearDown() {
    data.close();
  }

  private long sqlCount(String fragment) {
    return events.stream().filter(e -> e.sql().toLowerCase().contains(fragment)).count();
  }

  @Test
  void lazyToOnesLoadOnDemandRespectIdentityMapAndNoDuplicateSql() {
    AtomicReference<Order> orderRef = new AtomicReference<>();
    AtomicReference<Customer> customerRef = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          Order order = em.find(Order.class, 10L);
          orderRef.set(order);
          assertTrue(sqlCount("lazy_orders") >= 1);
          assertEquals(0, sqlCount("lazy_customers"), "LAZY ManyToOne must not load eagerly");
          assertEquals(0, sqlCount("lazy_profiles"), "LAZY OneToOne must not load eagerly");

          Customer customer = order.getCustomer();
          customerRef.set(customer);
          assertEquals("Alice", customer.getName());
          int customerSql = (int) sqlCount("lazy_customers");
          assertEquals(1, customerSql);
          assertEquals("Alice", order.getCustomer().getName());
          assertEquals(
              customerSql, sqlCount("lazy_customers"), "repeated access must not repeat SQL");
          assertSame(customer, em.find(Customer.class, 1L), "must follow Identity Map");
          assertEquals(customerSql, sqlCount("lazy_customers"));

          Region region = customer.getRegion();
          assertEquals("East", region.getName());
          long regionSql = sqlCount("lazy_regions");
          assertEquals(1, regionSql);
          assertEquals("East", customer.getRegion().getName());
          assertEquals(
              regionSql, sqlCount("lazy_regions"), "nested LAZY relation must not duplicate SQL");

          Profile profile = order.getProfile();
          assertEquals("bio-5", profile.getBio());
          assertEquals(1, sqlCount("lazy_profiles"));
          assertEquals("bio-5", order.getProfile().getBio());
          assertEquals(1, sqlCount("lazy_profiles"));

          Order second = em.find(Order.class, 11L);
          assertSame(customer, second.getCustomer());
          assertEquals(1, sqlCount("lazy_customers"));
          assertEquals("O11", second.getCode());
          return null;
        });
    assertEquals(
        "Alice",
        customerRef.get().getName(),
        "loaded relation remains readable after context close");
    assertTrue(orderRef.get().getCustomer() == customerRef.get());
  }

  @Test
  void uninitializedLazyAccessAfterCommitAndContextCloseThrowsButInitializedRemainsReadable() {
    AtomicReference<Order> detached = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          Order order = em.find(Order.class, 10L);
          detached.set(order);
          assertEquals("Alice", order.getCustomer().getName());
          return null;
        });
    assertEquals("Alice", detached.get().getCustomer().getName());
    assertThrows(LazyInitializationException.class, () -> detached.get().getProfile().getBio());

    AtomicReference<Order> loadedProfile = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          Order order = em.find(Order.class, 10L);
          assertEquals("bio-5", order.getProfile().getBio());
          loadedProfile.set(order);
          return null;
        });
    assertEquals("bio-5", loadedProfile.get().getProfile().getBio());

    emf.inTransaction(
        em -> {
          Order order = em.find(Order.class, 10L);
          Customer existing = em.find(Customer.class, 1L);
          assertSame(existing, order.getCustomer(), "preloaded entity resolved from Identity Map");
          return null;
        });
  }

  @Test
  void inverseOneToOneLazyLoadsOnAccessAndSharesIdentityMap() {
    emf.inTransaction(
        em -> {
          Account account = em.find(Account.class, 20L);
          assertEquals("acct-20", account.getNick());
          assertEquals(0, sqlCount("lazy_cards"), "LAZY inverse OneToOne must not load eagerly");
          Card card = account.getCard();
          assertEquals("card-30", card.getCode());
          assertEquals(1, sqlCount("lazy_cards"));
          assertEquals("card-30", account.getCard().getCode());
          assertEquals(1, sqlCount("lazy_cards"), "repeat access must not repeat SQL");
          assertSame(card, em.find(Card.class, 30L), "inverse OneToOne must follow Identity Map");
          assertEquals(1, sqlCount("lazy_cards"));
          assertSame(account, card.getAccount());
          assertEquals(
              1, sqlCount("lazy_accounts"), "loaded owning side must reuse managed account");
          return null;
        });
  }

  @Test
  void preloadedInverseTargetIsReusedWithoutExtraSql() {
    emf.inTransaction(
        em -> {
          Card card = em.find(Card.class, 30L);
          assertEquals(1, sqlCount("lazy_cards"));
          assertEquals(0, sqlCount("lazy_accounts"), "LAZY owning account not loaded eagerly");
          Account account = em.find(Account.class, 20L);
          assertEquals("acct-20", account.getNick());
          assertEquals(1, sqlCount("lazy_accounts"));
          assertSame(card, account.getCard(), "preloaded target resolved from Identity Map");
          assertSame(account, card.getAccount());
          assertEquals(1, sqlCount("lazy_cards"), "no duplicate inverse load SQL");
          return null;
        });
  }

  @Test
  void getReferenceIsLazyAndInitializesOnFirstAccessOnly() {
    emf.inTransaction(
        em -> {
          Account reference = em.getReference(Account.class, 20L);
          assertEquals(0, sqlCount("lazy_accounts"), "getReference must not execute SQL");
          assertTrue(em.contains(reference));
          assertEquals("acct-20", reference.getNick());
          assertEquals(1, sqlCount("lazy_accounts"));
          assertSame(reference, em.find(Account.class, 20L));
          assertSame(reference, em.getReference(Account.class, 20L));
          assertEquals("acct-20", reference.getNick());
          assertEquals(1, sqlCount("lazy_accounts"), "repeat access must not repeat SQL");

          long beforeMissing = sqlCount("lazy_accounts");
          Account missing = em.getReference(Account.class, 999L);
          assertEquals(beforeMissing, sqlCount("lazy_accounts"));
          assertThrows(PersistenceException.class, missing::getNick);
          assertEquals(beforeMissing + 1, sqlCount("lazy_accounts"));
          return null;
        });
  }

  @Test
  void multipleLazyRelationsAreLoadedIndependentlyAndReuseProxiesAcrossRows() {
    emf.inTransaction(
        em -> {
          Order first = em.find(Order.class, 10L);
          Order second = em.find(Order.class, 11L);
          assertEquals(2, sqlCount("lazy_orders"));
          assertEquals(0, sqlCount("lazy_customers"));
          assertEquals(0, sqlCount("lazy_profiles"));
          assertSame(first.getCustomer(), second.getCustomer());
          assertSame(first.getProfile(), second.getProfile());
          assertEquals("Alice", first.getCustomer().getName());
          assertEquals(1, sqlCount("lazy_customers"));
          assertEquals("Alice", second.getCustomer().getName());
          assertEquals(1, sqlCount("lazy_customers"));
          assertEquals("bio-5", second.getProfile().getBio());
          assertEquals(1, sqlCount("lazy_profiles"));
          assertEquals("bio-5", first.getProfile().getBio());
          assertEquals(1, sqlCount("lazy_profiles"));
          assertEquals("East", first.getCustomer().getRegion().getName());
          assertEquals(1, sqlCount("lazy_regions"));
          return null;
        });
  }

  @Test
  void lazyReferenceLifecycleAcrossCommitBoundary() {
    AtomicReference<Account> uninitialized = new AtomicReference<>();
    AtomicReference<Account> initialized = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          uninitialized.set(em.getReference(Account.class, 20L));
          return null;
        });
    assertThrows(
        LazyInitializationException.class,
        () -> uninitialized.get().getNick(),
        "uninitialized getReference must fail after context close");
    emf.inTransaction(
        em -> {
          Account reference = em.getReference(Account.class, 20L);
          assertEquals("acct-20", reference.getNick());
          initialized.set(reference);
          return null;
        });
    assertEquals("acct-20", initialized.get().getNick());
  }
}
