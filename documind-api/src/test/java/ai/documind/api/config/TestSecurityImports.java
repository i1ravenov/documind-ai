package ai.documind.api.config;

import ai.documind.api.error.ProblemSecurityHandlers;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/**
 * The production security setup for {@code @WebMvcTest} slices, which do not scan configuration.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import({SecurityConfig.class, ProblemSecurityHandlers.class})
public class TestSecurityImports {}
