package io.lithe.data.processor;

import io.lithe.data.mapping.Dto;
import io.lithe.data.mapping.DtoColumn;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import javax.tools.StandardLocation;

/** Generates compile-time DTO row mappers and registers them through a classpath index. */
@SupportedAnnotationTypes("io.lithe.data.mapping.Dto")
public final class DtoMapperProcessor extends AbstractProcessor {

  private static final Set<String> SUPPORTED_TYPES =
      Set.of(
          "java.lang.String",
          "java.lang.Byte",
          "java.lang.Short",
          "java.lang.Integer",
          "java.lang.Long",
          "java.lang.Float",
          "java.lang.Double",
          "java.math.BigDecimal",
          "java.lang.Boolean",
          "java.time.LocalDate",
          "java.time.LocalTime",
          "java.time.LocalDateTime",
          "java.time.Instant",
          "java.time.OffsetDateTime",
          "java.util.UUID");

  private final Set<String> providers = new LinkedHashSet<>();
  private final Set<String> processed = new HashSet<>();

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    for (Element element : roundEnv.getElementsAnnotatedWith(Dto.class)) {
      if (element instanceof TypeElement type) {
        generate(type);
      } else {
        error("@Dto can only be applied to a record or class", element);
      }
    }
    if (roundEnv.processingOver()) {
      writeIndex();
    }
    return true;
  }

  private void generate(TypeElement type) {
    String fqn = type.getQualifiedName().toString();
    if (!processed.add(fqn)) {
      return;
    }
    if (type.getKind() != ElementKind.CLASS && type.getKind() != ElementKind.RECORD) {
      error("@Dto can only be applied to a record or class", type);
      return;
    }
    if (type.getModifiers().contains(Modifier.ABSTRACT)) {
      error("@Dto type must not be abstract: " + fqn, type);
      return;
    }
    if (type.getModifiers().contains(Modifier.PRIVATE)) {
      error("@Dto type must not be private: " + fqn, type);
      return;
    }
    if (type.getNestingKind() == NestingKind.MEMBER
        && !type.getModifiers().contains(Modifier.STATIC)
        && type.getKind() != ElementKind.RECORD) {
      error("@Dto nested class must be static: " + fqn, type);
      return;
    }

    MappingPlan plan = type.getKind() == ElementKind.RECORD ? recordPlan(type) : classPlan(type);
    if (plan == null) {
      return;
    }
    String packageName = packageName(type);
    String providerSimple = flattenedName(type) + "_LitheDtoMapper";
    String providerFqn =
        packageName.isEmpty() ? providerSimple : packageName + "." + providerSimple;
    String typeName = type.getQualifiedName().toString();

    StringBuilder source = new StringBuilder();
    if (!packageName.isEmpty()) {
      source.append("package ").append(packageName).append(";\n\n");
    }
    source
        .append("public final class ")
        .append(providerSimple)
        .append(" implements io.lithe.data.mapping.DtoMapperProvider<")
        .append(typeName)
        .append("> {\n")
        .append("  public ")
        .append(providerSimple)
        .append("() {}\n")
        .append("  @Override\n")
        .append("  public java.lang.Class<")
        .append(typeName)
        .append("> dtoType() {\n")
        .append("    return ")
        .append(typeName)
        .append(".class;\n")
        .append("  }\n")
        .append("  @Override\n")
        .append("  public io.lithe.data.mapping.DtoMapperProvider.Kind kind() {\n")
        .append("    return io.lithe.data.mapping.DtoMapperProvider.Kind.")
        .append(plan.kind().name())
        .append(";\n")
        .append("  }\n");
    if (plan.kind() == io.lithe.data.mapping.DtoMapperProvider.Kind.CONSTRUCTOR) {
      source
          .append("  @Override\n")
          .append("  public java.lang.Class<?>[] constructorParameterTypes() {\n")
          .append("    return ");
      appendClassArray(source, plan.constructorParameterTypes());
      source.append(";\n  }\n");
    }
    source
        .append("  @Override\n")
        .append("  public io.lithe.data.RowMapper<")
        .append(typeName)
        .append("> mapper() {\n")
        .append("    return ")
        .append(providerSimple)
        .append("::map;\n")
        .append("  }\n")
        .append("  private static ")
        .append(typeName)
        .append(" map(io.lithe.data.ResultRow row) {\n");
    for (int i = 0; i < plan.bindings().size(); i++) {
      Binding binding = plan.bindings().get(i);
      source
          .append("    ")
          .append(binding.type())
          .append(" v")
          .append(i)
          .append(" = (")
          .append(castType(binding.type()))
          .append(") io.lithe.data.mapping.DtoMapperSupport.read(row, ")
          .append(quote(binding.column()))
          .append(", ")
          .append(typeLiteral(binding.type()))
          .append(", ")
          .append(quote(binding.name()))
          .append(");\n");
    }
    if (plan.kind() == io.lithe.data.mapping.DtoMapperProvider.Kind.BEAN) {
      source
          .append("    ")
          .append(typeName)
          .append(" instance;\n")
          .append("    try {\n")
          .append("      instance = new ")
          .append(typeName)
          .append("();\n")
          .append("    } catch (java.lang.Exception ex) {\n")
          .append("      throw new io.lithe.data.MappingException(\"DTO constructor failed for ")
          .append(escape(typeName))
          .append(": \" + ex.getMessage(), ex);\n")
          .append("    }\n");
      for (int i = 0; i < plan.bindings().size(); i++) {
        Binding binding = plan.bindings().get(i);
        if (binding.setter() == null) {
          source
              .append("    instance.")
              .append(binding.name())
              .append(" = v")
              .append(i)
              .append(";\n");
        } else {
          source
              .append("    try {\n")
              .append("      instance.")
              .append(binding.setter())
              .append("(v")
              .append(i)
              .append(");\n")
              .append("    } catch (java.lang.RuntimeException ex) {\n")
              .append("      throw ex;\n")
              .append("    } catch (java.lang.Exception ex) {\n")
              .append("      throw new io.lithe.data.MappingException(\"DTO setter failed for ")
              .append(escape(typeName))
              .append(": \" + ex.getMessage(), ex);\n")
              .append("    }\n");
        }
      }
      source.append("    return instance;\n");
    } else {
      source.append("    try {\n      return new ").append(typeName).append("(");
      for (int i = 0; i < plan.bindings().size(); i++) {
        if (i > 0) {
          source.append(", ");
        }
        source.append("v").append(i);
      }
      source
          .append(");\n")
          .append("    } catch (java.lang.Exception ex) {\n")
          .append("      throw new io.lithe.data.MappingException(\"DTO constructor failed for ")
          .append(escape(typeName))
          .append(": \" + ex.getMessage(), ex);\n")
          .append("    }\n");
    }
    source.append("  }\n}\n");

    try {
      var file = processingEnv.getFiler().createSourceFile(providerFqn, type);
      try (Writer writer = file.openWriter()) {
        writer.write(source.toString());
      }
      providers.add(providerFqn);
    } catch (IOException ex) {
      error("failed to generate DTO mapper: " + ex.getMessage(), type);
    }
  }

  private MappingPlan recordPlan(TypeElement type) {
    List<Binding> bindings = new ArrayList<>();
    for (RecordComponentElement component : type.getRecordComponents()) {
      String name = component.getSimpleName().toString();
      Column column = columnInfo(component, name);
      if (!validateType(component.asType(), name, component)) {
        return null;
      }
      bindings.add(new Binding(column.column(), component.asType(), name, null, null));
    }
    return new MappingPlan(
        io.lithe.data.mapping.DtoMapperProvider.Kind.RECORD, bindings, List.of());
  }

  private MappingPlan classPlan(TypeElement type) {
    List<ExecutableElement> constructors = ElementFilter.constructorsIn(type.getEnclosedElements());
    ExecutableElement noArg = null;
    for (ExecutableElement constructor : constructors) {
      if (constructor.getParameters().isEmpty()) {
        noArg = constructor;
        break;
      }
    }
    if (noArg != null) {
      if (noArg.getModifiers().contains(Modifier.PRIVATE)) {
        error(
            "@Dto bean no-arg constructor must not be private: " + type.getQualifiedName(), noArg);
        return null;
      }
      return beanPlan(type);
    }
    if (constructors.size() != 1) {
      error(
          "@Dto class must have a no-arg constructor or a single constructor: "
              + type.getQualifiedName(),
          type);
      return null;
    }
    ExecutableElement constructor = constructors.get(0);
    if (constructor.getModifiers().contains(Modifier.PRIVATE)) {
      error("@Dto constructor must not be private: " + type.getQualifiedName(), constructor);
      return null;
    }
    List<Binding> bindings = constructorBindings(constructor);
    if (bindings == null) {
      return null;
    }
    List<ClassLiteral> parameterTypes = new ArrayList<>();
    for (Binding binding : bindings) {
      parameterTypes.add(new ClassLiteral(typeLiteral(binding.type())));
    }
    return new MappingPlan(
        io.lithe.data.mapping.DtoMapperProvider.Kind.CONSTRUCTOR, bindings, parameterTypes);
  }

  private MappingPlan beanPlan(TypeElement type) {
    List<Binding> bindings = new ArrayList<>();
    for (VariableElement field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
      if (field.getModifiers().contains(Modifier.STATIC)
          || field.getModifiers().contains(Modifier.TRANSIENT)) {
        continue;
      }
      if (field.getModifiers().contains(Modifier.FINAL)) {
        error(
            "@Dto bean field must not be final: "
                + type.getQualifiedName()
                + "."
                + field.getSimpleName(),
            field);
        return null;
      }
      String name = field.getSimpleName().toString();
      Column column = columnInfo(field, name);
      if (!validateType(field.asType(), name, field)) {
        return null;
      }
      if (field.getModifiers().contains(Modifier.PRIVATE)) {
        ExecutableElement setter = findSetter(type, field);
        if (setter == null) {
          error(
              "@Dto bean private field has no setter: " + type.getQualifiedName() + "." + name,
              field);
          return null;
        }
        bindings.add(
            new Binding(
                column.column(), field.asType(), name, null, setter.getSimpleName().toString()));
      } else {
        bindings.add(new Binding(column.column(), field.asType(), name, null, null));
      }
    }
    if (bindings.isEmpty()) {
      error("@Dto bean has no persistent fields: " + type.getQualifiedName(), type);
      return null;
    }
    return new MappingPlan(io.lithe.data.mapping.DtoMapperProvider.Kind.BEAN, bindings, List.of());
  }

  private List<Binding> constructorBindings(ExecutableElement constructor) {
    List<Binding> bindings = new ArrayList<>();
    for (VariableElement parameter : constructor.getParameters()) {
      String name = parameter.getSimpleName().toString();
      Column column = columnInfo(parameter, name);
      if (!validateType(parameter.asType(), name, parameter)) {
        return null;
      }
      bindings.add(new Binding(column.column(), parameter.asType(), name, null, null));
    }
    return bindings;
  }

  private ExecutableElement findSetter(TypeElement type, VariableElement field) {
    String fieldName = field.getSimpleName().toString();
    String setterName = "set" + Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
    for (ExecutableElement method : ElementFilter.methodsIn(type.getEnclosedElements())) {
      if (method.getModifiers().contains(Modifier.STATIC)
          || method.getModifiers().contains(Modifier.PRIVATE)
          || method.getModifiers().contains(Modifier.ABSTRACT)
          || method.getParameters().size() != 1
          || !method.getSimpleName().contentEquals(setterName)) {
        continue;
      }
      if (processingEnv
          .getTypeUtils()
          .isSameType(method.getParameters().get(0).asType(), field.asType())) {
        return method;
      }
    }
    return null;
  }

  private Column columnInfo(Element element, String memberName) {
    DtoColumn annotation = element.getAnnotation(DtoColumn.class);
    if (annotation != null && !annotation.value().isBlank()) {
      return new Column(annotation.value());
    }
    return new Column(snake(memberName));
  }

  private boolean validateType(TypeMirror type, String name, Element origin) {
    if (supported(type)) {
      return true;
    }
    error("unsupported DTO field type " + type + " for " + name, origin);
    return false;
  }

  private boolean supported(TypeMirror type) {
    TypeKind kind = type.getKind();
    switch (kind) {
      case BYTE:
      case SHORT:
      case INT:
      case LONG:
      case FLOAT:
      case DOUBLE:
      case BOOLEAN:
        return true;
      case ARRAY:
        return type instanceof ArrayType array
            && array.getComponentType().getKind() == TypeKind.BYTE;
      case DECLARED:
        if (type instanceof DeclaredType declared
            && declared.asElement() instanceof TypeElement element) {
          if (element.getKind() == ElementKind.ENUM) {
            return true;
          }
          return SUPPORTED_TYPES.contains(element.getQualifiedName().toString());
        }
        return false;
      default:
        return false;
    }
  }

  private String castType(TypeMirror type) {
    return switch (type.getKind()) {
      case BYTE -> "java.lang.Byte";
      case SHORT -> "java.lang.Short";
      case INT -> "java.lang.Integer";
      case LONG -> "java.lang.Long";
      case FLOAT -> "java.lang.Float";
      case DOUBLE -> "java.lang.Double";
      case BOOLEAN -> "java.lang.Boolean";
      default -> type.toString();
    };
  }

  private String typeLiteral(TypeMirror type) {
    return type.toString() + ".class";
  }

  private void appendClassArray(StringBuilder source, List<ClassLiteral> types) {
    if (types.isEmpty()) {
      source.append("new java.lang.Class<?>[] {}");
      return;
    }
    source.append("new java.lang.Class<?>[] { ");
    for (int i = 0; i < types.size(); i++) {
      if (i > 0) {
        source.append(", ");
      }
      source.append(types.get(i).literal());
    }
    source.append(" }");
  }

  private void writeIndex() {
    if (providers.isEmpty()) {
      return;
    }
    try {
      var file =
          processingEnv
              .getFiler()
              .createResource(
                  StandardLocation.CLASS_OUTPUT, "", "META-INF/lithe/data/dto-mappers.index");
      try (Writer writer = file.openWriter()) {
        for (String provider : providers) {
          writer.write(provider);
          writer.write("\n");
        }
      }
    } catch (IOException ex) {
      processingEnv
          .getMessager()
          .printMessage(
              Diagnostic.Kind.ERROR, "failed to write DTO mapper index: " + ex.getMessage());
    }
  }

  private static String packageName(TypeElement type) {
    Element current = type;
    while (current != null && !(current instanceof PackageElement)) {
      current = current.getEnclosingElement();
    }
    return current instanceof PackageElement p ? p.getQualifiedName().toString() : "";
  }

  private static String flattenedName(TypeElement type) {
    String packageName = packageName(type);
    String fqn = type.getQualifiedName().toString();
    String relative = packageName.isEmpty() ? fqn : fqn.substring(packageName.length() + 1);
    return relative.replace('.', '_').replace('$', '_');
  }

  private static String snake(String name) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isUpperCase(c)) {
        if (i > 0 && out.charAt(out.length() - 1) != '_') {
          out.append('_');
        }
        out.append(Character.toLowerCase(c));
      } else {
        out.append(c);
      }
    }
    return out.toString();
  }

  private static String quote(String value) {
    return "\"" + escape(value) + "\"";
  }

  private static String escape(String value) {
    return value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r");
  }

  private void error(String message, Element element) {
    processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
  }

  private record Column(String column) {}

  private record Binding(
      String column, TypeMirror type, String name, VariableElement field, String setter) {}

  private record ClassLiteral(String literal) {}

  private record MappingPlan(
      io.lithe.data.mapping.DtoMapperProvider.Kind kind,
      List<Binding> bindings,
      List<ClassLiteral> constructorParameterTypes) {}
}
