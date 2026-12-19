package io.nova.aot.processor;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.Controller;
import io.nova.aot.Header;
import io.nova.aot.Inject;
import io.nova.aot.PathParam;
import io.nova.aot.PostConstruct;
import io.nova.aot.PreDestroy;
import io.nova.aot.QueryParam;
import io.nova.aot.Route;
import io.nova.validation.Valid;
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
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import javax.tools.StandardLocation;

/** Compile-time generator for bean definitions, controller routes and AOT indexes. */
@SupportedAnnotationTypes({
  "io.nova.aot.Component",
  "io.nova.aot.Controller",
  "io.nova.aot.Route",
  "io.nova.validation.Valid"
})
public final class AotProcessor extends AbstractProcessor {

  private final Set<String> beanProviders = new LinkedHashSet<>();
  private final Set<String> routeRegistrars = new LinkedHashSet<>();
  private final Set<String> processedTypes = new HashSet<>();
  private final Set<String> reflectionTypes = new LinkedHashSet<>();

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    for (Element element : roundEnv.getElementsAnnotatedWith(Component.class)) {
      if (element instanceof TypeElement type) {
        processType(type);
      }
    }
    for (Element element : roundEnv.getElementsAnnotatedWith(Controller.class)) {
      if (element instanceof TypeElement type) {
        processType(type);
      }
    }
    for (Element element : roundEnv.getElementsAnnotatedWith(Route.class)) {
      Element enclosing = element.getEnclosingElement();
      if (!(enclosing instanceof TypeElement owner)
          || owner.getAnnotation(Controller.class) == null) {
        error("@Route methods must be declared inside a @Controller class", element);
      }
    }
    if (roundEnv.processingOver()) {
      writeIndexResources();
    }
    return true;
  }

  private void processType(TypeElement type) {
    String fqn = type.getQualifiedName().toString();
    if (!processedTypes.add(fqn)) {
      return;
    }
    if (type.getKind() != ElementKind.CLASS && type.getKind() != ElementKind.RECORD) {
      error("@Component/@Controller can only be applied to classes or records", type);
      return;
    }
    if (type.getModifiers().contains(Modifier.ABSTRACT)) {
      error("AOT bean type must not be abstract: " + fqn, type);
      return;
    }
    if (type.getModifiers().contains(Modifier.PRIVATE)) {
      error("AOT bean type must not be private: " + fqn, type);
      return;
    }
    reflectionTypes.add(fqn);
    generateBeanDefinition(type);
    if (type.getAnnotation(Controller.class) != null) {
      generateRoutes(type);
    }
  }

  private void generateBeanDefinition(TypeElement type) {
    Component component = type.getAnnotation(Component.class);
    String beanName =
        component != null && !component.name().isBlank()
            ? component.name()
            : type.getQualifiedName().toString();
    List<String> qualifiers = component == null ? List.of() : List.of(component.qualifiers());
    String scope = component == null ? "SINGLETON" : component.scope().name();
    boolean lazy = component != null && component.lazy();
    int order = component == null ? 0 : component.order();
    List<String> dependsOn = component == null ? List.of() : List.of(component.dependsOn());

    List<ConstructorParam> params = constructorParameters(type);
    if (params == null) {
      return;
    }
    StringBuilder args = new StringBuilder();
    for (int i = 0; i < params.size(); i++) {
      if (i > 0) {
        args.append(", ");
      }
      String expression = resolveArgument(params.get(i), type);
      if (expression == null) {
        return;
      }
      args.append(expression);
    }

    String postConstruct = lifecycleMethod(type, PostConstruct.class);
    String preDestroy = lifecycleMethod(type, PreDestroy.class);
    String packageName = packageName(type);
    String generatedSimple = generatedSimpleName(type, "BeanDefinition");
    String generatedFqn = qualified(packageName, generatedSimple);
    String typeName = type.getQualifiedName().toString();

    StringBuilder source = new StringBuilder();
    if (!packageName.isEmpty()) {
      source.append("package ").append(packageName).append(";\n\n");
    }
    source
        .append("public final class ")
        .append(generatedSimple)
        .append(" implements io.nova.aot.AotBeanDefinitionProvider {\n")
        .append("  public ")
        .append(generatedSimple)
        .append("() {}\n")
        .append("  @Override\n")
        .append("  public io.nova.di.BeanDefinition<?> definition() {\n")
        .append("    return io.nova.di.BeanDefinition.builder(")
        .append(typeName)
        .append(".class)\n")
        .append("        .name(")
        .append(quote(beanName))
        .append(")\n")
        .append("        .scope(io.nova.di.Scope.")
        .append(scope)
        .append(")\n");
    for (String qualifier : qualifiers) {
      source.append("        .qualifier(").append(quote(qualifier)).append(")\n");
    }
    if (lazy) {
      source.append("        .lazy(true)\n");
    }
    if (order != 0) {
      source.append("        .order(").append(order).append(")\n");
    }
    for (String dependency : dependsOn) {
      source.append("        .dependsOn(").append(quote(dependency)).append(")\n");
    }
    source
        .append("        .creator(factory -> new ")
        .append(typeName)
        .append("(")
        .append(args)
        .append("))\n");
    if (postConstruct != null) {
      source.append("        .init(bean -> bean.").append(postConstruct).append("())\n");
    }
    if (preDestroy != null) {
      source.append("        .destroy(bean -> bean.").append(preDestroy).append("())\n");
    }
    source.append("        .build();\n  }\n}\n");

    writeSource(generatedFqn, type, source.toString());
    beanProviders.add(generatedFqn);
  }

  private List<ConstructorParam> constructorParameters(TypeElement type) {
    if (type.getKind() == ElementKind.RECORD) {
      List<ConstructorParam> params = new ArrayList<>();
      for (RecordComponentElement component : type.getRecordComponents()) {
        params.add(
            new ConstructorParam(component.getSimpleName().toString(), component.asType(), null));
      }
      return params;
    }
    List<ExecutableElement> constructors = ElementFilter.constructorsIn(type.getEnclosedElements());
    ExecutableElement selected = null;
    if (constructors.size() == 1) {
      selected = constructors.get(0);
    } else {
      for (ExecutableElement constructor : constructors) {
        if (constructor.getAnnotation(Inject.class) != null) {
          if (selected != null) {
            error("multiple @Inject constructors on " + type.getQualifiedName(), type);
            return null;
          }
          selected = constructor;
        }
      }
    }
    if (selected == null) {
      error(
          type.getQualifiedName()
              + " must have a single constructor or one constructor annotated @Inject",
          type);
      return null;
    }
    if (selected.getModifiers().contains(Modifier.PRIVATE)) {
      error("AOT bean constructor must not be private: " + type.getQualifiedName(), type);
      return null;
    }
    List<ConstructorParam> params = new ArrayList<>();
    for (VariableElement parameter : selected.getParameters()) {
      io.nova.di.Qualifier qualifier = parameter.getAnnotation(io.nova.di.Qualifier.class);
      params.add(
          new ConstructorParam(
              parameter.getSimpleName().toString(),
              parameter.asType(),
              qualifier == null ? null : qualifier.value()));
    }
    return params;
  }

  private String resolveArgument(ConstructorParam param, TypeElement owner) {
    TypeMirror type = param.type();
    if (type.getKind().isPrimitive()
        || type.getKind() == TypeKind.ARRAY
        || type.getKind() == TypeKind.TYPEVAR
        || type.getKind() == TypeKind.WILDCARD) {
      error("unsupported constructor parameter type for AOT generation: " + type, owner);
      return null;
    }
    String typeName = type.toString();
    if (param.qualifier() != null) {
      if (typeName.contains("<")) {
        error("qualified generic constructor injection is not supported by AOT: " + type, owner);
        return null;
      }
      return "factory.getBean(" + typeName + ".class, " + quote(param.qualifier()) + ")";
    }
    if (type.getKind() == TypeKind.DECLARED) {
      DeclaredType declared = (DeclaredType) type;
      if (!declared.getTypeArguments().isEmpty()) {
        if (typeName.contains("?")) {
          error("wildcard generic injection is not supported by AOT: " + type, owner);
          return null;
        }
        return "factory.getBean(new io.nova.di.TypeRef<" + typeName + ">() {})";
      }
      return "factory.getBean(" + typeName + ".class)";
    }
    error("unsupported constructor parameter type for AOT generation: " + type, owner);
    return null;
  }

  private String lifecycleMethod(
      TypeElement type, Class<? extends java.lang.annotation.Annotation> annotation) {
    List<String> found = new ArrayList<>();
    for (ExecutableElement method : ElementFilter.methodsIn(type.getEnclosedElements())) {
      if (method.getAnnotation(annotation) == null) {
        continue;
      }
      if (method.getModifiers().contains(Modifier.PRIVATE)
          || method.getModifiers().contains(Modifier.STATIC)
          || !method.getParameters().isEmpty()
          || method.getReturnType().getKind() != TypeKind.VOID) {
        error(
            "@"
                + annotation.getSimpleName()
                + " method must be non-private, non-static, no-arg and void",
            method);
        return null;
      }
      found.add(method.getSimpleName().toString());
    }
    if (found.size() > 1) {
      error(
          "multiple @"
              + annotation.getSimpleName()
              + " methods found on "
              + type.getQualifiedName(),
          type);
      return null;
    }
    return found.isEmpty() ? null : found.get(0);
  }

  private void generateRoutes(TypeElement controller) {
    Controller controllerAnnotation = controller.getAnnotation(Controller.class);
    String basePath = controllerAnnotation == null ? "" : controllerAnnotation.value();
    if (!basePath.isEmpty() && !basePath.startsWith("/")) {
      error("@Controller path must start with '/': " + basePath, controller);
      return;
    }
    List<ExecutableElement> routeMethods = new ArrayList<>();
    for (ExecutableElement method : ElementFilter.methodsIn(controller.getEnclosedElements())) {
      if (method.getAnnotation(Route.class) != null) {
        routeMethods.add(method);
      }
    }
    if (routeMethods.isEmpty()) {
      return;
    }
    String packageName = packageName(controller);
    String generatedSimple = generatedSimpleName(controller, "Routes");
    String generatedFqn = qualified(packageName, generatedSimple);
    String controllerType = controller.getQualifiedName().toString();

    StringBuilder source = new StringBuilder();
    if (!packageName.isEmpty()) {
      source.append("package ").append(packageName).append(";\n\n");
    }
    source
        .append("public final class ")
        .append(generatedSimple)
        .append(" implements io.nova.aot.AotRouteRegistrar {\n")
        .append("  public ")
        .append(generatedSimple)
        .append("() {}\n")
        .append("  @Override\n")
        .append(
            "  public void register(java.util.function.BiConsumer<io.nova.router.RouteDefinition, io.nova.web.Handler> registrar, io.nova.di.BeanFactory beanFactory) {\n");

    int routeIndex = 0;
    for (ExecutableElement method : routeMethods) {
      if (method.getModifiers().contains(Modifier.PRIVATE)
          || method.getModifiers().contains(Modifier.STATIC)) {
        error("@Route method must be non-private and non-static", method);
        continue;
      }
      Route route = method.getAnnotation(Route.class);
      String routePath = combinePaths(basePath, route.path(), controller);
      if (routePath == null) {
        continue;
      }
      String routeId = controllerType + "#" + method.getSimpleName() + "#" + (routeIndex++);
      StringBuilder callArgs = new StringBuilder();
      StringBuilder validations = new StringBuilder();
      List<? extends VariableElement> parameters = method.getParameters();
      boolean bindingFailed = false;
      for (int i = 0; i < parameters.size(); i++) {
        String arg = bindRouteParameter(parameters.get(i), method);
        if (arg == null) {
          bindingFailed = true;
          break;
        }
        String argument = arg;
        if (parameters.get(i).getAnnotation(Valid.class) != null) {
          String parameterType = parameters.get(i).asType().toString();
          String variable = "validatedArg" + i;
          validations
              .append("          ")
              .append(parameterType)
              .append(" ")
              .append(variable)
              .append(" = ")
              .append(arg)
              .append(";\n");
          validations
              .append("          ")
              .append(validatorName(parameters.get(i).asType()))
              .append(".validate(")
              .append(variable)
              .append(");\n");
          argument = variable;
        }
        if (i > 0) {
          callArgs.append(", ");
        }
        callArgs.append(argument);
      }
      if (bindingFailed) {
        continue;
      }
      String returnType = method.getReturnType().toString();
      boolean isVoid = method.getReturnType().getKind() == TypeKind.VOID;
      addReflectionType(method.getReturnType());
      String call = "controller." + method.getSimpleName() + "(" + callArgs + ")";
      source
          .append("    registrar.accept(\n")
          .append("        new io.nova.router.RouteDefinition(\n")
          .append("            io.nova.common.HttpMethod.")
          .append(route.method().name())
          .append(",\n")
          .append("            ")
          .append(quote(routePath))
          .append(",\n")
          .append("            ")
          .append(quote(routeId))
          .append("),\n")
          .append("        (request, response) -> {\n")
          .append("          ")
          .append(controllerType)
          .append(" controller =\n")
          .append("              (")
          .append(controllerType)
          .append(") beanFactory.getBean(")
          .append(controllerType)
          .append(".class);\n");
      source.append(validations);
      if (isVoid) {
        source.append("          ").append(call).append(";\n");
      } else {
        source
            .append("          ")
            .append(returnType)
            .append(" result = ")
            .append(call)
            .append(";\n")
            .append("          response.json(result);\n");
      }
      source.append("        });\n");
    }
    source.append("  }\n}\n");

    writeSource(generatedFqn, controller, source.toString());
    routeRegistrars.add(generatedFqn);
  }

  private String bindRouteParameter(VariableElement parameter, ExecutableElement method) {
    PathParam pathParam = parameter.getAnnotation(PathParam.class);
    QueryParam queryParam = parameter.getAnnotation(QueryParam.class);
    Header header = parameter.getAnnotation(Header.class);
    Body body = parameter.getAnnotation(Body.class);
    int annotations =
        (pathParam != null ? 1 : 0)
            + (queryParam != null ? 1 : 0)
            + (header != null ? 1 : 0)
            + (body != null ? 1 : 0);
    if (annotations > 1) {
      error("route parameter must have at most one binding annotation", parameter);
      return null;
    }
    TypeMirror type = parameter.asType();
    String typeName = type.toString();
    if (annotations == 0) {
      if (typeName.equals("io.nova.web.RequestContext")) {
        return "request";
      }
      if (typeName.equals("io.nova.web.ResponseContext")) {
        return "response";
      }
      error(
          "route parameter requires @PathParam, @QueryParam, @Header, @Body or web context type",
          parameter);
      return null;
    }
    if (body != null) {
      if (type.getKind() != TypeKind.DECLARED) {
        error("@Body parameter must be a declared type", parameter);
        return null;
      }
      addReflectionType(type);
      DeclaredType declared = (DeclaredType) type;
      if (declared.getTypeArguments().isEmpty()) {
        return "request.jsonBody(" + typeName + ".class)";
      }
      if (typeName.contains("?")) {
        error("wildcard @Body type is not supported", parameter);
        return null;
      }
      return "request.jsonBody(new io.nova.json.TypeRef<" + typeName + ">() {})";
    }
    String name;
    String rawExpression;
    if (pathParam != null) {
      name = pathParam.value();
      rawExpression = "request.pathParam(" + quote(name) + ")";
    } else if (queryParam != null) {
      name = queryParam.value();
      rawExpression = "request.queryParam(" + quote(name) + ")";
    } else {
      name = header.value();
      rawExpression = "request.header(" + quote(name) + ")";
    }
    return convertBoundValue(typeName, rawExpression, name, parameter);
  }

  private String convertBoundValue(
      String typeName, String rawExpression, String name, VariableElement parameter) {
    return switch (typeName) {
      case "java.lang.String" ->
          "io.nova.aot.AotBindings.require(" + rawExpression + ", " + quote(name) + ")";
      case "int", "java.lang.Integer" ->
          "io.nova.aot.AotBindings.toInt(" + rawExpression + ", " + quote(name) + ")";
      case "long", "java.lang.Long" ->
          "io.nova.aot.AotBindings.toLong(" + rawExpression + ", " + quote(name) + ")";
      case "double", "java.lang.Double" ->
          "io.nova.aot.AotBindings.toDouble(" + rawExpression + ", " + quote(name) + ")";
      case "boolean", "java.lang.Boolean" ->
          "io.nova.aot.AotBindings.toBoolean(" + rawExpression + ", " + quote(name) + ")";
      default -> {
        error("unsupported route parameter type: " + typeName, parameter);
        yield null;
      }
    };
  }

  private String validatorName(javax.lang.model.type.TypeMirror type) {
    if (type instanceof javax.lang.model.type.DeclaredType declared
        && declared.asElement() instanceof TypeElement element) {
      String packageName =
          processingEnv.getElementUtils().getPackageOf(element).getQualifiedName().toString();
      String simpleName = element.getSimpleName().toString();
      return (packageName.isEmpty() ? "" : packageName + ".") + simpleName + "Validator";
    }
    return type.toString() + "Validator";
  }

  private String combinePaths(String base, String path, TypeElement controller) {
    if (path != null && !path.isEmpty() && !path.startsWith("/")) {
      error("@Route path must start with '/': " + path, controller);
      return null;
    }
    if (base.isEmpty() && (path == null || path.isEmpty())) {
      return "/";
    }
    if (base.isEmpty()) {
      return path;
    }
    if (path == null || path.isEmpty()) {
      return base;
    }
    String left = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    return left + path;
  }

  private void writeSource(String fqn, Element origin, String content) {
    try {
      var file = processingEnv.getFiler().createSourceFile(fqn, origin);
      try (Writer writer = file.openWriter()) {
        writer.write(content);
      }
    } catch (IOException ex) {
      error("failed to generate " + fqn + ": " + ex.getMessage(), origin);
    }
  }

  private void addReflectionType(TypeMirror type) {
    if (type instanceof DeclaredType declared
        && declared.asElement() instanceof TypeElement element) {
      String name = element.getQualifiedName().toString();
      if (!name.startsWith("java.") && !name.startsWith("javax.") && !name.startsWith("io.nova.")) {
        reflectionTypes.add(name);
      }
    }
  }

  private void writeIndexResources() {
    writeIndex("META-INF/nova/aot/beans.index", beanProviders);
    writeIndex("META-INF/nova/aot/routes.index", routeRegistrars);
    writeNativeImageMetadata();
  }

  private void writeNativeImageMetadata() {
    if (reflectionTypes.isEmpty()) {
      return;
    }
    StringBuilder json = new StringBuilder("[\n");
    int index = 0;
    for (String type : reflectionTypes) {
      json.append("  {\"name\":\"")
          .append(type)
          .append("\",\"allDeclaredConstructors\":true,\"allDeclaredMethods\":true}");
      if (++index < reflectionTypes.size()) {
        json.append(",");
      }
      json.append("\n");
    }
    json.append("]\n");
    try {
      var file =
          processingEnv
              .getFiler()
              .createResource(
                  StandardLocation.CLASS_OUTPUT,
                  "",
                  "META-INF/native-image/io.nova/nova-aot/reflect-config.json");
      try (Writer writer = file.openWriter()) {
        writer.write(json.toString());
      }
    } catch (IOException ex) {
      processingEnv
          .getMessager()
          .printMessage(
              Diagnostic.Kind.ERROR, "failed to write reflect-config.json: " + ex.getMessage());
    }
  }

  private void writeIndex(String resource, Set<String> entries) {
    if (entries.isEmpty()) {
      return;
    }
    try {
      var file =
          processingEnv.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", resource);
      try (Writer writer = file.openWriter()) {
        for (String entry : entries) {
          writer.write(entry);
          writer.write("\n");
        }
      }
    } catch (IOException ex) {
      processingEnv
          .getMessager()
          .printMessage(
              Diagnostic.Kind.ERROR, "failed to write " + resource + ": " + ex.getMessage());
    }
  }

  private void error(String message, Element element) {
    processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
  }

  private static String packageName(TypeElement type) {
    PackageElement pkg = null;
    Element current = type;
    while (current != null && !(current instanceof PackageElement)) {
      current = current.getEnclosingElement();
    }
    if (current instanceof PackageElement p) {
      pkg = p;
    }
    return pkg == null ? "" : pkg.getQualifiedName().toString();
  }

  private static String generatedSimpleName(TypeElement type, String suffix) {
    String packageName = packageName(type);
    String fqn = type.getQualifiedName().toString();
    String simple = packageName.isEmpty() ? fqn : fqn.substring(packageName.length() + 1);
    return simple.replace('.', '_').replace('$', '_') + "_Nova" + suffix;
  }

  private static String qualified(String packageName, String simple) {
    return packageName.isEmpty() ? simple : packageName + "." + simple;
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
        default -> builder.append(ch);
      }
    }
    builder.append('"');
    return builder.toString();
  }

  private record ConstructorParam(String name, TypeMirror type, String qualifier) {}
}
