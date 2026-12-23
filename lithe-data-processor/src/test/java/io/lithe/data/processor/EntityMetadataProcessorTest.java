package io.lithe.data.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.orm.metadata.EntityMetadata;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EntityMetadataProcessorTest {
  @TempDir Path tempDir;

  @Test
  void generatesAndRegistersEntityMetadataWithoutRuntimeAnnotationScanning() throws Exception {
    Path src = tempDir.resolve("src/com/example");
    Files.createDirectories(src);
    Path entity = src.resolve("Person.java");
    Files.writeString(
        entity,
        """
        package com.example;
        import io.lithe.data.orm.annotation.*;
        @Entity
        @Table(name = "people")
        public class Person {
          @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
          @Column(name = "full_name") private String name;
          @Version private Long version;
          @ManyToOne(fetch = FetchType.EAGER, cascade = {CascadeType.PERSIST}) @JoinColumn(name = "org_id") private Organization org;
          private String ignored;
        }
        """,
        StandardCharsets.UTF_8);
    Path org = src.resolve("Organization.java");
    Files.writeString(
        org,
        """
        package com.example;
        import io.lithe.data.orm.annotation.*;
        @Entity @Table(name = "orgs")
        public class Organization {
          @Id @GeneratedValue private Long id;
          private String title;
        }
        """,
        StandardCharsets.UTF_8);
    Path classes = tempDir.resolve("classes");
    Path generated = tempDir.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String classpath =
        Path.of(EntityMetadata.class.getProtectionDomain().getCodeSource().getLocation().toURI())
            .toString();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fm =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      var units = fm.getJavaFileObjects(entity.toFile(), org.toFile());
      var task =
          compiler.getTask(
              null,
              fm,
              diagnostics,
              List.of(
                  "-classpath", classpath, "-d", classes.toString(), "-s", generated.toString()),
              null,
              units);
      task.setProcessors(List.of(new EntityMetadataProcessor()));
      success = task.call();
    }
    assertTrue(success, diagnostics.toString());
    Path index = classes.resolve("META-INF/lithe/data/entities.index");
    assertTrue(Files.exists(index));
    String indexText = Files.readString(index);
    assertTrue(indexText.contains("com.example.Person_LitheEntityMetadata"));
    assertTrue(indexText.contains("com.example.Organization_LitheEntityMetadata"));

    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
      EntityMetadataRegistry registry = new EntityMetadataRegistry().loadGenerated(loader);
      Class<?> personType = Class.forName("com.example.Person", true, loader);
      EntityMetadata metadata = registry.metadata(personType);
      assertEquals("people", metadata.tableName());
      assertEquals("id", metadata.id().columnName());
      assertEquals(
          "full_name",
          metadata.columns().stream()
              .filter(c -> c.fieldName().equals("name"))
              .findFirst()
              .orElseThrow()
              .columnName());
      assertNotNull(metadata.version());
      assertEquals(1, metadata.relations().size());
      assertEquals("org_id", metadata.relations().get(0).joinColumn());
      assertTrue(
          metadata
              .relations()
              .get(0)
              .cascade()
              .contains(io.lithe.data.orm.annotation.CascadeType.PERSIST));
      assertEquals(
          "orgs",
          registry.metadata(Class.forName("com.example.Organization", true, loader)).tableName());
    }
  }
}
