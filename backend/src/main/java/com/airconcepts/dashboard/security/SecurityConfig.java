package com.airconcepts.dashboard.security;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.airconcepts.dashboard.config.CorsProperties;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http, RoleLookup roles, ModulePermissionService permissions) throws Exception {
    return http
        // Bearer tokens only, no cookies, so CSRF does not apply.
        .csrf(csrf -> csrf.disable())
        .cors(Customizer.withDefaults())
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers("/actuator/health").permitAll()
            // QA-001 AC-4: exact path only. requestMatchers("/api/hello") does not match /api/hello/extra.
            .requestMatchers(HttpMethod.GET, "/api/hello").permitAll()
            .requestMatchers(HttpMethod.GET, "/api/v1/xero/callback").permitAll()
            // vWork webhooks carry no bearer token. The controller authenticates each request by its HMAC signature.
            .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/vwork").permitAll()
            .requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**").authenticated()
            .anyRequest().access((authentication, context) -> {
              var caller = authentication.get();
              if (caller == null || !(caller.getPrincipal() instanceof org.springframework.security.oauth2.jwt.Jwt jwt))
                return new org.springframework.security.authorization.AuthorizationDecision(false);
              var role = roles.findRole(jwt.getSubject()).orElse(null);
              if (role == null) return new org.springframework.security.authorization.AuthorizationDecision(false);
              if (role.fullAccess()) return new org.springframework.security.authorization.AuthorizationDecision(true);
              var request = context.getRequest();
              var requirement = RequestAccessPolicy.classify(request.getMethod(), request.getRequestURI().substring(request.getContextPath().length()));
              if (requirement == null) return new org.springframework.security.authorization.AuthorizationDecision(false);
              if (requirement.module().equals("bootstrap")) return new org.springframework.security.authorization.AuthorizationDecision(true);
              var user = new CurrentUser(jwt.getSubject(), role);
              // Reading the status needs the same grant as starting a sync.
              if (requirement.module().equals("sync"))
                return new org.springframework.security.authorization.AuthorizationDecision(RequestAccessPolicy.maySync(permissions, user));
              var effective = permissions.effective(user, requirement.module());
              boolean allowed = requirement.write() ? effective.allowsWrite() : effective.allowsRead();
              var cross = RequestAccessPolicy.crossModule(request.getMethod(), request.getRequestURI().substring(request.getContextPath().length()));
              if (allowed && cross != null) {
                var additional = permissions.effective(user, cross.module());
                allowed = cross.write() ? additional.allowsWrite() : additional.allowsRead();
              }
              return new org.springframework.security.authorization.AuthorizationDecision(allowed);
            }))
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
        .build();
  }

  @Bean
  CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
    CorsConfiguration configuration = new CorsConfiguration();
    configuration.setAllowedOrigins(properties.allowedOrigins());
    configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
    configuration.setExposedHeaders(List.of("Content-Disposition", "Retry-After", "X-Forecast-Reconciled", "X-Forecast-Generated-At", "X-Forecast-Warnings"));

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", configuration);
    return source;
  }
}
