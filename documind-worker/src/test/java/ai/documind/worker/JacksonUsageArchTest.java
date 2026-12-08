package ai.documind.worker;

import ai.documind.support.JacksonArchitectureRules;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Our code (main and test) must not use Jackson 2 classes. */
@AnalyzeClasses(packages = "ai.documind")
class JacksonUsageArchTest {

  @ArchTest static final ArchRule onlyJackson3 = JacksonArchitectureRules.NO_JACKSON_2;
}
