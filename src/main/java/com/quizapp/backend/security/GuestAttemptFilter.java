package com.quizapp.backend.security;

import com.quizapp.backend.repository.AttemptRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;

@RequiredArgsConstructor
public class GuestAttemptFilter extends OncePerRequestFilter {
    private final AttemptRepository attempts;
    private final OpaqueTokens tokens;
    private final Clock clock;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/v1/attempts/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = header.substring(7);
            if (tokens.hasValidFormat(token)) {
                attempts.findActiveIdentity(tokens.hash(token), clock.instant()).ifPresent(id -> {
                    var auth = UsernamePasswordAuthenticationToken.authenticated(id.toString(), null,
                            AuthorityUtils.createAuthorityList("ROLE_ATTEMPT"));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                });
            }
        }
        chain.doFilter(request, response);
    }
}
