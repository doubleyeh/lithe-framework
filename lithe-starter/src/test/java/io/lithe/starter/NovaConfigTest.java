package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.lithe.config.Config;
import org.junit.jupiter.api.Test;

class NovaConfigTest {

  @Test
  void loadsClasspathApplicationConfigAndPlaceholders() {
    Config config = NovaConfig.load();
    assertEquals("hello-from-base", config.get("app.greeting", ""));
    assertEquals("8080", config.get("app.port", ""));
  }

  @Test
  void profileFromSystemPropertyOverridesBase() {
    System.setProperty(NovaConfig.ACTIVE_PROPERTY, "test");
    try {
      Config config = NovaConfig.load();
      assertEquals("hello-from-profile", config.get("app.greeting", ""));
      assertEquals("3", config.get("app.retries", ""));
    } finally {
      System.clearProperty(NovaConfig.ACTIVE_PROPERTY);
    }
  }

  @Test
  void novaBuilderUsesAutoConfigWhenNoneSupplied() throws Exception {
    System.setProperty("demo.server-port", "0");
    Application app = Lithe.create().build();
    assertEquals("hello-from-base", app.config().get("app.greeting", ""));
  }
}
