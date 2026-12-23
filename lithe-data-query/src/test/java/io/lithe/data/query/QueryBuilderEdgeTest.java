package io.lithe.data.query;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.dialect.mysql.MySqlDialect;
import org.junit.jupiter.api.Test;

class QueryBuilderEdgeTest {

  private static final MySqlDialect D = MySqlDialect.INSTANCE;

  @Test
  void selectColumnJoinsAndWhereVariants() {
    SqlQuery q =
        QueryBuilder.select(D)
            .selectColumn("a")
            .selectAliased("b.c", "alias")
            .from("t1", "t")
            .join("t2", "t.id", "t2.id")
            .leftJoin("t3", "t.id", "t3.id")
            .where("a")
            .ne(1)
            .andWhere("b")
            .gte(2)
            .orWhere("c")
            .lt(3)
            .andWhere("d")
            .lte(4)
            .andWhere("e")
            .isNotNull()
            .andWhere("f")
            .in(java.util.List.of())
            .groupBy("a")
            .having("a")
            .gt(5)
            .build();
    assertTrue(q.sql().contains("JOIN"), q.sql());
    assertTrue(q.sql().contains("LEFT JOIN"), q.sql());
    assertTrue(q.sql().contains("<>"), q.sql());
    assertTrue(q.sql().contains(">="), q.sql());
    assertTrue(q.sql().contains("<"), q.sql());
    assertTrue(q.sql().contains("<="), q.sql());
    assertTrue(q.sql().contains("IS NOT NULL"), q.sql());
    assertTrue(q.sql().contains("1 = 0"), q.sql());
    assertTrue(q.sql().contains("GROUP BY"), q.sql());
    assertTrue(q.sql().contains("HAVING"), q.sql());

    assertThrows(NullPointerException.class, () -> QueryBuilder.select(D).selectColumn(null));
    assertThrows(NullPointerException.class, () -> QueryBuilder.select(D).selectAliased(null, "a"));
    assertThrows(NullPointerException.class, () -> QueryBuilder.select(D).selectAliased("a", null));
    assertThrows(IllegalArgumentException.class, () -> QueryBuilder.insertInto(D, "t").build());
    assertThrows(IllegalArgumentException.class, () -> QueryBuilder.update(D, "t").build());
    assertThrows(
        IllegalStateException.class, () -> QueryBuilder.deleteFrom(D, "t").selectColumn("x"));
    assertThrows(
        IllegalStateException.class,
        () -> QueryBuilder.insertInto(D, "t").column("a", 1).distinct());
  }
}
