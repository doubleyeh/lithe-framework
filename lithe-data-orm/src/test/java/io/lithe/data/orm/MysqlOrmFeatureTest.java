package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import io.lithe.data.orm.annotation.Column;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.OneToOne;
import io.lithe.data.orm.annotation.PostLoad;
import io.lithe.data.orm.annotation.PostPersist;
import io.lithe.data.orm.annotation.PostRemove;
import io.lithe.data.orm.annotation.PostUpdate;
import io.lithe.data.orm.annotation.PrePersist;
import io.lithe.data.orm.annotation.PreRemove;
import io.lithe.data.orm.annotation.PreUpdate;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.orm.annotation.Version;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlOrmFeatureTest {

  private static final String URL = System.getenv("LITHE_TEST_MYSQL_URL");
  private static final String USER = System.getenv("LITHE_TEST_MYSQL_USER");
  private static final String PASSWORD = System.getenv("LITHE_TEST_MYSQL_PASSWORD");

  private DataAccess data;
  private final List<SqlEvent> events = new ArrayList<>();
  private EntityManagerFactory emf;

  @BeforeEach
  void setUp() {
    Assumptions.assumeTrue(
        URL != null && !URL.isBlank() && USER != null && !USER.isBlank(),
        "MySQL test environment is not configured");
    data =
        JdbcDataAccess.builder(MySqlDataSources.create(URL, USER, PASSWORD == null ? "" : PASSWORD))
            .sqlListener(events::add)
            .build();
    recreateSchema();
    emf = EntityManagerFactory.builder(data, new MySqlDialect()).batchSize(10).build();
  }

  @AfterEach
  void tearDown() {
    if (data != null) data.close();
  }

  private void recreateSchema() {
    for (String table :
        List.of(
            "feat_exploding",
            "feat_items",
            "feat_assigned",
            "feat_chunk_child",
            "feat_chunk_owner",
            "feat_inv_child",
            "feat_inv_parent",
            "feat_graph_task",
            "feat_graph_owner",
            "feat_graph_dept",
            "feat_graph_team",
            "feat_coll_child",
            "feat_coll_owner")) {
      data.sql().execute("DROP TABLE IF EXISTS " + table);
    }
    data.sql()
        .execute(
            "CREATE TABLE feat_items (id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(64), version BIGINT)");
    data.sql()
        .execute(
            "CREATE TABLE feat_exploding (id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(64))");
    data.sql()
        .execute(
            "CREATE TABLE feat_assigned (id BIGINT PRIMARY KEY, name VARCHAR(64), version BIGINT)");
    data.sql().execute("CREATE TABLE feat_chunk_owner (id BIGINT PRIMARY KEY, name VARCHAR(64))");
    data.sql()
        .execute(
            "CREATE TABLE feat_chunk_child (id BIGINT PRIMARY KEY, name VARCHAR(64), owner_id BIGINT, CONSTRAINT fk_chunk_owner FOREIGN KEY (owner_id) REFERENCES feat_chunk_owner(id))");
    data.sql().execute("CREATE TABLE feat_inv_parent (id BIGINT PRIMARY KEY, name VARCHAR(64))");
    data.sql()
        .execute(
            "CREATE TABLE feat_inv_child (id BIGINT PRIMARY KEY, name VARCHAR(64), parent_id BIGINT, CONSTRAINT fk_inv_parent FOREIGN KEY (parent_id) REFERENCES feat_inv_parent(id))");
    data.sql()
        .execute("CREATE TABLE feat_graph_dept (id BIGINT PRIMARY KEY, dept_name VARCHAR(64))");
    data.sql()
        .execute("CREATE TABLE feat_graph_team (id BIGINT PRIMARY KEY, team_name VARCHAR(64))");
    data.sql()
        .execute(
            "CREATE TABLE feat_graph_owner (id BIGINT PRIMARY KEY, name VARCHAR(64), dept_id BIGINT, team_id BIGINT, CONSTRAINT fk_graph_dept FOREIGN KEY (dept_id) REFERENCES feat_graph_dept(id), CONSTRAINT fk_graph_team FOREIGN KEY (team_id) REFERENCES feat_graph_team(id))");
    data.sql()
        .execute(
            "CREATE TABLE feat_graph_task (id BIGINT PRIMARY KEY, name VARCHAR(64), owner_id BIGINT, CONSTRAINT fk_graph_owner FOREIGN KEY (owner_id) REFERENCES feat_graph_owner(id))");
    data.sql().execute("CREATE TABLE feat_coll_owner (id BIGINT PRIMARY KEY, name VARCHAR(64))");
    data.sql()
        .execute(
            "CREATE TABLE feat_coll_child (id BIGINT PRIMARY KEY, name VARCHAR(64), owner_id BIGINT, CONSTRAINT fk_coll_owner FOREIGN KEY (owner_id) REFERENCES feat_coll_owner(id))");
  }

  @Test
  void batchInsertsUpdatesAndChunkedRelationLoadsAreBatched() {
    emf.inTransaction(
        em -> {
          for (int i = 0; i < 25; i++) {
            FeatureItem item = new FeatureItem();
            item.setName("item-" + i);
            em.persist(item);
          }
          em.flush();
          OrmStatistics stats = em.statistics();
          assertEquals(25, stats.inserts());
          assertTrue(stats.batchStatements() >= 1, "expected batched insert statement");
          List<FeatureItem> rows =
              em.createQuery(FeatureItem.class).orderBy("id", true).getResultList();
          assertEquals(25, rows.size());
          long previousId = 0;
          for (FeatureItem row : rows) {
            assertNotNull(row.getId());
            assertTrue(row.getId() > previousId);
            previousId = row.getId();
          }
          return null;
        });
    assertEquals(25L, data.sql().queryForLong("SELECT COUNT(*) FROM feat_items"));

    emf.inTransaction(
        em -> {
          List<FeatureItem> rows =
              em.createQuery(FeatureItem.class).orderBy("id", true).getResultList();
          for (FeatureItem row : rows) row.setName(row.getName() + "-changed");
          em.flush();
          OrmStatistics stats = em.statistics();
          assertEquals(25, stats.updates());
          assertTrue(stats.batchStatements() >= 1, "expected batched update statement");
          return null;
        });
    assertEquals(
        25L,
        data.sql().queryForLong("SELECT COUNT(*) FROM feat_items WHERE name LIKE '%-changed'"));
    emf.inTransaction(
        em -> {
          List<FeatureItem> rows =
              em.createQuery(FeatureItem.class).orderBy("id", true).getResultList();
          for (FeatureItem row : rows) assertEquals(1L, row.getVersion());
          return null;
        });

    emf.inTransaction(
        em -> {
          for (long id = 1; id <= 5; id++) {
            ChunkOwner owner = new ChunkOwner();
            owner.setId(id);
            owner.setName("owner-" + id);
            em.persist(owner);
            ChunkChild child = new ChunkChild();
            child.setId(id);
            child.setName("child-" + id);
            child.setOwner(owner);
            em.persist(child);
          }
          return null;
        });
    events.clear();
    EntityManagerFactory chunkEmf =
        EntityManagerFactory.builder(data, new MySqlDialect()).batchSize(2).build();
    chunkEmf.inTransaction(
        em -> {
          List<ChunkOwner> owners =
              em.createQuery(ChunkOwner.class).orderBy("id", true).getResultList();
          assertEquals(5, owners.size());
          assertEquals(1, owners.get(0).getChildren().size());
          assertEquals("child-1", owners.get(0).getChildren().get(0).getName());
          assertEquals(1, owners.get(4).getChildren().size());
          long batchSelects =
              events.stream()
                  .filter(e -> e.sql().contains("FROM") && e.sql().contains("feat_chunk_child"))
                  .count();
          assertEquals(3, batchSelects, "batchSize=2 should split 5 owners into 3 chunks");
          assertTrue(em.statistics().relationBatchLoads() >= 1);
          return null;
        });
  }

  @Test
  void assignedIdBatchInsertAndUpdateCoverVersionColumns() {
    emf.inTransaction(
        em -> {
          for (long i = 1; i <= 15; i++) {
            AssignedRow row = new AssignedRow();
            row.setId(i);
            row.setName("assigned-" + i);
            em.persist(row);
          }
          em.flush();
          OrmStatistics stats = em.statistics();
          assertEquals(15, stats.inserts());
          assertTrue(stats.batchStatements() >= 1);
          return null;
        });
    emf.inTransaction(
        em -> {
          List<AssignedRow> rows =
              em.createQuery(AssignedRow.class).orderBy("id", true).getResultList();
          for (AssignedRow row : rows) row.setName(row.getName() + "-v2");
          em.flush();
          assertEquals(15, em.statistics().updates());
          assertTrue(em.statistics().batchStatements() >= 1);
          return null;
        });
    assertEquals(
        15L, data.sql().queryForLong("SELECT COUNT(*) FROM feat_assigned WHERE version = 1"));
  }

  @Test
  void inverseOneToOneOrphanRemovalDeletesOrphanedTarget() {
    emf.inTransaction(
        em -> {
          InvParent parent = new InvParent();
          parent.setId(1L);
          parent.setName("parent");
          InvChild child = new InvChild();
          child.setId(10L);
          child.setName("child");
          child.setParent(parent);
          parent.setChild(child);
          em.persist(parent);
          em.persist(child);
          return null;
        });
    assertEquals(1L, data.sql().queryForLong("SELECT COUNT(*) FROM feat_inv_child"));

    emf.inTransaction(
        em -> {
          InvParent parent = em.find(InvParent.class, 1L);
          parent.setChild(null);
          em.flush();
          return null;
        });
    assertEquals(0L, data.sql().queryForLong("SELECT COUNT(*) FROM feat_inv_child"));
    assertEquals(1L, data.sql().queryForLong("SELECT COUNT(*) FROM feat_inv_parent"));
  }

  @Test
  void lifecycleCallbacksRunInOrderAndRollBackWhenCallbackFails() {
    FeatureItem.EVENTS.clear();
    emf.inTransaction(
        em -> {
          FeatureItem item = new FeatureItem();
          item.setName("life");
          em.persist(item);
          em.flush();
          return null;
        });
    assertEquals(List.of("prePersist:life", "postPersist:life"), FeatureItem.EVENTS.subList(0, 2));

    FeatureItem.EVENTS.clear();
    emf.inTransaction(
        em -> {
          FeatureItem item = em.find(FeatureItem.class, 1L);
          assertEquals(List.of("postLoad:life"), FeatureItem.EVENTS);
          item.setName("life2");
          em.flush();
          assertEquals(
              List.of("postLoad:life", "preUpdate:life2", "postUpdate:life2"), FeatureItem.EVENTS);
          em.remove(item);
          em.flush();
          assertEquals(
              List.of(
                  "postLoad:life",
                  "preUpdate:life2",
                  "postUpdate:life2",
                  "preRemove:life2",
                  "postRemove:life2"),
              FeatureItem.EVENTS);
          return null;
        });

    emf.inTransaction(
        em -> {
          ExplodingEntity entity = new ExplodingEntity();
          entity.setName("bad");
          assertThrows(IllegalStateException.class, () -> em.persist(entity));
          return null;
        });
    assertEquals(0L, data.sql().queryForLong("SELECT COUNT(*) FROM feat_exploding"));
  }

  @Test
  void joinFetchLoadsToOneAssociationsInSingleQueryAndFetchGraphBatchesCollections() {
    seedGraph();
    events.clear();
    emf.inTransaction(
        em -> {
          List<GraphOwner> owners =
              em.createQuery(GraphOwner.class)
                  .joinFetch("dept")
                  .joinFetch("team")
                  .where("id", 1L)
                  .getResultList();
          assertEquals(1, owners.size());
          GraphOwner owner = owners.get(0);
          assertEquals("dept-1", owner.getDept().getDeptName());
          assertEquals("team-1", owner.getTeam().getTeamName());
          assertEquals(1, events.size(), "join fetch should issue one SQL query");
          OrmStatistics stats = em.statistics();
          assertEquals(2, stats.joinFetches());
          assertTrue(stats.queries() >= 1);
          GraphDepartment dept = em.find(GraphDepartment.class, owner.getDept().getId());
          assertSame(owner.getDept(), dept);
          assertEquals(1, events.size(), "joined target must be registered in identity map");
          assertThrows(
              PersistenceException.class,
              () -> em.createQuery(GraphOwner.class).joinFetch("tasks").getResultList());
          return null;
        });

    events.clear();
    emf.inTransaction(
        em -> {
          List<GraphOwner> owners =
              em.createQuery(GraphOwner.class)
                  .orderBy("id", true)
                  .fetch("tasks")
                  .fetch("dept")
                  .getResultList();
          assertEquals(2, owners.size());
          assertEquals(
              3, events.size(), "owners query + one batched tasks query + one batched dept query");
          assertTrue(owners.stream().allMatch(o -> o.getTasks().size() == 2));
          assertNotNull(owners.get(0).getDept());
          assertNotNull(owners.get(1).getDept());
          return null;
        });
  }

  @Test
  void collectionProxySupportsRichOperationsAndContextLifecycle() {
    seedColl();
    EntityManager em = emf.createEntityManager(data.sql());
    CollOwner owner = em.find(CollOwner.class, 1L);
    Set<CollChild> children = owner.getChildren();
    assertEquals(2, children.size());
    assertTrue(children.containsAll(owner.getChildren()));
    Iterator<CollChild> iterator = children.iterator();
    assertTrue(iterator.hasNext());
    iterator.next();
    Object[] array = children.toArray();
    assertEquals(2, array.length);
    assertTrue(children.removeIf(c -> c.getName().equals("child-2")));
    assertEquals(1, children.size());
    em.close();

    EntityManager closedEm = emf.createEntityManager(data.sql());
    CollOwner unloaded = closedEm.find(CollOwner.class, 1L);
    closedEm.close();
    assertThrows(LazyInitializationException.class, () -> unloaded.getChildren().size());

    EntityManager initializedEm = emf.createEntityManager(data.sql());
    CollOwner loaded = initializedEm.find(CollOwner.class, 1L);
    Set<CollChild> initialized = loaded.getChildren();
    assertEquals(2, initialized.size());
    initializedEm.close();
    assertEquals(2, loaded.getChildren().size());
    assertTrue(loaded.getChildren().stream().anyMatch(c -> c.getId() == 1L));
  }

  private void seedGraph() {
    emf.inTransaction(
        em -> {
          for (long i = 1; i <= 2; i++) {
            GraphDepartment dept = new GraphDepartment();
            dept.setId(i);
            dept.setDeptName("dept-" + i);
            em.persist(dept);
            GraphTeam team = new GraphTeam();
            team.setId(i);
            team.setTeamName("team-" + i);
            em.persist(team);
            GraphOwner owner = new GraphOwner();
            owner.setId(i);
            owner.setName("owner-" + i);
            owner.setDept(dept);
            owner.setTeam(team);
            em.persist(owner);
            for (long j = 1; j <= 2; j++) {
              GraphTask task = new GraphTask();
              task.setId(i * 10 + j);
              task.setName("task-" + i + "-" + j);
              task.setOwner(owner);
              em.persist(task);
            }
          }
          return null;
        });
  }

  private void seedColl() {
    emf.inTransaction(
        em -> {
          CollOwner owner = new CollOwner();
          owner.setId(1L);
          owner.setName("coll");
          em.persist(owner);
          for (long i = 1; i <= 2; i++) {
            CollChild child = new CollChild();
            child.setId(i);
            child.setName("child-" + i);
            child.setOwner(owner);
            em.persist(child);
          }
          return null;
        });
  }

  @Entity
  @Table(name = "feat_items")
  public static class FeatureItem {
    static final List<String> EVENTS = new ArrayList<>();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    @Version private Long version;

    public Long getId() {
      return id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getName() {
      return name;
    }

    public Long getVersion() {
      return version;
    }

    @PrePersist
    void prePersist() {
      EVENTS.add("prePersist:" + name);
    }

    @PostPersist
    void postPersist() {
      EVENTS.add("postPersist:" + name);
    }

    @PostLoad
    void postLoad() {
      EVENTS.add("postLoad:" + name);
    }

    @PreUpdate
    void preUpdate() {
      EVENTS.add("preUpdate:" + name);
    }

    @PostUpdate
    void postUpdate() {
      EVENTS.add("postUpdate:" + name);
    }

    @PreRemove
    void preRemove() {
      EVENTS.add("preRemove:" + name);
    }

    @PostRemove
    void postRemove() {
      EVENTS.add("postRemove:" + name);
    }
  }

  @Entity
  @Table(name = "feat_exploding")
  public static class ExplodingEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    public void setName(String name) {
      this.name = name;
    }

    @PrePersist
    void fail() {
      throw new IllegalStateException("pre-persist failure");
    }
  }

  @Entity
  @Table(name = "feat_assigned")
  public static class AssignedRow {
    @Id private Long id;
    private String name;
    @Version private Long version;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }
  }

  @Entity
  @Table(name = "feat_chunk_owner")
  public static class ChunkOwner {
    @Id private Long id;
    private String name;

    @OneToMany(mappedBy = "owner", fetch = FetchType.LAZY)
    private List<ChunkChild> children;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public List<ChunkChild> getChildren() {
      return children;
    }
  }

  @Entity
  @Table(name = "feat_chunk_child")
  public static class ChunkChild {
    @Id private Long id;
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private ChunkOwner owner;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getName() {
      return name;
    }

    public void setOwner(ChunkOwner owner) {
      this.owner = owner;
    }
  }

  @Entity
  @Table(name = "feat_inv_parent")
  public static class InvParent {
    @Id private Long id;
    private String name;

    @OneToOne(mappedBy = "parent", fetch = FetchType.LAZY, orphanRemoval = true)
    private InvChild child;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public InvChild getChild() {
      return child;
    }

    public void setChild(InvChild child) {
      this.child = child;
    }
  }

  @Entity
  @Table(name = "feat_inv_child")
  public static class InvChild {
    @Id private Long id;
    private String name;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private InvParent parent;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public void setParent(InvParent parent) {
      this.parent = parent;
    }
  }

  @Entity
  @Table(name = "feat_graph_dept")
  public static class GraphDepartment {
    @Id private Long id;

    @Column(name = "dept_name")
    private String deptName;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public String getDeptName() {
      return deptName;
    }

    public void setDeptName(String deptName) {
      this.deptName = deptName;
    }
  }

  @Entity
  @Table(name = "feat_graph_team")
  public static class GraphTeam {
    @Id private Long id;

    @Column(name = "team_name")
    private String teamName;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public String getTeamName() {
      return teamName;
    }

    public void setTeamName(String teamName) {
      this.teamName = teamName;
    }
  }

  @Entity
  @Table(name = "feat_graph_owner")
  public static class GraphOwner {
    @Id private Long id;
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dept_id")
    private GraphDepartment dept;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id")
    private GraphTeam team;

    @OneToMany(mappedBy = "owner", fetch = FetchType.LAZY)
    private List<GraphTask> tasks;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getName() {
      return name;
    }

    public GraphDepartment getDept() {
      return dept;
    }

    public void setDept(GraphDepartment dept) {
      this.dept = dept;
    }

    public GraphTeam getTeam() {
      return team;
    }

    public void setTeam(GraphTeam team) {
      this.team = team;
    }

    public List<GraphTask> getTasks() {
      return tasks;
    }
  }

  @Entity
  @Table(name = "feat_graph_task")
  public static class GraphTask {
    @Id private Long id;
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private GraphOwner owner;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public void setOwner(GraphOwner owner) {
      this.owner = owner;
    }
  }

  @Entity
  @Table(name = "feat_coll_owner")
  public static class CollOwner {
    @Id private Long id;
    private String name;

    @OneToMany(mappedBy = "owner", fetch = FetchType.LAZY)
    private Set<CollChild> children;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getName() {
      return name;
    }

    public Set<CollChild> getChildren() {
      return children;
    }
  }

  @Entity
  @Table(name = "feat_coll_child")
  public static class CollChild {
    @Id private Long id;
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private CollOwner owner;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getName() {
      return name;
    }

    public void setOwner(CollOwner owner) {
      this.owner = owner;
    }
  }
}
