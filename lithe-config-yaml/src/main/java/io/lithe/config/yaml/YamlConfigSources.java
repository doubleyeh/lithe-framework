package io.lithe.config.yaml;

import io.lithe.config.ConfigSource;
import io.lithe.config.ConfigSourcePriority;
import io.lithe.config.ConfigSources;
import io.lithe.config.LitheConfigException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/** YAML file/config source adapter; flattens nested mappings into dot-separated keys. */
public final class YamlConfigSources {

  private YamlConfigSources() {}

  /** Loads a classpath YAML resource; missing resources produce an empty source. */
  public static ConfigSource classpath(String resourceName) {
    return classpath(resourceName, ConfigSourcePriority.FILE.value());
  }

  public static ConfigSource classpath(String resourceName, int priority) {
    Objects.requireNonNull(resourceName, "resourceName");
    ClassLoader loader = Thread.currentThread().getContextClassLoader();
    if (loader == null) {
      loader = YamlConfigSources.class.getClassLoader();
    }
    java.io.InputStream stream = loader.getResourceAsStream(resourceName);
    if (stream == null) {
      return ConfigSources.of("classpath:" + resourceName, priority, Map.of());
    }
    try (java.io.InputStreamReader reader =
        new java.io.InputStreamReader(stream, StandardCharsets.UTF_8)) {
      StringBuilder content = new StringBuilder();
      char[] buffer = new char[4096];
      int count;
      while ((count = reader.read(buffer)) != -1) {
        content.append(buffer, 0, count);
      }
      return parse("classpath:" + resourceName, priority, content.toString(), resourceName);
    } catch (IOException ex) {
      throw new LitheConfigException(
          LitheConfigException.Reason.SOURCE_LOAD_FAILED,
          null,
          "failed to load classpath YAML '" + resourceName + "': " + ex.getMessage(),
          ex);
    }
  }

  /** Loads a UTF-8 YAML file using the standard FILE priority. */
  public static ConfigSource file(Path path) {
    return file(path, ConfigSourcePriority.FILE.value());
  }

  public static ConfigSource file(Path path, int priority) {
    Objects.requireNonNull(path, "path");
    String content;
    try {
      content = Files.readString(path, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new LitheConfigException(
          LitheConfigException.Reason.SOURCE_LOAD_FAILED,
          null,
          "failed to load YAML configuration file '" + path + "': " + ex.getMessage(),
          ex);
    }
    return parse("file:" + path, priority, content, path.toString());
  }

  /** Parses an in-memory YAML document with the standard FILE priority. */
  public static ConfigSource yaml(String yamlContent) {
    return parse("yaml", ConfigSourcePriority.FILE.value(), yamlContent, "<inline>");
  }

  public static ConfigSource of(String name, int priority, String yamlContent) {
    return parse(name, priority, yamlContent, name);
  }

  private static ConfigSource parse(String name, int priority, String content, String origin) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(content, "content");
    Map<String, String> flattened = new LinkedHashMap<>();
    try {
      LoaderOptions options = new LoaderOptions();
      Yaml yaml = new Yaml(new SafeConstructor(options));
      for (Object document : yaml.loadAll(content)) {
        if (document == null) {
          continue;
        }
        if (!(document instanceof Map<?, ?> map)) {
          throw new LitheConfigException(
              LitheConfigException.Reason.SOURCE_LOAD_FAILED,
              null,
              "YAML root must be a mapping in '" + origin + "'");
        }
        flattenMap("", map, flattened);
      }
    } catch (LitheConfigException ex) {
      throw ex;
    } catch (YAMLException | IllegalArgumentException ex) {
      throw new LitheConfigException(
          LitheConfigException.Reason.SOURCE_LOAD_FAILED,
          null,
          "failed to parse YAML configuration '" + origin + "': " + ex.getMessage(),
          ex);
    }
    return ConfigSources.of(name, priority, flattened);
  }

  private static void flattenMap(String prefix, Map<?, ?> map, Map<String, String> output) {
    for (Map.Entry<?, ?> entry : map.entrySet()) {
      if (entry.getKey() == null) {
        throw new LitheConfigException(
            LitheConfigException.Reason.SOURCE_LOAD_FAILED,
            null,
            "YAML mapping key must not be null");
      }
      String key =
          prefix.isEmpty() ? String.valueOf(entry.getKey()) : prefix + "." + entry.getKey();
      flattenValue(key, entry.getValue(), output);
    }
  }

  private static void flattenValue(String key, Object value, Map<String, String> output) {
    if (value == null) {
      return;
    }
    if (value instanceof Map<?, ?> map) {
      flattenMap(key, map, output);
      return;
    }
    if (value instanceof Collection<?> collection) {
      boolean allScalars = true;
      for (Object element : collection) {
        if (element instanceof Map<?, ?> || element instanceof Collection<?>) {
          allScalars = false;
          break;
        }
      }
      if (allScalars) {
        StringBuilder joined = new StringBuilder();
        for (Object element : collection) {
          if (joined.length() > 0) {
            joined.append(',');
          }
          if (element != null) {
            joined.append(element);
          }
        }
        output.put(key, joined.toString());
      } else {
        int index = 0;
        for (Object element : collection) {
          flattenValue(key + "[" + index + "]", element, output);
          index++;
        }
      }
      return;
    }
    output.put(key, String.valueOf(value));
  }
}
