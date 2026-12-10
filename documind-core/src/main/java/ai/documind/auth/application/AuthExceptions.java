package ai.documind.auth.application;

import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;

/**
 * Authentication failures. Messages are deliberately generic: no hint whether an account exists.
 */
public final class AuthExceptions {

  private AuthExceptions() {}

  /** Wrong email or password, unknown account, locked or disabled account — all look the same. */
  public static final class InvalidCredentialsException extends DocumindException {
    InvalidCredentialsException() {
      super(ErrorCode.UNAUTHENTICATED, "Invalid email or password.");
    }
  }

  /** Missing, unknown, expired, revoked or reused refresh token. */
  public static final class InvalidSessionException extends DocumindException {
    InvalidSessionException() {
      super(ErrorCode.UNAUTHENTICATED, "Your session has expired. Please sign in again.");
    }
  }
}
