package com.kodegravity.exr.catalog.infra;

import com.kodegravity.exr.common.security.RevokedSessionStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Day 5.5: the four answers this validator must give — and the one it must not.
 *
 * <p>No Spring, no Redis, no HTTP: the store is mocked, because the question here is
 * not "does Redis work" but "does the decision logic refuse exactly the right tokens".
 * Redis itself is proven by the Postman run - logout, then the same token, then a 401.
 *
 * <p><b>5.5d split one test in two, on purpose.</b> A token with no {@code sid} used to
 * pass for everybody, so one test covered it. Now the role decides: a service token
 * passes without a lookup, a user token is refused. The second half of that pair failed
 * for a moment before it passed, and that moment is the point of the change.
 */
class SessionRevocationValidatorTest {

    private final RevokedSessionStore store = mock(RevokedSessionStore.class);
    private final SessionRevocationValidator validator = new SessionRevocationValidator(store);

    private static final String USER_ROLE = "ROLE_FREE_USER";
    private static final String SERVICE_ROLE = SessionRevocationValidator.SERVICE_ROLE;

    private static Jwt token(String sid, String... roles) {
        Jwt.Builder builder = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject("629f6c4f-3937-4d2f-81a0-0c82da7d4051")
                .claim("roles", List.of(roles));
        if (sid != null) {
            builder.claim(SessionRevocationValidator.SESSION_CLAIM, sid);
        }
        return builder.build();
    }

    @Test
    @DisplayName("a live session passes, and the store is asked exactly once")
    void liveSessionPasses() {
        UUID sessionId = UUID.randomUUID();
        when(store.isRevoked(sessionId)).thenReturn(false);

        OAuth2TokenValidatorResult result = validator.validate(token(sessionId.toString(), USER_ROLE));

        assertThat(result.hasErrors()).isFalse();
        verify(store).isRevoked(sessionId);
    }

    @Test
    @DisplayName("a revoked session fails with invalid_token - this is what makes logout real")
    void revokedSessionFails() {
        UUID sessionId = UUID.randomUUID();
        when(store.isRevoked(sessionId)).thenReturn(true);

        OAuth2TokenValidatorResult result = validator.validate(token(sessionId.toString(), USER_ROLE));

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.getErrors()).singleElement()
                .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo("invalid_token"));
    }

    @Test
    @DisplayName("a service token has no session, so it passes without touching Redis")
    void serviceTokenWithoutSessionPassesAndSkipsTheLookup() {
        OAuth2TokenValidatorResult result = validator.validate(token(null, SERVICE_ROLE));

        assertThat(result.hasErrors()).isFalse();
        verify(store, never()).isRevoked(any());
    }

    @Test
    @DisplayName("a USER token with no session is refused - a token nothing can deny is not trusted")
    void userTokenWithoutSessionIsRefused() {
        OAuth2TokenValidatorResult result = validator.validate(token(null, USER_ROLE));

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.getErrors()).singleElement()
                .satisfies(error -> assertThat(error.getDescription())
                        .contains("carries no session"));
        verify(store, never()).isRevoked(any());
    }

    @Test
    @DisplayName("a session id that is not a uuid is refused rather than ignored")
    void malformedSessionIdIsRefused() {
        OAuth2TokenValidatorResult result = validator.validate(token("not-a-uuid", USER_ROLE));

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.getErrors()).singleElement()
                .satisfies(error -> assertThat(error.getDescription())
                        .contains("malformed session id"));
        verify(store, never()).isRevoked(any());
    }
}
