package com.vetispilot.auth;

import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Who may call what:
 * <ul>
 *   <li>open to everyone: login, system info, health check</li>
 *   <li>everything else: only with a valid token</li>
 * </ul>
 * No server sessions and no cookies – every request brings its token, so CSRF protection is not needed.
 */
@Configuration
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, JwtService jwt) throws Exception {
        http
            .cors(Customizer.withDefaults())                    // uses corsConfigurationSource() below
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                // channels have no login token; their HMAC signature is checked in ChannelOrderService (rule R5)
                .requestMatchers(HttpMethod.POST, "/api/v1/channels/*/orders", "/api/v1/channels/*/status",
                        "/api/v1/channels/*/returns", "/api/v1/channels/*/return-status").permitAll()
                // the courier has no login: the one-time code from the QR code is the proof (US-48)
                .requestMatchers(HttpMethod.POST, "/api/v1/handover/preview", "/api/v1/handover/confirm").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/system/info", "/actuator/health").permitAll()
                .requestMatchers("/error").permitAll()          // Spring's own error page must stay reachable
                .anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .addFilterBefore(new JwtAuthFilter(jwt), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * CORS: a browser only lets a page call an API on another address (here the panel on :8767, the API on :8080)
     * if the API says "this address is allowed". The list comes from application.yml / .env.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${vetispilot.cors.allowed-origins:http://localhost:8767}") List<String> origins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PATCH"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** The current time; tests can replace it with a fixed clock. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
