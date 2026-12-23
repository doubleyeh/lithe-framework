package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.lithe.config.Config;
import org.junit.jupiter.api.Test;

class LitheConfigTest {

  @Test
  void loadsClasspathApplicationConfigAndPlaceholders() {
    Config config = LitheConfig.load();
    assertEquals("hello-from-base", config.get("app.greeting", ""));
    assertEquals("8080", config.get("app.port", ""));
  }

  @Test
  void profileFromSystemPropertyOverridesBase() {
    System.setProperty(LitheConfig.ACTIVE_PROPERTY, "test");
    try {
      Config config = LitheConfig.load();
      assertEquals("hello-from-profile", config.get("app.greeting", ""));
      assertEquals("3", config.get("app.retries", ""));
    } finally {
      System.clearProperty(LitheConfig.ACTIVE_PROPERTY);
    }
  }

  @Test
  void litheBuilderUsesAutoConfigWhenNoneSupplied() throws Exception {
    System.setProperty("demo.server-port", "0");
    Application app = Lithe.create().build();
    assertEquals("hello-from-base", app.config().get("app.greeting", ""));
  }
}
