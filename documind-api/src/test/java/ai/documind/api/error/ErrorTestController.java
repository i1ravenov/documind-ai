package ai.documind.api.error;

import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.error.NotFoundException;
import ai.documind.common.error.RateLimitedException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Test-only endpoints that fail in every way the API must render as problem+json. */
@RestController
@RequestMapping("/api/v1/test-errors")
class ErrorTestController {

  static final String SECRET = "SELECT password_hash FROM app_user -- /var/app/secret";

  record CreateRequest(@NotBlank String name, @Size(max = 5) String code) {}

  @PostMapping("/validated")
  void validated(@Valid @RequestBody CreateRequest request) {}

  @GetMapping("/param")
  void param(@RequestParam @Min(1) int page) {}

  @GetMapping("/forbidden")
  void forbidden() {
    throw new AccessDeniedException(SECRET);
  }

  @GetMapping("/not-found")
  void notFound() {
    throw new NotFoundException("Document");
  }

  @GetMapping("/conflict")
  void conflict() {
    throw new DocumindException(ErrorCode.CONFLICT, "A tenant with this slug already exists.");
  }

  @GetMapping("/duplicate-key")
  void duplicateKey() {
    throw new DuplicateKeyException(SECRET);
  }

  @GetMapping("/unprocessable")
  void unprocessable() {
    throw new DocumindException(ErrorCode.UNPROCESSABLE, "The document has no extractable text.");
  }

  @GetMapping("/rate-limited")
  void rateLimited() {
    throw new RateLimitedException("Too many uploads. Try again later.", Duration.ofMillis(1500));
  }

  @GetMapping("/boom")
  void boom() {
    throw new IllegalStateException(SECRET);
  }
}
