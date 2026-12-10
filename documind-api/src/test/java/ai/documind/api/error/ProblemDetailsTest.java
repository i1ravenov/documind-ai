package ai.documind.api.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;

import ai.documind.api.config.TestSecurityImports;
import ai.documind.api.logging.TraceIdFilter;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.json.JsonMapper;

/**
 * DM-004: every error is {@code application/problem+json} with type, title, status, detail,
 * instance, errorCode and traceId, and never leaks exception messages or stack traces.
 */
@WebMvcTest(
    controllers = ErrorTestController.class,
    properties = "logging.structured.format.console=ecs")
@Import(TestSecurityImports.class)
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser
class ProblemDetailsTest {

  private static final String BASE = "/api/v1/test-errors";

  @Autowired MockMvcTester mvc;
  private final JsonMapper json = JsonMapper.builder().build();

  @Test
  void validationErrorsListEveryInvalidField() {
    var result =
        mvc.post()
            .uri(BASE + "/validated")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"\",\"code\":\"toolong\"}")
            .exchange();
    Map<String, Object> problem = assertProblem(result, 400, "VALIDATION_FAILED");
    assertThat(problem.get("errors").toString()).contains("name").contains("code");
  }

  @Test
  void invalidRequestParameterIsAValidationError() {
    var result = mvc.get().uri(BASE + "/param?page=0").exchange();
    Map<String, Object> problem = assertProblem(result, 400, "VALIDATION_FAILED");
    assertThat(problem.get("errors").toString()).contains("page");
  }

  @Test
  void malformedJsonIsAMalformedRequest() {
    var result =
        mvc.post()
            .uri(BASE + "/validated")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{not json")
            .exchange();
    assertProblem(result, 400, "MALFORMED_REQUEST");
  }

  @Test
  void anonymousRequestIsUnauthenticatedWithBearerChallenge() {
    var result = asAnonymous(BASE + "/not-found");
    assertProblem(result, 401, "UNAUTHENTICATED");
    assertThat(result.getResponse().getHeader("WWW-Authenticate")).isEqualTo("Bearer");
  }

  @Test
  void accessDeniedInControllerIsForbiddenWithoutItsMessage() {
    assertProblem(mvc.get().uri(BASE + "/forbidden").exchange(), 403, "ACCESS_DENIED");
  }

  @Test
  void pathsOutsideTheApiAreForbiddenForAuthenticatedUsers() {
    assertProblem(mvc.get().uri("/internal/anything").exchange(), 403, "ACCESS_DENIED");
  }

  @Test
  void missingResourceAndUnknownPathAreNotFound() {
    Map<String, Object> problem =
        assertProblem(mvc.get().uri(BASE + "/not-found").exchange(), 404, "NOT_FOUND");
    assertThat(problem).containsEntry("detail", "Document not found");

    Map<String, Object> unknown =
        assertProblem(mvc.get().uri("/api/v1/no-such-endpoint").exchange(), 404, "NOT_FOUND");
    assertThat(unknown).containsEntry("detail", "No resource exists at this path.");
  }

  @Test
  void wrongMethodIsMethodNotAllowed() {
    assertProblem(mvc.delete().uri(BASE + "/boom").exchange(), 405, "METHOD_NOT_ALLOWED");
  }

  @Test
  void conflictsAreReportedAs409() {
    assertProblem(mvc.get().uri(BASE + "/conflict").exchange(), 409, "CONFLICT");
    assertProblem(mvc.get().uri(BASE + "/duplicate-key").exchange(), 409, "CONFLICT");
  }

  @Test
  void businessRuleViolationIsUnprocessable() {
    assertProblem(mvc.get().uri(BASE + "/unprocessable").exchange(), 422, "UNPROCESSABLE");
  }

  @Test
  void rateLimitIncludesRetryAfter() {
    var result = mvc.get().uri(BASE + "/rate-limited").exchange();
    assertProblem(result, 429, "RATE_LIMITED");
    assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("2");
  }

  @Test
  void unexpectedErrorIsGenericInTheResponseButFullyLoggedWithTraceId(CapturedOutput output) {
    var result = mvc.get().uri(BASE + "/boom").exchange();
    Map<String, Object> problem = assertProblem(result, 500, "INTERNAL_ERROR");

    String traceId = (String) problem.get("traceId");
    assertThat(output.getOut())
        .contains("\"traceId\":\"" + traceId + "\"")
        .contains("IllegalStateException");
  }

  @Test
  void wellFormedIncomingRequestIdIsReusedAndUnsafeOneReplaced() {
    var reused =
        mvc.get()
            .uri(BASE + "/not-found")
            .header(TraceIdFilter.HEADER, "client-req-12345")
            .exchange();
    assertThat(assertProblem(reused, 404, "NOT_FOUND"))
        .containsEntry("traceId", "client-req-12345");

    var replaced =
        mvc.get()
            .uri(BASE + "/not-found")
            .header(TraceIdFilter.HEADER, "evil\nINFO forged log line")
            .exchange();
    assertThat(assertProblem(replaced, 404, "NOT_FOUND").get("traceId"))
        .asString()
        .matches("[0-9a-f]{32}");
  }

  private MvcTestResult asAnonymous(String uri) {
    return mvc.get().uri(uri).with(anonymous()).exchange();
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> assertProblem(MvcTestResult result, int status, String errorCode) {
    assertThat(result).hasStatus(status);
    assertThat(result).contentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);

    String body =
        new String(
            result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    Map<String, Object> problem = json.readValue(body, Map.class);
    String expectedType = "urn:documind:problem:" + errorCode.toLowerCase().replace('_', '-');
    assertThat(problem)
        .containsEntry("status", status)
        .containsEntry("errorCode", errorCode)
        .containsEntry("type", expectedType)
        .containsKeys("title", "detail", "instance", "traceId")
        .doesNotContainKeys("trace", "stackTrace", "exception", "message", "properties");
    assertThat(problem.get("traceId"))
        .isEqualTo(result.getResponse().getHeader(TraceIdFilter.HEADER));
    assertThat(body)
        .doesNotContain(ErrorTestController.SECRET)
        .doesNotContain("password_hash")
        .doesNotContainIgnoringCase("exception")
        .doesNotContain("\tat ");
    return problem;
  }
}
