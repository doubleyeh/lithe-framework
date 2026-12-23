package io.lithe.starter;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;

@AnalyzeClasses(packages = "io.lithe")
class ArchitectureTest {

  @ArchTest
  static final ArchRule coreIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.core..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.web..",
              "io.lithe.router..",
              "io.lithe.http..",
              "io.lithe.json..",
              "io.lithe.starter..");

  @ArchTest
  static final ArchRule diIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.di..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.core..",
              "io.lithe.web..",
              "io.lithe.router..",
              "io.lithe.http..",
              "io.lithe.json..",
              "io.lithe.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..");

  @ArchTest
  static final ArchRule configIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.config..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.core..",
              "io.lithe.di..",
              "io.lithe.web..",
              "io.lithe.router..",
              "io.lithe.http..",
              "io.lithe.json..",
              "io.lithe.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..");

  @ArchTest
  static final ArchRule onlyConfigYamlAdapterUsesSnakeYaml =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.lithe.config.yaml..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule securityDependsOnlyOnAllowedModules =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.security..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.core..",
              "io.lithe.di..",
              "io.lithe.router..",
              "io.lithe.http..",
              "io.lithe.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule observabilityDependsOnlyOnAllowedModules =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.observability..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.di..",
              "io.lithe.router..",
              "io.lithe.http..",
              "io.lithe.json..",
              "io.lithe.security..",
              "io.lithe.data..",
              "io.lithe.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule onlyLoggingBridgeUsesSlf4j =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.lithe.observability.logging..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.slf4j..");

  @ArchTest
  static final ArchRule aotDoesNotDependOnHigherLevelModules =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.aot..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.core..",
              "io.lithe.http..",
              "io.lithe.security..",
              "io.lithe.jdbc..",
              "io.lithe.transaction..",
              "io.lithe.observability..",
              "io.lithe.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule routerIsPureMatchingKernel =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.router..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.web..",
              "io.lithe.http..",
              "io.lithe.json..",
              "io.lithe.core..",
              "io.lithe.starter..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "com.fasterxml..");

  @ArchTest
  static final ArchRule httpApiIsTransportNeutral =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.http")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.web..",
              "io.lithe.http.jdk..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "com.fasterxml..");

  @ArchTest
  static final ArchRule jsonApiDoesNotDependOnJacksonOrWeb =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.json")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "com.fasterxml..", "io.lithe.web..", "io.lithe.http..", "io.lithe.json.jackson..");

  @ArchTest
  static final ArchRule onlyJacksonAdapterUsesJackson =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.lithe.json.jackson..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("com.fasterxml..");

  @ArchTest
  static final ArchRule webDoesNotLeakRuntimeOrJackson =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.web..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.http.jdk..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "io.lithe.json.jackson..",
              "io.lithe.starter..");

  @ArchTest
  static final ArchRule httpJdkDoesNotDependOnWeb =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.http.jdk..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("io.lithe.web..", "io.lithe.router..", "io.lithe.starter..");

  @ArchTest
  static final ArchRule nonJdkModulesDoNotDependOnJdkServer =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.lithe.http.jdk..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("com.sun.net.httpserver..");

  @ArchTest
  static final ArchRule dataIsIndependentFromWebAndRuntime =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.data..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.core..",
              "io.lithe.di..",
              "io.lithe.config..",
              "io.lithe.web..",
              "io.lithe.router..",
              "io.lithe.http..",
              "io.lithe.json..",
              "io.lithe.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule dataApiIsLowestLayer =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.data")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.data.jdbc..",
              "io.lithe.data.orm..",
              "io.lithe.data.query..",
              "io.lithe.data.mapping..",
              "io.lithe.data.repository..",
              "io.lithe.data.pool..",
              "io.lithe.data.dialect..",
              "io.lithe.data.starter..",
              "io.lithe.data.processor..");

  @ArchTest
  static final ArchRule dataJdbcDoesNotDependOnHigherLayers =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.data.jdbc..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.data.orm..",
              "io.lithe.data.query..",
              "io.lithe.data.repository..",
              "io.lithe.data.pool..",
              "io.lithe.data.starter..",
              "io.lithe.data.processor..")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule dataOrmDoesNotDependOnJdbcOrRepository =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.data.orm..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.data.jdbc..",
              "io.lithe.data.repository..",
              "io.lithe.data.starter..",
              "io.lithe.data.processor..")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule onlyDataDialectMysqlUsesMySqlDriver =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.lithe.data.dialect.mysql..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("com.mysql..");

  @ArchTest
  static final ArchRule validationIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.lithe.validation..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.lithe.core..",
              "io.lithe.di..",
              "io.lithe.config..",
              "io.lithe.web..",
              "io.lithe.router..",
              "io.lithe.http..",
              "io.lithe.json..",
              "io.lithe.data..",
              "io.lithe.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..");

  @ArchTest
  static final ArchRule noPackageCyclesWithinLithe =
      SlicesRuleDefinition.slices().matching("io.lithe.(*)..").should().beFreeOfCycles();
}
