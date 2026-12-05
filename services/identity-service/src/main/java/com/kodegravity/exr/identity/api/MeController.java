package com.kodegravity.exr.identity.api;

import com.kodegravity.exr.identity.application.AccountDetails;
import com.kodegravity.exr.identity.application.UserAccountService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * {@code GET /api/users/me}: who am I, answered from the {@code users} table.
 *
 * <p>The first endpoint that works only because the token is real - anything unsigned, expired or
 * aimed at another audience was refused before this method ran. It reads the database instead of
 * echoing the claims, because a claim says who the token was minted for, up to a token lifetime
 * ago, while the account may since be locked, renamed or deleted; the {@code sub} claim is only a
 * lookup key.
 *
 * <p>The id comes from {@code @AuthenticationPrincipal}, not from the path, so there is no
 * parameter a caller could tamper with to ask about somebody else.
 */
@RestController
@RequestMapping("/api/users")
public class MeController {

    private final UserAccountService userAccountService;

    public MeController(UserAccountService userAccountService) {
        this.userAccountService = userAccountService;
    }

    @GetMapping("/me")
    public AccountDetails me(@AuthenticationPrincipal Jwt jwt) {
        return userAccountService.detailsOf(UUID.fromString(jwt.getSubject()));
    }
}
