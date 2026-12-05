package com.kodegravity.exr.common.autoconfigure;

import com.kodegravity.exr.common.security.RevokedSessionStore;
import com.kodegravity.exr.common.web.CorrelationIdFilter;
import com.kodegravity.exr.common.web.GlobalExceptionHandler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Wires the EXR common web plumbing into any service that has this library on its
 * classpath - so no service has to remember to register it.
 *
 * <p>Why the conditions matter:
 * <ul>
 *   <li>{@code @ConditionalOnWebApplication(SERVLET)} - a batch job or a Kafka
 *       consumer has no servlet stack; a filter there is meaningless and would
 *       only confuse the startup log.</li>
 *   <li>{@code @ConditionalOnMissingBean} - a service that needs different
 *       behaviour can define its own bean and silently win. That is the polite
 *       way for a library to hold an opinion.</li>
 * </ul>
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ExrCommonAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public CorrelationIdFilter correlationIdFilter() {
        return new CorrelationIdFilter();
    }

    @Bean
    @ConditionalOnMissingBean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    /**
     * Day 5.5: the shared denylist, wired for every service that has this library.
     *
     * <p>Identity writes to it, catalog reads from it, and both must agree on the key
     * format and the TTL - which is exactly the argument for it living here in one
     * place instead of being copied into two services and drifting.
     *
     * <p>{@link ObjectProvider} rather than a required {@link StringRedisTemplate}: a
     * service that excludes Redis still starts, and its tokens simply never get denied
     * (the pre-5.5 behaviour). Logged as a warning by the store at use time, not at
     * startup, so the log shows the failure that actually happened.
     *
     * <p><b>Why the TTL arrives as a String and is parsed here.</b> A {@code Duration}
     * parameter would need a converter in place to turn {@code "15m"} into a value, and
     * that converter is Boot's {@code ApplicationConversionService}, registered by
     * {@code SpringApplication} - not by every context. A bare test context built by
     * {@code ApplicationContextRunner} has none, so the bean failed to construct with
     * *"no matching editors or conversion strategy found"*. Parsing with Boot's own
     * {@link DurationStyle} accepts the same syntax ({@code 15m}, {@code 900s},
     * {@code PT15M}) and works wherever the context came from.
     */
    @Bean
    @ConditionalOnMissingBean
    public RevokedSessionStore revokedSessionStore(
            ObjectProvider<StringRedisTemplate> redis,
            @Value("${exr.security.revocation.ttl:15m}") String ttl,
            @Value("${exr.security.revocation.fail-open:true}") boolean failOpen) {
        return new RevokedSessionStore(redis.getIfAvailable(), DurationStyle.detectAndParse(ttl), failOpen);
    }
}
