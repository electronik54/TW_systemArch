package com.kodegravity.exr.identity.api;

import com.kodegravity.exr.common.web.ProblemSupport;
import com.kodegravity.exr.identity.domain.EmailAlreadyUsedException;
import com.kodegravity.exr.identity.domain.WeakPasswordException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns a business refusal into an HTTP answer a client can act on.
 *
 * <p>Without it a taken email answers {@code 500}, which says "the server is broken, retry or page
 * someone"; {@code 409} says "understood, refused on its merits". The handler is per service and
 * not in {@code exr-common}, because a shared one would have to know every domain exception in the
 * platform. It shares only the shape ({@link ProblemSupport}).
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    /** 409: the conflict is with data already stored, not with the request's grammar. */
    @ExceptionHandler(EmailAlreadyUsedException.class)
    public ProblemDetail emailAlreadyUsed(EmailAlreadyUsedException exception) {
        return ProblemSupport.create(
                HttpStatus.CONFLICT,
                "email-already-used",
                "Email already registered",
                exception.getMessage());
    }

    /**
     * 400: nothing conflicts and nothing exists yet - the request itself is not acceptable.
     *
     * <p>The violations ride along so a form can mark the password field, while {@code detail}
     * stays one readable sentence for whoever reads the log.
     */
    @ExceptionHandler(WeakPasswordException.class)
    public ProblemDetail weakPassword(WeakPasswordException exception) {
        ProblemDetail problem = ProblemSupport.create(
                HttpStatus.BAD_REQUEST,
                "weak-password",
                "Password does not meet the policy",
                exception.getMessage());
        problem.setProperty("violations", exception.getViolations());
        return problem;
    }

    /**
     * 401 for all four ways a login fails: wrong password, unknown email, locked account, suspended
     * account.
     *
     * <p>One status and one sentence on purpose. A message that separates "no such email" from
     * "wrong password" turns this endpoint into an account-enumeration oracle: an attacker learns
     * which addresses are registered without guessing a password. The real reason is still in the
     * database ({@code failed_attempts}, {@code locked_until}) and the audit trail, where an
     * operator looks.
     *
     * <p>{@code AuthenticationException} is the parent of {@code BadCredentialsException},
     * {@code LockedException} and {@code DisabledException}, so one handler covers every refusal
     * {@code DbUserDetailsService} can produce.
     */
    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail couldNotSignIn(AuthenticationException exception) {
        return ProblemSupport.create(
                HttpStatus.UNAUTHORIZED,
                "invalid-credentials",
                "Could not sign in",
                "The email and password did not match an active account.");
    }
}
