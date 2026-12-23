package io.lithe.config.processor;

import io.lithe.config.ConfigObject;
import io.lithe.config.ConfigProperty;
import io.lithe.config.Max;
import io.lithe.config.Min;
import io.lithe.config.NotBlank;
import java.io.IOException;
import java.io.Writer;
import java.util.List;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

/**
 * Annotation processor generating compile-time {@code ConfigMetadata} for @ConfigObject records.
 */
@SupportedAnnotationTypes("io.lithe.config.ConfigObject")
public final class ConfigMetadataProcessor extends AbstractProcessor {

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    for (Element element : roundEnv.getElementsAnnotatedWith(ConfigObject.class)) {
      if (!(element instanceof TypeElement typeElement)) {
        continue;
      }
      if (typeElement.getKind() != ElementKind.RECORD) {
        processingEnv
            .getMessager()
            .printMessage(
                Diagnostic.Kind.ERROR,
                "@ConfigObject can only be applied to a record type",
                typeElement);
        continue;
      }
      generate(typeElement);
    }
    return true;
  }

  private void generate(TypeElement typeElement) {
    ConfigObject annotation = typeElement.getAnnotation(ConfigObject.class);
    String prefix = normalizePrefix(annotation.prefix());
    PackageElement packageElement = processingEnv.getElementUtils().getPackageOf(typeElement);
    String packageName = packageElement.getQualifiedName().toString();
    String simpleName = typeElement.getSimpleName().toString();
    String generatedSimpleName = simpleName + "ConfigMetadata";
    String generatedName =
        packageName.isEmpty() ? generatedSimpleName : packageName + "." + generatedSimpleName;

    StringBuilder source = new StringBuilder();
    if (!packageName.isEmpty()) {
      source.append("package ").append(packageName).append(";\n\n");
    }
    source
        .append(
            "@javax.annotation.processing.Generated(\"io.lithe.config.processor.ConfigMetadataProcessor\")\n")
        .append("public final class ")
        .append(generatedSimpleName)
        .append(" implements io.lithe.config.ConfigMetadata {\n\n")
        .append("  public static final ")
        .append(generatedSimpleName)
        .append(" INSTANCE = new ")
        .append(generatedSimpleName)
        .append("();\n\n")
        .append(
            "  private static final java.util.List<io.lithe.config.ConfigPropertyMetadata> PROPERTIES =\n")
        .append("      java.util.List.of(\n");

    List<? extends RecordComponentElement> components = typeElement.getRecordComponents();
    for (int i = 0; i < components.size(); i++) {
      RecordComponentElement component = components.get(i);
      String componentName = component.getSimpleName().toString();
      ConfigProperty property = component.getAnnotation(ConfigProperty.class);
      Min minAnnotation = component.getAnnotation(Min.class);
      Max maxAnnotation = component.getAnnotation(Max.class);
      NotBlank notBlankAnnotation = component.getAnnotation(NotBlank.class);

      String key;
      if (property != null && !property.name().isBlank()) {
        key = property.name();
      } else {
        key = join(prefix, toKebabCase(componentName));
      }
      boolean required = property == null || property.required();
      String defaultValue = null;
      if (property != null && !ConfigProperty.NO_DEFAULT.equals(property.defaultValue())) {
        defaultValue = property.defaultValue();
      }
      Long min = minAnnotation == null ? null : minAnnotation.value();
      Long max = maxAnnotation == null ? null : maxAnnotation.value();
      boolean notBlank = notBlankAnnotation != null;
      String typeName = component.asType().toString();

      source
          .append("          new io.lithe.config.ConfigPropertyMetadata(")
          .append(quote(key))
          .append(", ")
          .append(quote(componentName))
          .append(", ")
          .append(quote(typeName))
          .append(", ")
          .append(required)
          .append(", ")
          .append(defaultValue == null ? "null" : quote(defaultValue))
          .append(", ")
          .append(min == null ? "null" : min + "L")
          .append(", ")
          .append(max == null ? "null" : max + "L")
          .append(", ")
          .append(notBlank)
          .append(")")
          .append(i == components.size() - 1 ? "" : ",")
          .append("\n");
    }
    source
        .append("      );\n\n")
        .append("  private ")
        .append(generatedSimpleName)
        .append("() {}\n\n")
        .append("  @Override\n")
        .append("  public String typeName() {\n")
        .append("    return ")
        .append(quote(typeElement.getQualifiedName().toString()))
        .append(";\n")
        .append("  }\n\n")
        .append("  @Override\n")
        .append("  public String prefix() {\n")
        .append("    return ")
        .append(quote(prefix))
        .append(";\n")
        .append("  }\n\n")
        .append("  @Override\n")
        .append("  public java.util.List<io.lithe.config.ConfigPropertyMetadata> properties() {\n")
        .append("    return PROPERTIES;\n")
        .append("  }\n")
        .append("}\n");

    try {
      JavaFileObject file = processingEnv.getFiler().createSourceFile(generatedName, typeElement);
      try (Writer writer = file.openWriter()) {
        writer.write(source.toString());
      }
    } catch (IOException ex) {
      processingEnv
          .getMessager()
          .printMessage(
              Diagnostic.Kind.ERROR,
              "failed to generate config metadata for " + typeElement.getQualifiedName(),
              typeElement);
    }
  }

  private static String normalizePrefix(String prefix) {
    if (prefix == null) {
      return "";
    }
    String trimmed = prefix.trim();
    while (trimmed.endsWith(".")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }

  private static String join(String prefix, String name) {
    return prefix == null || prefix.isEmpty() ? name : prefix + "." + name;
  }

  private static String toKebabCase(String name) {
    StringBuilder builder = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char ch = name.charAt(i);
      if (Character.isUpperCase(ch)) {
        if (i > 0 && builder.charAt(builder.length() - 1) != '-') {
          builder.append('-');
        }
        builder.append(Character.toLowerCase(ch));
      } else if (ch == '_') {
        builder.append('-');
      } else {
        builder.append(ch);
      }
    }
    return builder.toString();
  }

  private static String quote(String value) {
    StringBuilder builder = new StringBuilder("\"");
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      switch (ch) {
        case '\\' -> builder.append("\\\\");
        case '"' -> builder.append("\\\"");
        case '\n' -> builder.append("\\n");
        case '\r' -> builder.append("\\r");
        case '\t' -> builder.append("\\t");
        default -> {
          if (ch < 0x20 || ch == 0x7f) {
            builder.append(String.format("\\u%04x", (int) ch));
          } else {
            builder.append(ch);
          }
        }
      }
    }
    builder.append('"');
    return builder.toString();
  }
}
