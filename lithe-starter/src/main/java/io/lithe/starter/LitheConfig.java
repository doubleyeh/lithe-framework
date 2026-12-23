package io.lithe.starter;

import io.lithe.config.Config;
import io.lithe.config.ConfigSourcePriority;
import io.lithe.config.ConfigSources;
import io.lithe.config.yaml.YamlConfigSources;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Spring-Boot-style configuration bootstrap: classpath application.properties/yml,
 * application-{profile} overrides, external file override, environment and system properties.
 */
public final class LitheConfig {

  public static final String ACTIVE_PROPERTY = "lithe.profiles.active";
  public static final String ACTIVE_ENV = "LITHE_PROFILES_ACTIVE";

  private LitheConfig() {}

  public static Config load() {
    Config.Builder builder = Config.builder().addSource(ConfigSources.defaults(java.util.Map.of()));

    addClasspath(builder, "application.properties", ConfigSourcePriority.FILE.value());
    addClasspath(builder, "application.yml", ConfigSourcePriority.FILE.value());
    addClasspath(builder, "application.yaml", ConfigSourcePriority.FILE.value());

    Config base = builder.build();
    String active = activeProfiles(base);
    int profilePriority = ConfigSourcePriority.FILE.value() + 1;
    for (String profile : active.split(",")) {
      String name = profile.trim();
      if (name.isEmpty() || "default".equals(name)) {
        continue;
      }
      addClasspath(builder, "application-" + name + ".properties", profilePriority);
      addClasspath(builder, "application-" + name + ".yml", profilePriority);
      addClasspath(builder, "application-" + name + ".yaml", profilePriority);
    }

    int externalPriority = ConfigSourcePriority.FILE.value() + 2;
    addExternal(builder, "application.properties", externalPriority);
    addExternal(builder, "application.yml", externalPriority);
    addExternal(builder, "application.yaml", externalPriority);

    return builder
        .addSource(ConfigSources.environment())
        .addSource(ConfigSources.systemProperties())
        .build();
  }

  private static void addClasspath(Config.Builder builder, String name, int priority) {
    if (name.endsWith(".properties")) {
      builder.addSource(ConfigSources.classpathProperties(name, priority));
    } else {
      builder.addSource(YamlConfigSources.classpath(name, priority));
    }
  }

  private static void addExternal(Config.Builder builder, String name, int priority) {
    Path path = Path.of(name);
    if (!Files.exists(path)) {
      return;
    }
    if (name.endsWith(".properties")) {
      builder.addSource(ConfigSources.propertiesFile(path, priority));
    } else {
      builder.addSource(YamlConfigSources.file(path, priority));
    }
  }

  private static String activeProfiles(Config base) {
    String fromSystem = System.getProperty(ACTIVE_PROPERTY);
    if (fromSystem != null && !fromSystem.isBlank()) {
      return fromSystem;
    }
    String fromEnv = System.getenv(ACTIVE_ENV);
    if (fromEnv != null && !fromEnv.isBlank()) {
      return fromEnv;
    }
    return base.get(ACTIVE_PROPERTY, base.get("application.profiles.active", "default"));
  }
}
