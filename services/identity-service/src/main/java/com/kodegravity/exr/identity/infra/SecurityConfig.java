package com.kodegravity.exr.identity.infra;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.kodegravity.exr.common.security.RevokedSessionStore;
import com.kodegravity.exr.identity.application.TokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * The security policy for this service, written down instead of inherited.
 *
 * <p>With the starter on the classpath and no config, Boot locks every URL and prints a
 * generated password at startup - safe and useless. This class replaces that default with an
 * explicit list, and lives in {@code infra} because it configures a framework, not a business
 * rule. (The {@code WebSecurityConfigurerAdapter} shown in older tutorials no longer exists.)
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * Ordered rules, first match wins. Read it top to bottom as the request's
     * journey: the first rule that matches decides, and the remaining ones never
     * run.
     */
    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http,
                                    RestAuthenticationEntryPoint entryPoint) throws Exception {
        http
                /*
                 * CSRF off because this API carries no cookie: credentials arrive in the
                 * Authorization header, which a foreign page cannot set, so the attack has no
                 * vehicle. Adding a session cookie turns this line into a vulnerability.
                 */
                .csrf(AbstractHttpConfigurer::disable)

                /*
                 * No server-side session: each request proves who it is on its own. That is
                 * what lets ten instances serve the same user without shared state.
                 */
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                /*
                 * An explicit open list, not a pattern: every opening is a decision. Everything
                 * else needs a valid identity - there is no "except the API" rule, which is how
                 * internal endpoints end up on the internet.
                 */
                .authorizeHttpRequests(auth -> auth
                        // Open: the probe, and the register/login doors.
                        .requestMatchers("/api/public/**", "/api/auth/**").permitAll()
                        .anyRequest().authenticated())

                /*
                 * A refusal must look like our RFC 7807 body with a correlation id attached.
                 * Without this line Spring writes its own 401 - empty body, no id - which a
                 * client cannot tell apart from a dropped connection.
                 */
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entryPoint))

                /*
                 * Still enabled so a password can be tried with curl and no token involved.
                 * Basic resends the password on every request, so it must be gone before
                 * production.
                 */
                .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))

                /* The generated login PAGE is turned off: this is an API, not a site. */
                .formLogin(AbstractHttpConfigurer::disable)
                
                ;

        return http.build();
    }

    /**
     * The only component that ever sees a plaintext password. BCrypt is deliberately slow (cost
     * 10 is roughly tens of milliseconds) so a stolen table cannot be attacked at GPU speed, and
     * each digest carries its own random salt, so equal passwords hash differently.
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Signs tokens with HMAC, one shared secret. Every verifier therefore holds the power to
     * mint, which is why 5.3 moves to RSA once something outside our deployment must verify.
     */
    @Bean
    JwtEncoder jwtEncoder(@Value("${exr.identity.jwt.secret}") String secret) {
        SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    // TokenService is a plain class, so it is assembled here rather than annotated with @Service.
    @Bean
    TokenService tokenService(JwtEncoder jwtEncoder,
                              TokenProperties properties,
                              @Value("${exr.identity.jwt.issuer}") String issuer,
                              @Value("${exr.identity.jwt.audience}") String audience) {
        return new TokenService(jwtEncoder, issuer, audience, properties);
    }

    /**
     * Identity's own denylist bean, replacing the one {@code exr-common} auto-configures (which backs
     * off on {@code @ConditionalOnMissingBean}). The TTL is <b>derived</b> - {@code access +
     * clock-slack} - so the marker in Redis can never be shorter than the access token it has to
     * deny; a shorter one lets every revoked token work again once the marker expires.
     */
    @Bean
    RevokedSessionStore revokedSessionStore(ObjectProvider<StringRedisTemplate> redis,
                                            TokenProperties properties,
                                            @Value("${exr.security.revocation.fail-open:true}") boolean failOpen) {
        return new RevokedSessionStore(redis.getIfAvailable(), properties.revocationMarkerTtl(), failOpen);
    }

    /**
     * Exposed so {@code POST /api/auth/login} authenticates by hand and reuses the whole Day 4.3
     * path - account-state check, BCrypt comparison, failure counter, lockout - instead of
     * re-implementing any of it.
     */
    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }
}
