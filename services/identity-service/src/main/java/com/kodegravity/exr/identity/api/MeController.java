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

@RestController
@RequestMapping("/api/users")
public class MeController {

    private final UserAccountService userAccountService;

    public MeController(UserAccountService userAccountService) {
        this.userAccountService = userAccountService;
    }

    /**
     * Day 5.2's answer to "who am I", and the first endpoint that only works because
     * the token is real: the framework already rejected anything unsigned, expired, or
     * aimed at another audience before this method ran.
     *
     * <p><b>Why it reads the database instead of echoing the claims.</b> The claims say
     * who the token <em>was minted for</em> - up to fifteen minutes ago. The account may
     * have been locked, renamed, or deleted since. A caller asking "who am I" wants the
     * present answer, so the {@code sub} claim is used only as a lookup key.
     *
     * <p><b>Why the id comes from the token and not from the path.</b> Taking it from
     * {@code @AuthenticationPrincipal} makes it impossible for a caller to ask about
     * somebody else: there is no parameter to tamper with.
     */
    @GetMapping("/me")
    public AccountDetails me(@AuthenticationPrincipal Jwt jwt) {
        return userAccountService.detailsOf(UUID.fromString(jwt.getSubject()));
    }
}
