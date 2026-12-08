package ai.documind.support;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.lang.ArchRule;

/**
 * DocuMind code uses Jackson 3 ({@code tools.jackson.*}) only. Jackson 2 may be present
 * transitively (springdoc → swagger-core) but must never be used directly. Jackson 2 annotations
 * ({@code com.fasterxml.jackson.annotation}) are allowed: Jackson 3 uses the same annotations. See
 * docs/adr/0013-jackson-3-only-in-our-code.md.
 */
public final class JacksonArchitectureRules {

  private static final String[] JACKSON_2_PACKAGES = {
    "com.fasterxml.jackson.core..",
    "com.fasterxml.jackson.databind..",
    "com.fasterxml.jackson.dataformat..",
    "com.fasterxml.jackson.datatype..",
    "com.fasterxml.jackson.module.."
  };

  /** Applies to all production and test classes of DocuMind. */
  public static final ArchRule NO_JACKSON_2 = noJackson2In("ai.documind..");

  public static ArchRule noJackson2In(String packageIdentifier) {
    return noClasses()
        .that()
        .resideInAPackage(packageIdentifier)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(JACKSON_2_PACKAGES)
        .because("DocuMind uses Jackson 3 (tools.jackson.*) only; see ADR-0013");
  }

  private JacksonArchitectureRules() {}
}
