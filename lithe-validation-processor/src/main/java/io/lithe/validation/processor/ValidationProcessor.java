package io.lithe.validation.processor;

import io.lithe.validation.Max;
import io.lithe.validation.Min;
import io.lithe.validation.NotBlank;
import io.lithe.validation.NotNull;
import io.lithe.validation.Pattern;
import io.lithe.validation.Size;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedSourceVersion;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

/** Generates zero-reflection validators for record components carrying validation annotations. */
@SupportedAnnotationTypes({
  "io.lithe.validation.NotBlank",
  "io.lithe.validation.NotNull",
  "io.lithe.validation.Pattern",
  "io.lithe.validation.Size",
  "io.lithe.validation.Min",
  "io.lithe.validation.Max"
})
@SupportedSourceVersion(SourceVersion.RELEASE_21)
public final class ValidationProcessor extends AbstractProcessor {

  private record Constraint(
      String field, String kind, String message, String regexp, long min, long max) {}

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    Map<TypeElement, List<Constraint>> collected = new LinkedHashMap<>();
    collect(
        roundEnv,
        NotBlank.class,
        (e, m) -> new Constraint(e.getSimpleName().toString(), "NotBlank", m, null, 0, 0),
        collected);
    collect(
        roundEnv,
        NotNull.class,
        (e, m) -> new Constraint(e.getSimpleName().toString(), "NotNull", m, null, 0, 0),
        collected);
    collect(
        roundEnv,
        Pattern.class,
        (e, m) -> {
          Pattern a = e.getAnnotation(Pattern.class);
          return new Constraint(e.getSimpleName().toString(), "Pattern", m, a.regexp(), 0, 0);
        },
        collected);
    collect(
        roundEnv,
        Size.class,
        (e, m) -> {
          Size a = e.getAnnotation(Size.class);
          return new Constraint(e.getSimpleName().toString(), "Size", m, null, a.min(), a.max());
        },
        collected);
    collect(
        roundEnv,
        Min.class,
        (e, m) -> {
          Min a = e.getAnnotation(Min.class);
          return new Constraint(e.getSimpleName().toString(), "Min", m, null, a.value(), 0);
        },
        collected);
    collect(
        roundEnv,
        Max.class,
        (e, m) -> {
          Max a = e.getAnnotation(Max.class);
          return new Constraint(e.getSimpleName().toString(), "Max", m, null, 0, a.value());
        },
        collected);

    for (Map.Entry<TypeElement, List<Constraint>> entry : collected.entrySet()) {
      generate(entry.getKey(), entry.getValue());
    }
    return true;
  }

  private void collect(
      RoundEnvironment env,
      Class<? extends java.lang.annotation.Annotation> type,
      java.util.function.BiFunction<Element, String, Constraint> factory,
      Map<TypeElement, List<Constraint>> collected) {
    for (Element element : env.getElementsAnnotatedWith(type)) {
      Element owner = element;
      while (owner != null && !(owner instanceof TypeElement)) {
        owner = owner.getEnclosingElement();
      }
      if (owner == null) {
        error(
            "@" + type.getSimpleName() + " must be placed on a record component or field", element);
        continue;
      }
      String message =
          switch (type.getSimpleName()) {
            case "NotBlank" -> element.getAnnotation(NotBlank.class).message();
            case "NotNull" -> element.getAnnotation(NotNull.class).message();
            case "Pattern" -> element.getAnnotation(Pattern.class).message();
            case "Size" -> element.getAnnotation(Size.class).message();
            case "Min" -> element.getAnnotation(Min.class).message();
            case "Max" -> element.getAnnotation(Max.class).message();
            default -> "";
          };
      Constraint constraint = factory.apply(element, message);
      List<Constraint> list =
          collected.computeIfAbsent((TypeElement) owner, k -> new ArrayList<>());
      boolean duplicate =
          list.stream()
              .anyMatch(
                  c -> c.field().equals(constraint.field()) && c.kind().equals(constraint.kind()));
      if (!duplicate) {
        list.add(constraint);
      }
    }
  }

  private void generate(TypeElement type, List<Constraint> constraints) {
    if (type.getKind() != ElementKind.RECORD) {
      error(
          "validation constraints are only supported on records: " + type.getQualifiedName(), type);
      return;
    }
    String packageName = packageName(type);
    String simpleName = type.getSimpleName().toString() + "Validator";
    String fqn = packageName.isEmpty() ? simpleName : packageName + "." + simpleName;
    String typeName = type.getQualifiedName().toString();

    StringBuilder source = new StringBuilder();
    if (!packageName.isEmpty()) {
      source.append("package ").append(packageName).append(";\n\n");
    }
    source
        .append("public final class ")
        .append(simpleName)
        .append(" {\n")
        .append("  private ")
        .append(simpleName)
        .append("() {}\n\n")
        .append("  public static void validate(")
        .append(typeName)
        .append(" value) {\n")
        .append("    if (value == null) {\n")
        .append("      throw new io.lithe.validation.ValidationException(\"")
        .append(typeName)
        .append("\", \"参数不能为空\");\n")
        .append("    }\n");

    for (Constraint c : constraints) {
      String field = c.field();
      String message = c.message().isEmpty() ? defaultMessage(c) : c.message();
      String error =
          "throw new io.lithe.validation.ValidationException(\""
              + field
              + "\", "
              + quote(message)
              + ");";
      source.append("    {\n");
      switch (c.kind()) {
        case "NotBlank" ->
            source
                .append("      String checked = value.")
                .append(field)
                .append("();\n")
                .append("      if (checked == null || checked.isBlank()) { ")
                .append(error)
                .append(" }\n");
        case "NotNull" ->
            source
                .append("      if (value.")
                .append(field)
                .append("() == null) { ")
                .append(error)
                .append(" }\n");
        case "Pattern" ->
            source
                .append("      String checked = value.")
                .append(field)
                .append("();\n")
                .append("      if (checked != null && !checked.matches(")
                .append(quote(c.regexp()))
                .append(")) { ")
                .append(error)
                .append(" }\n");
        case "Size" ->
            source
                .append("      String checked = value.")
                .append(field)
                .append("();\n")
                .append("      if (checked != null && (checked.length() < ")
                .append(c.min())
                .append(" || checked.length() > ")
                .append(c.max())
                .append(")) { ")
                .append(error)
                .append(" }\n");
        case "Min", "Max" ->
            source
                .append("      Number checked = value.")
                .append(field)
                .append("();\n")
                .append("      if (checked == null) { ")
                .append(error)
                .append(" }\n")
                .append("      long number = checked.longValue();\n")
                .append("      if (number ")
                .append(c.kind().equals("Min") ? "<" : ">")
                .append(" ")
                .append(c.kind().equals("Min") ? c.min() : c.max())
                .append(") { ")
                .append(error)
                .append(" }\n");
        default -> throw new IllegalStateException(c.kind());
      }
      source.append("    }\n");
    }
    source.append("  }\n}\n");

    try {
      JavaFileObject file = processingEnv.getFiler().createSourceFile(fqn, type);
      try (Writer writer = file.openWriter()) {
        writer.write(source.toString());
      }
    } catch (IOException ex) {
      error("failed to generate validator: " + fqn, type);
    }
  }

  private static String defaultMessage(Constraint c) {
    return switch (c.kind()) {
      case "NotBlank" -> "不能为空";
      case "NotNull" -> "不能为空";
      case "Pattern" -> "格式不正确";
      case "Size" -> "长度不合法";
      case "Min" -> "不能小于 " + c.min();
      case "Max" -> "不能大于 " + c.max();
      default -> "校验失败";
    };
  }

  private static String packageName(TypeElement type) {
    Element element = type;
    while (element != null && !(element instanceof javax.lang.model.element.PackageElement)) {
      element = element.getEnclosingElement();
    }
    return element instanceof javax.lang.model.element.PackageElement p
        ? p.getQualifiedName().toString()
        : "";
  }

  private static String quote(String value) {
    StringBuilder out = new StringBuilder("\"");
    for (char ch : value.toCharArray()) {
      switch (ch) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> out.append(ch);
      }
    }
    return out.append('"').toString();
  }

  private void error(String message, Element element) {
    processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
  }
}
