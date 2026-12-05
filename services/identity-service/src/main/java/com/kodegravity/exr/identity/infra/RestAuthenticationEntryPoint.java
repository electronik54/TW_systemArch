package com.kodegravity.exr.identity.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kodegravity.exr.common.web.ProblemSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * What a client sees when it is refused: the same RFC 7807 body as every other error, with the same
 * correlation id.
 *
 * <p>Spring's default 401 has {@code Content-Length: 0} and no id, so a client cannot tell a refusal
 * from a network cut and support cannot find the request in the logs. The id appears here only
 * because {@code CorrelationIdFilter} runs before the security chain, and
 * {@code WWW-Authenticate} is required by RFC 7235 on a 401 - drop it and some clients retry
 * blindly.
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    public RestAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {

        ProblemDetail problem = ProblemSupport.create(
                HttpStatus.UNAUTHORIZED,
                "unauthorized",
                "Unauthorized",
                "This resource requires authentication. Send valid credentials.");

        // Order matters: status and headers first, body last. Padding and
        // content-length are decided when the stream is written.
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"exr\"");

        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
