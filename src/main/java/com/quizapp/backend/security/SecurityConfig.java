package com.quizapp.backend.security;

import com.quizapp.backend.payloads.ApiError;
import com.quizapp.backend.repository.AttemptRepository;
import com.quizapp.backend.repository.TeacherRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService, ObjectMapper json,
                                            AttemptRepository attempts, TeacherRepository accounts, OpaqueTokens tokens, Clock clock)
            throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login",
                                "/api/v1/auth/refresh", "/api/v1/auth/logout", "/api/v1/auth/register/student").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**",
                                "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/play/*", "/api/v1/play/*/leaderboard").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/play/*/start").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/discover/quizzes", "/api/v1/discover/quizzes/*",
                                "/api/v1/discover/categories", "/api/v1/leaderboards/global").permitAll()
                        .requestMatchers("/api/v1/students/**", "/api/v1/leaderboards/global/me",
                                "/api/v1/discover/quizzes/*/rating", "/api/v1/discover/quizzes/*/reports").hasRole("STUDENT")
                        .requestMatchers("/api/v1/attempts/**").hasRole("ATTEMPT")
                        .requestMatchers(HttpMethod.GET, "/api/v1/media/*").permitAll()
                        .requestMatchers("/api/v1/media", "/api/v1/media/**").hasRole("TEACHER")
                        .requestMatchers("/api/v1/notifications", "/api/v1/notifications/**").hasAnyRole("TEACHER", "STUDENT", "SUPER_ADMIN")
                        .requestMatchers("/api/v1/admin/**").hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/classrooms/join", "/api/v1/classrooms/*/leave", "/api/v1/assignments/*/start").hasRole("STUDENT")
                        .requestMatchers(HttpMethod.GET, "/api/v1/assignments/*/my-result", "/api/v1/assignments/*/my-result/details").hasRole("STUDENT")
                        .requestMatchers(HttpMethod.GET, "/api/v1/classrooms", "/api/v1/classrooms/*", "/api/v1/classrooms/*/assignments", "/api/v1/assignments/*")
                                .hasAnyRole("TEACHER", "STUDENT")
                        .requestMatchers("/api/v1/classrooms", "/api/v1/classrooms/**", "/api/v1/assignments/**").hasRole("TEACHER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/live/join/*", "/api/v1/live/sessions/*/participant", "/api/v1/live/sessions/*/participant/result", "/api/v1/live/sessions/*/media/*").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/live/join/*", "/api/v1/live/sessions/*/rounds/*/answer").permitAll()
                        .requestMatchers("/api/v1/live/sessions", "/api/v1/live/sessions/**").hasRole("TEACHER")
                        .requestMatchers("/api/v1/question-banks/**", "/api/v1/teacher/**", "/api/v1/ai/**").hasRole("TEACHER")
                        .requestMatchers("/api/v1/quizzes", "/api/v1/quizzes/**").hasRole("TEACHER")
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) -> {
                            response.setStatus(401);
                            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            json.writeValue(response.getOutputStream(),
                                    ApiError.of("UNAUTHENTICATED", "Authentication required"));
                        })
                        .accessDeniedHandler((request, response, failure) -> {
                            response.setStatus(403);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            json.writeValue(response.getOutputStream(),
                                    ApiError.of("FORBIDDEN", "Access denied"));
                        }))
                .addFilterBefore(new JwtAuthFilter(jwtService, accounts), UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new GuestAttemptFilter(attempts, tokens, clock), JwtAuthFilter.class)
                .build();
    }
}
