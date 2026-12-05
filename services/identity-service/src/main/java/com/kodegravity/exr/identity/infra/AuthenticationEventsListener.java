package com.kodegravity.exr.identity.infra;

import com.kodegravity.exr.identity.application.LoginAttemptService;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;

/**
 * Turns Spring Security's announcements into our own failure counter.
 *
 * <p>An event listener and not a check inside the filter, because the framework already knows when
 * an authentication failed and why: the policy stays out of the security wiring, and the same
 * counting applies to any method added later - Basic now, a token grant later.
 *
 * <p>Only {@link AuthenticationFailureBadCredentialsEvent} is counted: a wrong password or an
 * unknown email. A locked or disabled account raises a different event and is deliberately not
 * counted - punishing an already-closed door would let a stranger extend the lock for ever by
 * knocking.
 */
@Component
public class AuthenticationEventsListener {

    private final LoginAttemptService loginAttempts;

    public AuthenticationEventsListener(LoginAttemptService loginAttempts) {
        this.loginAttempts = loginAttempts;
    }

    // getName() is the username as typed; an unknown email finds no row, so nothing is counted.
    @EventListener
    public void onBadCredentials(AuthenticationFailureBadCredentialsEvent event) {
        loginAttempts.recordFailure(event.getAuthentication().getName());
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        loginAttempts.recordSuccess(event.getAuthentication().getName());
    }
}
