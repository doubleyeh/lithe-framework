package io.nova.common;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "io.nova.common")
class ArchitectureTest {

  @ArchTest
  static final ArchRule commonMustNotDependOnFrameworkImplementations =
      noClasses()
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "org.springframework..",
              "com.fasterxml.jackson..",
              "io.netty..",
              "com.sun.net.httpserver..");
}
