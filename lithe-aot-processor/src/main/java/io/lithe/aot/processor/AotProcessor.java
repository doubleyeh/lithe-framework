package io.lithe.aot.processor;

import io.lithe.aot.Autowired;
import io.lithe.aot.Component;
import io.lithe.aot.DeleteMapping;
import io.lithe.aot.GetMapping;
import io.lithe.aot.PatchMapping;
import io.lithe.aot.PathVariable;
import io.lithe.aot.PostConstruct;
import io.lithe.aot.PostMapping;
import io.lithe.aot.PreDestroy;
import io.lithe.aot.PutMapping;
import io.lithe.aot.Repository;
import io.lithe.aot.RequestBody;
import io.lithe.aot.RequestHeader;
import io.lithe.aot.RequestMapping;
import io.lithe.aot.RequestParam;
import io.lithe.aot.RestController;
import io.lithe.aot.Service;
import io.lithe.data.Transactional;
import io.lithe.validation.Valid;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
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

/** Compile-time generator for bean definitions, controller routes and AOT indexes. */
@SupportedAnnotationTypes({
  "io.lithe.aot.Component",
  "io.lithe.aot.Service",
  "io.lithe.aot.Repository",
  "io.lithe.aot.RestController",
  "io.lithe.aot.RequestMapping",
  "io.lithe.aot.GetMapping",
  "io.lithe.aot.PostMapping",
  "io.lithe.aot.PutMapping",
  "io.lithe.aot.PatchMapping",
  "io.lithe.aot.DeleteMapping",
  "io.lithe.validation.Valid",
  "io.lithe.data.Transactional"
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
      if (element instanceof TypeElement type) processType(type);
    }
    for (Element element : roundEnv.getElementsAnnotatedWith(Service.class)) {
      if (element instanceof TypeElement type) processType(type);
    }
    for (Element element : roundEnv.getElementsAnnotatedWith(Repository.class)) {
      if (element instanceof TypeElement type) processType(type);
    }
    for (Element element : roundEnv.getElementsAnnotatedWith(RestController.class)) {
      if (element instanceof TypeElement type) processType(type);
    }
    for (Class<? extends java.lang.annotation.Annotation> mapping :
        List.of(
            RequestMapping.class,
            GetMapping.class,
            PostMapping.class,
            PutMapping.class,
            PatchMapping.class,
            DeleteMapping.class)) {
      for (Element element : roundEnv.getElementsAnnotatedWith(mapping)) {
        if (element.getEnclosingElement() instanceof TypeElement owner
            && owner.getAnnotation(RestController.class) == null) {
          error("mapping methods must be declared inside a @RestController class", element);
        }
      }
    }
    for (Element element : roundEnv.getElementsAnnotatedWith(Transactional.class)) {
      Element owner = element instanceof TypeElement ? element : element.getEnclosingElement();
      if (owner instanceof TypeElement type && beanAttrs(type) == null) {
        error(
            "@Transactional requires a @Component/@Service/@Repository/@RestController bean class",
            element);
      }
    }
    if (roundEnv.processingOver()) {
      writeIndexResources();
    }
    return true;
  }

  /** Unified view over the Spring-Boot-style bean stereotype annotations. */
  private record BeanAttrs(
      String name,
      List<String> qualifiers,
      String scope,
      boolean lazy,
      int order,
      List<String> dependsOn) {}

  private static BeanAttrs beanAttrs(TypeElement type) {
    Component component = type.getAnnotation(Component.class);
    if (component != null) {
      return new BeanAttrs(
          component.name(),
          List.of(component.qualifiers()),
          component.scope().name(),
          component.lazy(),
          component.order(),
          List.of(component.dependsOn()));
    }
    Service service = type.getAnnotation(Service.class);
    if (service != null) {
      return new BeanAttrs(
          service.name(),
          List.of(service.qualifiers()),
          service.scope().name(),
          service.lazy(),
          service.order(),
          List.of(service.dependsOn()));
    }
    Repository repository = type.getAnnotation(Repository.class);
    if (repository != null) {
      return new BeanAttrs(
          repository.name(),
          List.of(repository.qualifiers()),
          repository.scope().name(),
          repository.lazy(),
          repository.order(),
          List.of(repository.dependsOn()));
    }
    RestController rest = type.getAnnotation(RestController.class);
    if (rest != null) {
      return new BeanAttrs(
          rest.name(),
          List.of(rest.qualifiers()),
          rest.scope().name(),
          rest.lazy(),
          rest.order(),
          List.of(rest.dependsOn()));
    }
    return null;
  }

  private void processType(TypeElement type) {
    String fqn = type.getQualifiedName().toString();
    if (!processedTypes.add(fqn)) {
      return;
    }
    if (type.getKind() != ElementKind.CLASS && type.getKind() != ElementKind.RECORD) {
      error("AOT bean annotations can only be applied to classes or records", type);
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
    if (type.getAnnotation(RestController.class) != null) {
      generateRoutes(type);
    }
  }

  private void generateBeanDefinition(TypeElement type) {
    BeanAttrs attrs = beanAttrs(type);
    String beanName =
        attrs != null && !attrs.name().isBlank()
            ? attrs.name()
            : type.getQualifiedName().toString();
    List<String> qualifiers = attrs == null ? List.of() : attrs.qualifiers();
    String scope = attrs == null ? "SINGLETON" : attrs.scope();
    boolean lazy = attrs != null && attrs.lazy();
    int order = attrs == null ? 0 : attrs.order();
    List<String> dependsOn = attrs == null ? List.of() : attrs.dependsOn();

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
    List<TxMethod> txMethods = transactionalMethods(type);
    if (txMethods == null) {
      return;
    }
    String proxySimple = null;
    String txDataSource = "";
    if (!txMethods.isEmpty()) {
      for (TxMethod txMethod : txMethods) {
        String dataSource = txMethod.config().dataSource();
        if (!dataSource.isEmpty()) {
          if (txDataSource.isEmpty()) {
            txDataSource = dataSource;
          } else if (!txDataSource.equals(dataSource)) {
            error(
                "@Transactional dataSource must be consistent within one bean: "
                    + txDataSource
                    + " vs "
                    + dataSource,
                type);
            return;
          }
        }
      }
      proxySimple = generatedSimpleName(type, "TxProxy");
      if (!generateTransactionProxy(type, packageName, proxySimple, params, txMethods)) {
        return;
      }
    }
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
        .append(" implements io.lithe.aot.AotBeanDefinitionProvider {\n")
        .append("  public ")
        .append(generatedSimple)
        .append("() {}\n")
        .append("  @Override\n")
        .append("  public io.lithe.di.BeanDefinition<?> definition() {\n")
        .append("    return io.lithe.di.BeanDefinition.builder(")
        .append(typeName)
        .append(".class)\n")
        .append("        .name(")
        .append(quote(beanName))
        .append(")\n")
        .append("        .scope(io.lithe.di.Scope.")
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
    if (proxySimple != null) {
      source
          .append("        .creator(factory -> new ")
          .append(proxySimple)
          .append("(factory.getBean(io.lithe.data.DataAccess.class");
      if (!txDataSource.isEmpty()) {
        source.append(", ").append(quote(txDataSource));
      }
      source.append(")");
      if (!args.isEmpty()) {
        source.append(", ").append(args);
      }
      source.append("))\n");
    } else {
      source
          .append("        .creator(factory -> new ")
          .append(typeName)
          .append("(")
          .append(args)
          .append("))\n");
    }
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

  private List<TxMethod> transactionalMethods(TypeElement type) {
    AnnotationMirror typeMirror = findAnnotation(type, Transactional.class.getName());
    List<TxMethod> methods = new ArrayList<>();
    boolean failed = false;
    for (ExecutableElement method : ElementFilter.methodsIn(type.getEnclosedElements())) {
      AnnotationMirror methodMirror = findAnnotation(method, Transactional.class.getName());
      AnnotationMirror effective = methodMirror != null ? methodMirror : typeMirror;
      if (effective == null) {
        continue;
      }
      Set<Modifier> modifiers = method.getModifiers();
      if (modifiers.contains(Modifier.STATIC)) {
        if (methodMirror != null) {
          error("@Transactional cannot be applied to a static method", method);
          failed = true;
        }
        continue;
      }
      if (modifiers.contains(Modifier.PRIVATE)) {
        if (methodMirror != null) {
          error("@Transactional cannot be applied to a private method", method);
          failed = true;
        }
        continue;
      }
      if (modifiers.contains(Modifier.FINAL) || modifiers.contains(Modifier.NATIVE)) {
        error(
            "@Transactional method must not be final or native: " + method.getSimpleName(), method);
        failed = true;
        continue;
      }
      TxConfig config = transactionConfig(effective);
      if (config == null) {
        failed = true;
        continue;
      }
      methods.add(new TxMethod(method, config));
    }
    if (failed) {
      return null;
    }
    if (!methods.isEmpty() || typeMirror != null) {
      if (type.getModifiers().contains(Modifier.FINAL)) {
        error("@Transactional requires a non-final bean class: " + type.getQualifiedName(), type);
        return null;
      }
    }
    return methods;
  }

  private TxConfig transactionConfig(AnnotationMirror mirror) {
    Map<String, AnnotationValue> values = new LinkedHashMap<>();
    for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry :
        processingEnv.getElementUtils().getElementValuesWithDefaults(mirror).entrySet()) {
      values.put(entry.getKey().getSimpleName().toString(), entry.getValue());
    }
    String propagation = enumValue(values.get("propagation"), "REQUIRED");
    String isolation = enumValue(values.get("isolation"), "DEFAULT");
    boolean readOnly = booleanValue(values.get("readOnly"), false);
    long timeoutMillis = longValue(values.get("timeoutMillis"), -1L);
    if (timeoutMillis == 0 || timeoutMillis < -1) {
      error("timeoutMillis must be positive or -1", mirror.getAnnotationType().asElement());
      return null;
    }
    List<String> rollbackFor = classValues(values.get("rollbackFor"));
    List<String> noRollbackFor = classValues(values.get("noRollbackFor"));
    String dataSource = stringValue(values.get("dataSource"), "");
    return new TxConfig(
        propagation, isolation, readOnly, timeoutMillis, rollbackFor, noRollbackFor, dataSource);
  }

  private static String enumValue(AnnotationValue value, String fallback) {
    if (value == null) {
      return fallback;
    }
    Object raw = value.getValue();
    if (raw instanceof VariableElement element) {
      return element.getSimpleName().toString();
    }
    return raw == null ? fallback : raw.toString();
  }

  private static boolean booleanValue(AnnotationValue value, boolean fallback) {
    if (value == null || !(value.getValue() instanceof Boolean result)) {
      return fallback;
    }
    return result;
  }

  private static long longValue(AnnotationValue value, long fallback) {
    if (value == null || !(value.getValue() instanceof Number number)) {
      return fallback;
    }
    return number.longValue();
  }

  private static String stringValue(AnnotationValue value, String fallback) {
    if (value == null || !(value.getValue() instanceof String result)) {
      return fallback;
    }
    return result;
  }

  private List<String> classValues(AnnotationValue value) {
    if (value == null || !(value.getValue() instanceof List<?> list)) {
      return List.of();
    }
    List<String> result = new ArrayList<>();
    for (Object item : list) {
      if (!(item instanceof AnnotationValue entry)) {
        continue;
      }
      if (!(entry.getValue() instanceof TypeMirror type)) {
        continue;
      }
      if (type instanceof DeclaredType declared
          && declared.asElement() instanceof TypeElement element) {
        result.add(element.getQualifiedName().toString());
      } else {
        result.add(type.toString());
      }
    }
    return result;
  }

  private static AnnotationMirror findAnnotation(Element element, String annotationName) {
    for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
      if (mirror.getAnnotationType().toString().equals(annotationName)) {
        return mirror;
      }
    }
    return null;
  }

  private boolean generateTransactionProxy(
      TypeElement type,
      String packageName,
      String proxySimple,
      List<ConstructorParam> params,
      List<TxMethod> txMethods) {
    String generatedFqn = qualified(packageName, proxySimple);
    String typeName = type.getQualifiedName().toString();
    StringBuilder source = new StringBuilder();
    if (!packageName.isEmpty()) {
      source.append("package ").append(packageName).append(";\n\n");
    }
    source
        .append("public class ")
        .append(proxySimple)
        .append(" extends ")
        .append(typeName)
        .append(" {\n")
        .append("  private final io.lithe.data.DataAccess litheTxDataAccess;\n\n")
        .append("  public ")
        .append(proxySimple)
        .append("(io.lithe.data.DataAccess litheTxDataAccess");
    for (int i = 0; i < params.size(); i++) {
      source.append(", ").append(params.get(i).type()).append(" arg").append(i);
    }
    source.append(") {\n    super(");
    for (int i = 0; i < params.size(); i++) {
      if (i > 0) {
        source.append(", ");
      }
      source.append("arg").append(i);
    }
    source.append(");\n    this.litheTxDataAccess = litheTxDataAccess;\n  }\n");
    for (TxMethod txMethod : txMethods) {
      appendTransactionalMethod(source, txMethod);
    }
    source.append("}\n");
    writeSource(generatedFqn, type, source.toString());
    return true;
  }

  private void appendTransactionalMethod(StringBuilder source, TxMethod txMethod) {
    ExecutableElement method = txMethod.method();
    Set<Modifier> modifiers = method.getModifiers();
    source.append("\n  @Override\n  ");
    if (modifiers.contains(Modifier.PUBLIC)) {
      source.append("public ");
    } else if (modifiers.contains(Modifier.PROTECTED)) {
      source.append("protected ");
    }
    if (modifiers.contains(Modifier.SYNCHRONIZED)) {
      source.append("synchronized ");
    }
    if (!method.getTypeParameters().isEmpty()) {
      source.append("<");
      for (int i = 0; i < method.getTypeParameters().size(); i++) {
        if (i > 0) {
          source.append(", ");
        }
        source.append(method.getTypeParameters().get(i).toString());
      }
      source.append("> ");
    }
    source.append(method.getReturnType()).append(" ").append(method.getSimpleName()).append("(");
    List<String> argNames = new ArrayList<>();
    List<? extends VariableElement> parameters = method.getParameters();
    for (int i = 0; i < parameters.size(); i++) {
      if (i > 0) {
        source.append(", ");
      }
      VariableElement parameter = parameters.get(i);
      String typeName;
      if (method.isVarArgs() && i == parameters.size() - 1) {
        if (parameter.asType() instanceof ArrayType array) {
          typeName = array.getComponentType().toString() + "...";
        } else {
          typeName = parameter.asType().toString();
        }
      } else {
        typeName = parameter.asType().toString();
      }
      String name = parameter.getSimpleName().toString();
      argNames.add(name);
      source.append(typeName).append(" ").append(name);
    }
    source.append(")");
    if (!method.getThrownTypes().isEmpty()) {
      source.append(" throws ");
      for (int i = 0; i < method.getThrownTypes().size(); i++) {
        if (i > 0) {
          source.append(", ");
        }
        source.append(method.getThrownTypes().get(i).toString());
      }
    }
    source.append(" {\n");
    String definition = transactionDefinition(txMethod.config());
    String rollbackFor = classArray(txMethod.config().rollbackFor());
    String noRollbackFor = classArray(txMethod.config().noRollbackFor());
    String callArgs = String.join(", ", argNames);
    if (method.getReturnType().getKind() == TypeKind.VOID) {
      source
          .append("    io.lithe.data.TransactionSupport.execute(\n")
          .append("        this.litheTxDataAccess,\n")
          .append("        ")
          .append(definition)
          .append(",\n")
          .append("        ")
          .append(rollbackFor)
          .append(",\n")
          .append("        ")
          .append(noRollbackFor)
          .append(",\n")
          .append("        () -> {\n")
          .append("          super.")
          .append(method.getSimpleName())
          .append("(")
          .append(callArgs)
          .append(");\n")
          .append("          return null;\n")
          .append("        });\n")
          .append("  }\n");
    } else {
      source
          .append("    return io.lithe.data.TransactionSupport.execute(\n")
          .append("        this.litheTxDataAccess,\n")
          .append("        ")
          .append(definition)
          .append(",\n")
          .append("        ")
          .append(rollbackFor)
          .append(",\n")
          .append("        ")
          .append(noRollbackFor)
          .append(",\n")
          .append("        () -> super.")
          .append(method.getSimpleName())
          .append("(")
          .append(callArgs)
          .append("));\n")
          .append("  }\n");
    }
  }

  private static String transactionDefinition(TxConfig config) {
    StringBuilder text = new StringBuilder("io.lithe.data.TransactionDefinition.builder()");
    text.append(".propagation(io.lithe.data.TransactionPropagation.")
        .append(config.propagation())
        .append(")");
    text.append(".isolation(io.lithe.data.TransactionIsolation.")
        .append(config.isolation())
        .append(")");
    text.append(".readOnly(").append(config.readOnly()).append(")");
    if (config.timeoutMillis() > 0) {
      text.append(".timeout(java.time.Duration.ofMillis(")
          .append(config.timeoutMillis())
          .append("))");
    }
    return text.append(".build()").toString();
  }

  private static String classArray(List<String> classNames) {
    if (classNames.isEmpty()) {
      return "new Class<?>[] {}";
    }
    StringBuilder text = new StringBuilder("new Class<?>[] { ");
    for (int i = 0; i < classNames.size(); i++) {
      if (i > 0) {
        text.append(", ");
      }
      text.append(classNames.get(i)).append(".class");
    }
    return text.append(" }").toString();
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
        if (constructor.getAnnotation(Autowired.class) != null) {
          if (selected != null) {
            error("multiple @Autowired constructors on " + type.getQualifiedName(), type);
            return null;
          }
          selected = constructor;
        }
      }
    }
    if (selected == null) {
      error(
          type.getQualifiedName()
              + " must have a single constructor or one constructor annotated @Autowired",
          type);
      return null;
    }
    if (selected.getModifiers().contains(Modifier.PRIVATE)) {
      error("AOT bean constructor must not be private: " + type.getQualifiedName(), type);
      return null;
    }
    List<ConstructorParam> params = new ArrayList<>();
    for (VariableElement parameter : selected.getParameters()) {
      io.lithe.di.Qualifier qualifier = parameter.getAnnotation(io.lithe.di.Qualifier.class);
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
        return "factory.getBean(new io.lithe.di.TypeRef<" + typeName + ">() {})";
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

  private record RouteMapping(io.lithe.common.HttpMethod method, String path) {}

  private static RouteMapping methodMapping(ExecutableElement method) {
    GetMapping get = method.getAnnotation(GetMapping.class);
    if (get != null) return new RouteMapping(io.lithe.common.HttpMethod.GET, get.value());
    PostMapping post = method.getAnnotation(PostMapping.class);
    if (post != null) return new RouteMapping(io.lithe.common.HttpMethod.POST, post.value());
    PutMapping put = method.getAnnotation(PutMapping.class);
    if (put != null) return new RouteMapping(io.lithe.common.HttpMethod.PUT, put.value());
    PatchMapping patch = method.getAnnotation(PatchMapping.class);
    if (patch != null) return new RouteMapping(io.lithe.common.HttpMethod.PATCH, patch.value());
    DeleteMapping delete = method.getAnnotation(DeleteMapping.class);
    if (delete != null) return new RouteMapping(io.lithe.common.HttpMethod.DELETE, delete.value());
    RequestMapping request = method.getAnnotation(RequestMapping.class);
    if (request != null) return new RouteMapping(request.method(), request.value());
    return null;
  }

  private void generateRoutes(TypeElement controller) {
    RestController rest = controller.getAnnotation(RestController.class);
    RequestMapping classMapping = controller.getAnnotation(RequestMapping.class);
    String restPath = rest == null ? "" : rest.value();
    String basePath =
        !restPath.isEmpty() ? restPath : (classMapping == null ? "" : classMapping.value());
    if (!basePath.isEmpty() && !basePath.startsWith("/")) {
      error("@RestController/@RequestMapping path must start with '/': " + basePath, controller);
      return;
    }
    List<ExecutableElement> routeMethods = new ArrayList<>();
    for (ExecutableElement method : ElementFilter.methodsIn(controller.getEnclosedElements())) {
      if (methodMapping(method) != null) {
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
        .append(" implements io.lithe.aot.AotRouteRegistrar {\n")
        .append("  public ")
        .append(generatedSimple)
        .append("() {}\n")
        .append("  @Override\n")
        .append(
            "  public void register(java.util.function.BiConsumer<io.lithe.router.RouteDefinition, io.lithe.web.Handler> registrar, io.lithe.di.BeanFactory beanFactory) {\n");

    int routeIndex = 0;
    for (ExecutableElement method : routeMethods) {
      if (method.getModifiers().contains(Modifier.PRIVATE)
          || method.getModifiers().contains(Modifier.STATIC)) {
        error("mapping method must be non-private and non-static", method);
        continue;
      }
      RouteMapping mapping = methodMapping(method);
      String routePath = combinePaths(basePath, mapping.path(), controller);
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
          .append("        new io.lithe.router.RouteDefinition(\n")
          .append("            io.lithe.common.HttpMethod.")
          .append(mapping.method().name())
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
    PathVariable pathVar = parameter.getAnnotation(PathVariable.class);
    RequestParam requestParam = parameter.getAnnotation(RequestParam.class);
    RequestHeader requestHeader = parameter.getAnnotation(RequestHeader.class);
    RequestBody requestBody = parameter.getAnnotation(RequestBody.class);
    int annotations =
        (pathVar != null ? 1 : 0)
            + (requestParam != null ? 1 : 0)
            + (requestHeader != null ? 1 : 0)
            + (requestBody != null ? 1 : 0);
    if (annotations > 1) {
      error("route parameter must have at most one binding annotation", parameter);
      return null;
    }
    TypeMirror type = parameter.asType();
    String typeName = type.toString();
    if (annotations == 0) {
      if (typeName.equals("io.lithe.web.RequestContext")) {
        return "request";
      }
      if (typeName.equals("io.lithe.web.ResponseContext")) {
        return "response";
      }
      error(
          "route parameter requires @PathVariable, @RequestParam, @RequestHeader, @RequestBody or web context type",
          parameter);
      return null;
    }
    if (requestBody != null) {
      if (type.getKind() != TypeKind.DECLARED) {
        error("@RequestBody parameter must be a declared type", parameter);
        return null;
      }
      addReflectionType(type);
      DeclaredType declared = (DeclaredType) type;
      if (declared.getTypeArguments().isEmpty()) {
        return "request.jsonBody(" + typeName + ".class)";
      }
      if (typeName.contains("?")) {
        error("wildcard @RequestBody type is not supported", parameter);
        return null;
      }
      return "request.jsonBody(new io.lithe.json.TypeRef<" + typeName + ">() {})";
    }
    if (requestParam != null) {
      String name = requestParam.value();
      String rawExpression = "request.queryParam(" + quote(name) + ")";
      boolean required = requestParam.required();
      String defaultValue = requestParam.defaultValue();
      boolean hasDefault = !RequestParam.NO_DEFAULT.equals(defaultValue);
      if (!hasDefault && !required && isPrimitive(typeName)) {
        error(
            "@RequestParam of primitive type "
                + typeName
                + " requires defaultValue or required=true",
            parameter);
        return null;
      }
      String defaultExpression = hasDefault ? quote(defaultValue) : "null";
      return convertQueryParam(
          typeName, rawExpression, name, defaultExpression, required, parameter);
    }
    String name;
    String rawExpression;
    if (pathVar != null) {
      name = pathVar.value();
      rawExpression = "request.pathParam(" + quote(name) + ")";
    } else if (requestHeader != null) {
      name = requestHeader.value();
      rawExpression = "request.header(" + quote(name) + ")";
    } else {
      return null;
    }
    return convertBoundValue(typeName, rawExpression, name, parameter);
  }

  private String convertQueryParam(
      String typeName,
      String rawExpression,
      String name,
      String defaultExpression,
      boolean required,
      VariableElement parameter) {
    String args = rawExpression + ", " + defaultExpression + ", " + quote(name) + ", " + required;
    return switch (typeName) {
      case "java.lang.String" -> "io.lithe.aot.AotBindings.stringOr(" + args + ")";
      case "java.lang.Integer" -> "io.lithe.aot.AotBindings.integerOr(" + args + ")";
      case "int" -> "io.lithe.aot.AotBindings.requiredInt(" + args + ")";
      case "java.lang.Long" -> "io.lithe.aot.AotBindings.longOr(" + args + ")";
      case "long" -> "io.lithe.aot.AotBindings.requiredLong(" + args + ")";
      case "java.lang.Double" -> "io.lithe.aot.AotBindings.doubleOr(" + args + ")";
      case "double" -> "io.lithe.aot.AotBindings.requiredDouble(" + args + ")";
      case "java.lang.Boolean" -> "io.lithe.aot.AotBindings.booleanOr(" + args + ")";
      case "boolean" -> "io.lithe.aot.AotBindings.requiredBoolean(" + args + ")";
      default -> {
        error("unsupported route parameter type: " + typeName, parameter);
        yield null;
      }
    };
  }

  private static boolean isPrimitive(String typeName) {
    return switch (typeName) {
      case "int", "long", "double", "boolean" -> true;
      default -> false;
    };
  }

  private String convertBoundValue(
      String typeName, String rawExpression, String name, VariableElement parameter) {
    return switch (typeName) {
      case "java.lang.String" ->
          "io.lithe.aot.AotBindings.require(" + rawExpression + ", " + quote(name) + ")";
      case "int", "java.lang.Integer" ->
          "io.lithe.aot.AotBindings.toInt(" + rawExpression + ", " + quote(name) + ")";
      case "long", "java.lang.Long" ->
          "io.lithe.aot.AotBindings.toLong(" + rawExpression + ", " + quote(name) + ")";
      case "double", "java.lang.Double" ->
          "io.lithe.aot.AotBindings.toDouble(" + rawExpression + ", " + quote(name) + ")";
      case "boolean", "java.lang.Boolean" ->
          "io.lithe.aot.AotBindings.toBoolean(" + rawExpression + ", " + quote(name) + ")";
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
      error("mapping path must start with '/': " + path, controller);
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
      if (!name.startsWith("java.")
          && !name.startsWith("javax.")
          && !name.startsWith("io.lithe.")) {
        reflectionTypes.add(name);
      }
    }
  }

  private void writeIndexResources() {
    writeIndex("META-INF/lithe/aot/beans.index", beanProviders);
    writeIndex("META-INF/lithe/aot/routes.index", routeRegistrars);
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
                  "META-INF/native-image/io.lithe/lithe-aot/reflect-config.json");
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
    return simple.replace('.', '_').replace('$', '_') + "_Lithe" + suffix;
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

  private record TxConfig(
      String propagation,
      String isolation,
      boolean readOnly,
      long timeoutMillis,
      List<String> rollbackFor,
      List<String> noRollbackFor,
      String dataSource) {}

  private record TxMethod(ExecutableElement method, TxConfig config) {}
}
