package io.nova.starter;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;

@AnalyzeClasses(packages = "io.nova")
class ArchitectureTest {

  @ArchTest
  static final ArchRule coreIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.nova.core..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.web..",
              "io.nova.router..",
              "io.nova.http..",
              "io.nova.json..",
              "io.nova.starter..");

  @ArchTest
  static final ArchRule diIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.nova.di..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.core..",
              "io.nova.web..",
              "io.nova.router..",
              "io.nova.http..",
              "io.nova.json..",
              "io.nova.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..");

  @ArchTest
  static final ArchRule configIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.nova.config..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.core..",
              "io.nova.di..",
              "io.nova.web..",
              "io.nova.router..",
              "io.nova.http..",
              "io.nova.json..",
              "io.nova.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..");

  @ArchTest
  static final ArchRule onlyConfigYamlAdapterUsesSnakeYaml =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.nova.config.yaml..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule securityDependsOnlyOnAllowedModules =
      noClasses()
          .that()
          .resideInAPackage("io.nova.security..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.core..",
              "io.nova.di..",
              "io.nova.router..",
              "io.nova.http..",
              "io.nova.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule observabilityDependsOnlyOnAllowedModules =
      noClasses()
          .that()
          .resideInAPackage("io.nova.observability..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.di..",
              "io.nova.router..",
              "io.nova.http..",
              "io.nova.json..",
              "io.nova.security..",
              "io.nova.data..",
              "io.nova.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule onlyLoggingBridgeUsesSlf4j =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.nova.observability.logging..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.slf4j..");

  @ArchTest
  static final ArchRule aotDoesNotDependOnHigherLevelModules =
      noClasses()
          .that()
          .resideInAPackage("io.nova.aot..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.core..",
              "io.nova.http..",
              "io.nova.security..",
              "io.nova.jdbc..",
              "io.nova.transaction..",
              "io.nova.observability..",
              "io.nova.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule routerIsPureMatchingKernel =
      noClasses()
          .that()
          .resideInAPackage("io.nova.router..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.web..",
              "io.nova.http..",
              "io.nova.json..",
              "io.nova.core..",
              "io.nova.starter..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "com.fasterxml..");

  @ArchTest
  static final ArchRule httpApiIsTransportNeutral =
      noClasses()
          .that()
          .resideInAPackage("io.nova.http")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.web..",
              "io.nova.http.jdk..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "com.fasterxml..");

  @ArchTest
  static final ArchRule jsonApiDoesNotDependOnJacksonOrWeb =
      noClasses()
          .that()
          .resideInAPackage("io.nova.json")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "com.fasterxml..", "io.nova.web..", "io.nova.http..", "io.nova.json.jackson..");

  @ArchTest
  static final ArchRule onlyJacksonAdapterUsesJackson =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.nova.json.jackson..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("com.fasterxml..");

  @ArchTest
  static final ArchRule webDoesNotLeakRuntimeOrJackson =
      noClasses()
          .that()
          .resideInAPackage("io.nova.web..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.http.jdk..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "io.nova.json.jackson..",
              "io.nova.starter..");

  @ArchTest
  static final ArchRule httpJdkDoesNotDependOnWeb =
      noClasses()
          .that()
          .resideInAPackage("io.nova.http.jdk..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("io.nova.web..", "io.nova.router..", "io.nova.starter..");

  @ArchTest
  static final ArchRule nonJdkModulesDoNotDependOnJdkServer =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.nova.http.jdk..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("com.sun.net.httpserver..");

  @ArchTest
  static final ArchRule dataIsIndependentFromWebAndRuntime =
      noClasses()
          .that()
          .resideInAPackage("io.nova.data..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.core..",
              "io.nova.di..",
              "io.nova.config..",
              "io.nova.web..",
              "io.nova.router..",
              "io.nova.http..",
              "io.nova.json..",
              "io.nova.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..",
              "org.yaml.snakeyaml..");

  @ArchTest
  static final ArchRule dataApiIsLowestLayer =
      noClasses()
          .that()
          .resideInAPackage("io.nova.data")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.data.jdbc..",
              "io.nova.data.orm..",
              "io.nova.data.query..",
              "io.nova.data.mapping..",
              "io.nova.data.repository..",
              "io.nova.data.pool..",
              "io.nova.data.dialect..",
              "io.nova.data.starter..",
              "io.nova.data.processor..");

  @ArchTest
  static final ArchRule dataJdbcDoesNotDependOnHigherLayers =
      noClasses()
          .that()
          .resideInAPackage("io.nova.data.jdbc..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.data.orm..",
              "io.nova.data.query..",
              "io.nova.data.repository..",
              "io.nova.data.pool..",
              "io.nova.data.starter..",
              "io.nova.data.processor..")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule dataOrmDoesNotDependOnJdbcOrRepository =
      noClasses()
          .that()
          .resideInAPackage("io.nova.data.orm..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.data.jdbc..",
              "io.nova.data.repository..",
              "io.nova.data.starter..",
              "io.nova.data.processor..")
          .allowEmptyShould(true);

  @ArchTest
  static final ArchRule onlyDataDialectMysqlUsesMySqlDriver =
      noClasses()
          .that()
          .resideOutsideOfPackage("io.nova.data.dialect.mysql..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("com.mysql..");

  @ArchTest
  static final ArchRule validationIsIndependent =
      noClasses()
          .that()
          .resideInAPackage("io.nova.validation..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "io.nova.core..",
              "io.nova.di..",
              "io.nova.config..",
              "io.nova.web..",
              "io.nova.router..",
              "io.nova.http..",
              "io.nova.json..",
              "io.nova.data..",
              "io.nova.starter..",
              "com.fasterxml..",
              "com.sun.net.httpserver..",
              "io.netty..");

  @ArchTest
  static final ArchRule noPackageCyclesWithinNova =
      SlicesRuleDefinition.slices().matching("io.nova.(*)..").should().beFreeOfCycles();
}
