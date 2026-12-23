package io.lithe.data.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.dialect.mysql.MySqlDialect;
import java.util.List;
import org.junit.jupiter.api.Test;

class QueryBuilderTest {
  private final MySqlDialect dialect = MySqlDialect.INSTANCE;

  @Test
  void buildsSelectWithConditionsJoinsGroupingOrderingAndPaging() {
    SqlQuery query =
        QueryBuilder.select(dialect, "u.id", "u.name")
            .distinct()
            .from("users")
            .leftJoin("orders", "u.id", "orders.user_id")
            .where("u.status")
            .eq("ACTIVE")
            .andWhere("age")
            .between(18, 65)
            .orWhere("email")
            .like("%@example.com%")
            .andWhere("role")
            .in(List.of("admin", "staff"))
            .andWhere("deleted_at")
            .isNull()
            .groupBy("u.id", "u.name")
            .having("u.id")
            .gt(0)
            .orderByDesc("u.id")
            .limit(10)
            .offset(20)
            .build();
    assertEquals(7, query.parameters().size());
    assertEquals("ACTIVE", query.parameters().get(0));
    assertEquals(18, query.parameters().get(1));
    assertEquals(65, query.parameters().get(2));
    assertEquals("%@example.com%", query.parameters().get(3));
    assertTrue(query.sql().startsWith("SELECT DISTINCT"));
    assertTrue(query.sql().contains("LEFT JOIN `orders` ON `u`.`id` = `orders`.`user_id`"));
    assertTrue(
        query
            .sql()
            .contains(
                "WHERE `u`.`status` = ? AND `age` BETWEEN ? AND ? OR `email` LIKE ? AND `role` IN (?, ?) AND `deleted_at` IS NULL"));
    assertTrue(query.sql().contains("GROUP BY `u`.`id`, `u`.`name`"));
    assertTrue(query.sql().contains("HAVING `u`.`id` > ?"));
    assertTrue(query.sql().endsWith("ORDER BY `u`.`id` DESC LIMIT 10 OFFSET 20"));
  }

  @Test
  void buildsInsertUpdateDeleteAndRejectsUnsafeIdentifiers() {
    SqlQuery insert =
        QueryBuilder.insertInto(dialect, "users").column("name", "a").column("age", 3).build();
    assertEquals("INSERT INTO `users` (`name`, `age`) VALUES (?, ?)", insert.sql());
    assertEquals(List.of("a", 3), insert.parameters());
    SqlQuery update =
        QueryBuilder.update(dialect, "users")
            .set("name", "b")
            .where("id")
            .eq(1)
            .orWhere("id")
            .eq(2)
            .build();
    assertEquals("UPDATE `users` SET `name` = ? WHERE `id` = ? OR `id` = ?", update.sql());
    assertEquals(List.of("b", 1, 2), update.parameters());
    SqlQuery delete =
        QueryBuilder.deleteFrom(dialect, "users").where("expired").isNotNull().build();
    assertEquals("DELETE FROM `users` WHERE `expired` IS NOT NULL", delete.sql());
    assertThrows(
        IllegalArgumentException.class,
        () -> QueryBuilder.select(dialect, "id; DROP TABLE users").from("users").build());
    assertEquals(
        "SELECT `id` FROM `users` WHERE 1 = 0",
        QueryBuilder.select(dialect, "id").from("users").where("age").in(List.of()).build().sql());
  }
}
