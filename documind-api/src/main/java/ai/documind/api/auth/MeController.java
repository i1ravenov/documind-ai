package ai.documind.api.auth;

import ai.documind.auth.application.AuthViews.CurrentUserView;
import ai.documind.auth.application.CurrentUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MeController {

  private final CurrentUserService currentUser;

  MeController(CurrentUserService currentUser) {
    this.currentUser = currentUser;
  }

  /** The application view is already an immutable DTO matching {@code MeResponse}. */
  @GetMapping("/api/v1/me")
  CurrentUserView me() {
    return currentUser.currentUser();
  }
}
