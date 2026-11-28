package com.medchain.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final java.util.Map<String, CachedUser> userCache = new java.util.concurrent.ConcurrentHashMap<>();

    private record CachedUser(User user, long expiryTimeMs) {}

    private java.util.Optional<User> getCachedUser(String email) {
        CachedUser cached = userCache.get(email);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expiryTimeMs() > now) {
            return java.util.Optional.of(cached.user());
        }
        java.util.Optional<User> fresh = userRepository.findByEmail(email);
        fresh.ifPresent(u -> userCache.put(email, new CachedUser(u, now + 300_000L))); // 5 minutes cache
        return fresh;
    }

    public void evictUser(String email) {
        if (email != null) {
            userCache.remove(email.trim().toLowerCase());
            userCache.remove(email);
        }
    }

    public void evictAll() {
        userCache.clear();
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        
        // Skip CORS preflight requests
        if (request.getMethod().equals("OPTIONS")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = null;
        String header = request.getHeader(HEADER);

        if (header != null && header.startsWith(PREFIX)) {
            token = header.substring(PREFIX.length());
        } else if (request.getParameter("token") != null && !request.getParameter("token").isBlank()) {
            token = request.getParameter("token");
        }

        if (token == null) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            final String authTokenStr = token;
            String email = jwtService.extractEmail(authTokenStr);

            if (email != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                getCachedUser(email).ifPresent(user -> {
                    if (jwtService.isTokenValid(authTokenStr, email)) {
                        var authToken = new UsernamePasswordAuthenticationToken(
                                user, null, user.getAuthorities());
                        authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(authToken);
                    }
                });
            }
        } catch (Exception e) {
            // Log the error but don't block the request
            logger.error("Could not set user authentication in security context", e);
        }

        filterChain.doFilter(request, response);
    }
}