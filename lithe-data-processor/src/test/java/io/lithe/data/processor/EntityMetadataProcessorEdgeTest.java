package io.lithe.data.processor;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EntityMetadataProcessorEdgeTest {

  @TempDir Path tempDir;

  private record Result(boolean success, String diagnostics, Path classes, Path generated) {}

  private Result compile(String name, String source) throws Exception {
    Path src = tempDir.resolve("src/com/example");
    Files.createDirectories(src);
    Path file = src.resolve(name);
    Files.writeString(file, source, StandardCharsets.UTF_8);
    Path work = tempDir.resolve("work-" + System.nanoTime());
    Path classes = work.resolve("classes");
    Path generated = work.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String classpath =
        Path.of(
                io.lithe.data.orm.metadata.EntityMetadata.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI())
            .toString();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    boolean success;
    try (StandardJavaFileManager fm =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<JavaFileObject> units = new ArrayList<>();
      fm.getJavaFileObjects(file.toFile()).forEach(units::add);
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
    StringBuilder text = new StringBuilder();
    for (Diagnostic<?> d : diagnostics.getDiagnostics()) {
      text.append(d.getMessage(null)).append('\n');
    }
    return new Result(success, text.toString(), classes, generated);
  }

  @Test
  void generatesMetadataForAllRelationAndColumnFeatures() throws Exception {
    String source =
        """
        package com.example;
        import java.util.*;
        import io.lithe.data.orm.annotation.*;
        @Entity
        public class Order extends BaseEntity {
          @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
          @Column(name = "code", insertable = false, updatable = false) private String orderCode;
          @Version private Long version;
          @Transient private String ignored;
          private static String constant = "x";
          @Embedded private Address address;
          @ManyToOne(fetch = FetchType.EAGER) private Customer customer;
          @ManyToOne @JoinColumn(name = "seller_id") private Customer seller;
          @OneToOne(orphanRemoval = true, optional = false) private Profile profile;
          @OneToOne(mappedBy = "head") private Dept dept;
          @OneToMany(mappedBy = "order", cascade = {CascadeType.PERSIST, CascadeType.REMOVE}, orphanRemoval = true)
          private List<Item> items;
          @ManyToMany private List<Tag> tags;
          @ManyToMany @JoinTable(name = "order_label", joinColumn = "oid", inverseJoinColumn = "lid")
          private Set<Label> labels;
        }
        class BaseEntity { private String createdBy; }
        class Address { String city; }
        class Customer { @Id Long id; }
        class Profile { @Id Long id; }
        class Dept { @Id Long id; Object head; }
        class Item { @Id Long id; }
        class Tag { @Id Long id; }
        class Label { @Id Long id; }
        """;
    Result result = compile("Order.java", source);
    assertTrue(result.success(), result.diagnostics());
    String generated =
        Files.readString(result.generated().resolve("com/example/Order_LitheEntityMetadata.java"));
    assertTrue(generated.contains(".table(\"order\")"), generated);
    assertTrue(generated.contains(".embedded(\"address\")"), generated);
    assertTrue(generated.contains("MANY_TO_ONE"), generated);
    assertTrue(generated.contains("ONE_TO_ONE"), generated);
    assertTrue(generated.contains("ONE_TO_MANY"), generated);
    assertTrue(generated.contains("MANY_TO_MANY"), generated);
    assertTrue(generated.contains("CascadeType.REMOVE"), generated);
    assertTrue(generated.contains("seller_id"), generated);
    assertTrue(generated.contains("createdBy"), generated);

    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {result.classes().toUri().toURL()}, getClass().getClassLoader())) {
      var registry = new io.lithe.data.orm.metadata.EntityMetadataRegistry().loadGenerated(loader);
      Class<?> orderType = Class.forName("com.example.Order", true, loader);
      var metadata = registry.metadata(orderType);
      assertEquals("order", metadata.tableName());
      assertNotNull(metadata.id());
      assertNotNull(metadata.version());
      assertTrue(metadata.columns().stream().anyMatch(c -> c.columnName().equals("code")));
      assertEquals(7, metadata.relations().size());
    }
  }

  @Test
  void rejectsEntityOnInterfaceAndRawCollectionRelation() throws Exception {
    Result badType =
        compile(
            "Bad.java",
            """
        package com.example;
        import io.lithe.data.orm.annotation.Entity;
        @Entity public interface Bad {}
        """);
    assertFalse(badType.success());
    assertTrue(
        badType.diagnostics().contains("@Entity can only be applied to a class"),
        badType.diagnostics());

    Result raw =
        compile(
            "Raw.java",
            """
        package com.example;
        import java.util.List;
        import io.lithe.data.orm.annotation.*;
        @Entity public class Raw {
          @Id Long id;
          @OneToMany List items;
        }
        """);
    assertFalse(raw.success());
    assertTrue(
        raw.diagnostics().contains("collection relation must have a concrete generic"),
        raw.diagnostics());
  }
}
