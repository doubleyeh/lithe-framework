package io.nova.data.processor;

import io.nova.data.orm.annotation.CascadeType;
import io.nova.data.orm.annotation.Column;
import io.nova.data.orm.annotation.Embedded;
import io.nova.data.orm.annotation.Entity;
import io.nova.data.orm.annotation.GeneratedValue;
import io.nova.data.orm.annotation.GenerationType;
import io.nova.data.orm.annotation.Id;
import io.nova.data.orm.annotation.JoinColumn;
import io.nova.data.orm.annotation.JoinTable;
import io.nova.data.orm.annotation.ManyToMany;
import io.nova.data.orm.annotation.ManyToOne;
import io.nova.data.orm.annotation.OneToMany;
import io.nova.data.orm.annotation.OneToOne;
import io.nova.data.orm.annotation.Table;
import io.nova.data.orm.annotation.Transient;
import io.nova.data.orm.annotation.Version;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import javax.tools.StandardLocation;

/**
 * Generates EntityMetadataProvider implementations for @Entity classes without runtime annotation
 * scanning.
 */
@SupportedAnnotationTypes("io.nova.data.orm.annotation.Entity")
public final class EntityMetadataProcessor extends AbstractProcessor {

  private final Set<String> providers = new LinkedHashSet<>();

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    for (Element element : roundEnv.getElementsAnnotatedWith(Entity.class)) {
      if (!(element instanceof TypeElement type)) continue;
      if (type.getKind() != ElementKind.CLASS) {
        error("@Entity can only be applied to a class", type);
        continue;
      }
      generate(type);
    }
    if (roundEnv.processingOver()) writeIndex();
    return true;
  }

  private void generate(TypeElement type) {
    String packageName = packageName(type);
    String simple = type.getSimpleName().toString();
    String providerSimple = simple + "_NovaEntityMetadata";
    String providerFqn =
        packageName.isEmpty() ? providerSimple : packageName + "." + providerSimple;
    String typeName = type.getQualifiedName().toString();
    Table table = type.getAnnotation(Table.class);
    String tableName = table != null && !table.name().isBlank() ? table.name() : snake(simple);

    StringBuilder source = new StringBuilder();
    if (!packageName.isEmpty()) source.append("package ").append(packageName).append(";\n\n");
    source
        .append("public final class ")
        .append(providerSimple)
        .append(" implements io.nova.data.orm.metadata.EntityMetadataProvider {\n")
        .append("  public ")
        .append(providerSimple)
        .append("() {}\n")
        .append("  @Override\n")
        .append("  public io.nova.data.orm.metadata.EntityMetadata metadata() {\n")
        .append("    return io.nova.data.orm.metadata.EntityMetadataBuilder.builder(")
        .append(typeName)
        .append(".class)\n")
        .append("        .table(")
        .append(quote(tableName))
        .append(")\n");

    for (FieldInfo field : collectFields(type)) {
      if (field.element.getModifiers().contains(Modifier.STATIC)
          || field.element.getAnnotation(Transient.class) != null) continue;
      VariableElement element = field.element;
      Column column = element.getAnnotation(Column.class);
      String columnName =
          column != null && !column.name().isBlank()
              ? column.name()
              : snake(element.getSimpleName().toString());
      boolean insertable = column == null || column.insertable();
      boolean updatable = column == null || column.updatable();
      if (element.getAnnotation(Embedded.class) != null) {
        source
            .append("        .embedded(")
            .append(quote(element.getSimpleName().toString()))
            .append(")\n");
        continue;
      }
      if (element.getAnnotation(Id.class) != null) {
        GeneratedValue generated = element.getAnnotation(GeneratedValue.class);
        GenerationType strategy =
            generated == null ? GenerationType.ASSIGNED : generated.strategy();
        source
            .append("        .id(")
            .append(quote(element.getSimpleName().toString()))
            .append(", ")
            .append(quote(columnName))
            .append(", io.nova.data.orm.annotation.GenerationType.")
            .append(strategy.name())
            .append(")\n");
        if (generated != null && strategy == GenerationType.SEQUENCE) {
          String sequenceName =
              generated.sequenceName().isEmpty()
                  ? tableName + "_seq"
                  : generated.sequenceName();
          source.append("        .idSequenceName(").append(quote(sequenceName)).append(")\n");
        }
        continue;
      }
      if (element.getAnnotation(Version.class) != null) {
        source
            .append("        .version(")
            .append(quote(element.getSimpleName().toString()))
            .append(", ")
            .append(quote(columnName))
            .append(")\n");
        continue;
      }
      ManyToOne manyToOne = element.getAnnotation(ManyToOne.class);
      if (manyToOne != null) {
        JoinColumn join = element.getAnnotation(JoinColumn.class);
        String joinColumn =
            join != null && !join.name().isBlank()
                ? join.name()
                : snake(element.getSimpleName().toString()) + "_id";
        source
            .append(
                "        .relation(io.nova.data.orm.metadata.EntityMetadata.RelationKind.MANY_TO_ONE, ")
            .append(quote(element.getSimpleName().toString()))
            .append(", ")
            .append(rawType(field.type))
            .append(".class, io.nova.data.orm.annotation.FetchType.")
            .append(manyToOne.fetch().name())
            .append(", ")
            .append(cascade(manyToOne.cascade()))
            .append(", false, ")
            .append(manyToOne.optional())
            .append(", \"\", ")
            .append(quote(joinColumn))
            .append(", \"\", \"\", \"\")\n");
        continue;
      }
      OneToOne oneToOne = element.getAnnotation(OneToOne.class);
      if (oneToOne != null) {
        JoinColumn join = element.getAnnotation(JoinColumn.class);
        String joinColumn =
            oneToOne.mappedBy().isBlank()
                ? (join != null && !join.name().isBlank()
                    ? join.name()
                    : snake(element.getSimpleName().toString()) + "_id")
                : "";
        source
            .append(
                "        .relation(io.nova.data.orm.metadata.EntityMetadata.RelationKind.ONE_TO_ONE, ")
            .append(quote(element.getSimpleName().toString()))
            .append(", ")
            .append(rawType(field.type))
            .append(".class, io.nova.data.orm.annotation.FetchType.")
            .append(oneToOne.fetch().name())
            .append(", ")
            .append(cascade(oneToOne.cascade()))
            .append(", ")
            .append(oneToOne.orphanRemoval())
            .append(", ")
            .append(oneToOne.optional())
            .append(", ")
            .append(quote(oneToOne.mappedBy()))
            .append(", ")
            .append(quote(joinColumn))
            .append(", \"\", \"\", \"\")\n");
        continue;
      }
      OneToMany oneToMany = element.getAnnotation(OneToMany.class);
      if (oneToMany != null) {
        source
            .append(
                "        .relation(io.nova.data.orm.metadata.EntityMetadata.RelationKind.ONE_TO_MANY, ")
            .append(quote(element.getSimpleName().toString()))
            .append(", ")
            .append(collectionElement(field.type))
            .append(".class, io.nova.data.orm.annotation.FetchType.")
            .append(oneToMany.fetch().name())
            .append(", ")
            .append(cascade(oneToMany.cascade()))
            .append(", ")
            .append(oneToMany.orphanRemoval())
            .append(", true, ")
            .append(quote(oneToMany.mappedBy()))
            .append(", \"\", \"\", \"\", \"\")\n");
        continue;
      }
      ManyToMany manyToMany = element.getAnnotation(ManyToMany.class);
      if (manyToMany != null) {
        JoinTable joinTable = element.getAnnotation(JoinTable.class);
        String jt =
            joinTable != null && !joinTable.name().isBlank()
                ? joinTable.name()
                : tableName + "_" + snake(element.getSimpleName().toString());
        String joinCol =
            joinTable != null && !joinTable.joinColumn().isBlank()
                ? joinTable.joinColumn()
                : tableName + "_id";
        String inverseCol =
            joinTable != null && !joinTable.inverseJoinColumn().isBlank()
                ? joinTable.inverseJoinColumn()
                : "target_id";
        source
            .append(
                "        .relation(io.nova.data.orm.metadata.EntityMetadata.RelationKind.MANY_TO_MANY, ")
            .append(quote(element.getSimpleName().toString()))
            .append(", ")
            .append(collectionElement(field.type))
            .append(".class, io.nova.data.orm.annotation.FetchType.")
            .append(manyToMany.fetch().name())
            .append(", ")
            .append(cascade(manyToMany.cascade()))
            .append(", false, true, ")
            .append(quote(manyToMany.mappedBy()))
            .append(", \"\", ")
            .append(quote(jt))
            .append(", ")
            .append(quote(joinCol))
            .append(", ")
            .append(quote(incol(inverseCol)))
            .append(")\n");
        continue;
      }
      source
          .append("        .column(")
          .append(quote(element.getSimpleName().toString()))
          .append(", ")
          .append(quote(columnName))
          .append(", ")
          .append(insertable)
          .append(", ")
          .append(updatable)
          .append(")\n");
    }
    source.append("        .build();\n  }\n}\n");
    try {
      var file = processingEnv.getFiler().createSourceFile(providerFqn, type);
      try (Writer writer = file.openWriter()) {
        writer.write(source.toString());
      }
      providers.add(providerFqn);
    } catch (IOException ex) {
      error("failed to generate entity metadata: " + ex.getMessage(), type);
    }
  }

  private static String incol(String value) {
    return value;
  }

  private record FieldInfo(VariableElement element, TypeMirror type) {}

  private List<FieldInfo> collectFields(TypeElement type) {
    List<FieldInfo> fields = new ArrayList<>();
    TypeElement current = type;
    while (current != null && !current.getQualifiedName().contentEquals("java.lang.Object")) {
      for (Element element : current.getEnclosedElements()) {
        if (element instanceof VariableElement field)
          fields.add(new FieldInfo(field, field.asType()));
      }
      TypeMirror superclass = current.getSuperclass();
      current =
          superclass instanceof DeclaredType dt && dt.asElement() instanceof TypeElement te
              ? te
              : null;
    }
    return fields;
  }

  private String cascade(CascadeType[] types) {
    if (types.length == 0) return "java.util.List.of()";
    List<String> parts = new ArrayList<>();
    for (CascadeType type : types)
      parts.add("io.nova.data.orm.annotation.CascadeType." + type.name());
    return "java.util.List.of(" + String.join(", ", parts) + ")";
  }

  private String rawType(TypeMirror type) {
    TypeMirror erased = processingEnv.getTypeUtils().erasure(type);
    return erased.toString();
  }

  private String collectionElement(TypeMirror type) {
    if (type instanceof DeclaredType declared && !declared.getTypeArguments().isEmpty()) {
      TypeMirror arg = declared.getTypeArguments().get(0);
      return processingEnv.getTypeUtils().erasure(arg).toString();
    }
    error("collection relation must have a concrete generic element type", null);
    return "java.lang.Object";
  }

  private void writeIndex() {
    if (providers.isEmpty()) return;
    try {
      var file =
          processingEnv
              .getFiler()
              .createResource(
                  StandardLocation.CLASS_OUTPUT, "", "META-INF/nova/data/entities.index");
      try (Writer writer = file.openWriter()) {
        for (String provider : providers) writer.write(provider + "\n");
      }
    } catch (IOException ex) {
      processingEnv
          .getMessager()
          .printMessage(Diagnostic.Kind.ERROR, "failed to write entity index: " + ex.getMessage());
    }
  }

  private static String packageName(TypeElement type) {
    Element current = type;
    while (current != null && !(current instanceof PackageElement))
      current = current.getEnclosingElement();
    return current instanceof PackageElement p ? p.getQualifiedName().toString() : "";
  }

  private static String snake(String name) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isUpperCase(c)) {
        if (i > 0 && out.charAt(out.length() - 1) != '_') out.append('_');
        out.append(Character.toLowerCase(c));
      } else out.append(c);
    }
    return out.toString();
  }

  private static String quote(String value) {
    return "\""
        + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
        + "\"";
  }

  private void error(String message, Element element) {
    processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
  }
}
