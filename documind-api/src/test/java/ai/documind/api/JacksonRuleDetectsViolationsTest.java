package ai.documind.api;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.documind.support.JacksonArchitectureRules;
import archfixture.Jackson2User;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

/** Guards the guard: the Jackson rule must fail on a class that uses Jackson 2. */
class JacksonRuleDetectsViolationsTest {

  @Test
  void ruleRejectsJackson2Usage() {
    var classes = new ClassFileImporter().importClasses(Jackson2User.class);
    assertThatThrownBy(() -> JacksonArchitectureRules.noJackson2In("archfixture..").check(classes))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("com.fasterxml.jackson.databind.ObjectMapper");
  }
}
