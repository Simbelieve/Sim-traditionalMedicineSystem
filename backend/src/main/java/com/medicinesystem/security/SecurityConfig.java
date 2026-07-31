package com.medicinesystem.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicinesystem.common.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter) {
        this.jwtAuthFilter = jwtAuthFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // ====== 1. 公开接口 ======
                .requestMatchers("/api/health").permitAll()
                .requestMatchers("/api/auth/login").permitAll()
                .requestMatchers("/api/auth/register").permitAll()
                .requestMatchers("/ws/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/kb/articles/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/graph/**").permitAll()

                // ====== 2. 医生专用（文章管理） ======
                .requestMatchers(HttpMethod.POST, "/api/kb/articles/**").hasRole("DOCTOR")
                .requestMatchers(HttpMethod.PUT, "/api/kb/articles/**").hasRole("DOCTOR")
                .requestMatchers(HttpMethod.DELETE, "/api/kb/articles/**").hasRole("DOCTOR")

                // ====== 3. 患者专用 ======
                .requestMatchers("/api/health-profile/**").hasAnyRole("PATIENT", "DOCTOR")
                .requestMatchers("/api/pay/**").hasRole("PATIENT")

                // ====== 4. 需登录（患者/医生均可） ======
                .requestMatchers("/api/rag/**").authenticated()
                .requestMatchers("/api/ai/**").authenticated()
                .requestMatchers("/api/graph/**").authenticated()
                .requestMatchers("/api/recommend/**").authenticated()
                .requestMatchers("/api/medical/**").authenticated()
                .requestMatchers("/api/kb/events").authenticated()
                .requestMatchers("/api/kb/comments/**").authenticated()
                .requestMatchers("/api/kb/favorites/**").authenticated()
                .requestMatchers("/api/prescriptions/**").authenticated()
                .requestMatchers("/api/auth/logout").authenticated()
                .requestMatchers("/api/auth/current").authenticated()

                // ====== 兜底 ======
                .anyRequest().authenticated()
            )
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setContentType("application/json;charset=UTF-8");
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    ObjectMapper mapper = new ObjectMapper();
                    mapper.writeValue(response.getWriter(),
                            ApiResponse.error("UNAUTHORIZED", "请先登录"));
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setContentType("application/json;charset=UTF-8");
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    ObjectMapper mapper = new ObjectMapper();
                    mapper.writeValue(response.getWriter(),
                            ApiResponse.error("FORBIDDEN", "权限不足"));
                })
            )
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()));

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOriginPatterns(List.of("*"));
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }
}
