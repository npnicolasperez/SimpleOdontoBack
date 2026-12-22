package com.simpleodonto.shared.security;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    /** Permiso que da el plan cuando incluye Finanzas (lo asigna JwtAuthenticationFilter). */
    public static final String FUNCION_FINANZAS = "FUNCION_FINANZAS";

    /**
     * Pantalla de Finanzas (el plan Inicial no la incluye). NO incluye lo que usa la consulta para
     * registrar el cobro (medios de pago, obras sociales, consultorios): eso está en todos los planes.
     */
    static final String[] RUTAS_FINANZAS = {
        "/api/finanzas/**", "/api/cobros-os", "/api/cobros-os/**", "/api/dashboard/ingresos-anuales",
    };

    /** Permiso que da el plan cuando incluye el editor de radiografías (módulo Estudios). */
    public static final String FUNCION_ESTUDIOS = "FUNCION_ESTUDIOS";

    /** Módulo Estudios (editor de radiografías). Los adjuntos de las consultas no son esto: están en todos los planes. */
    static final String[] RUTAS_ESTUDIOS = { "/api/estudios", "/api/estudios/**" };

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/error").permitAll()
                .requestMatchers(HttpMethod.GET,    "/api/especialidades/**").permitAll()
                .requestMatchers(HttpMethod.POST,   "/api/auth/google", "/api/auth/registro", "/api/auth/solicitar-guia").permitAll()
                .requestMatchers(HttpMethod.GET,    "/api/auth/invitacion/aprobar", "/api/auth/invitacion/rechazar").permitAll()
                .requestMatchers(HttpMethod.GET,    "/api/calendar/callback").permitAll()
                .requestMatchers(HttpMethod.GET,    "/api/planes/precios").permitAll()
                .requestMatchers(HttpMethod.PUT,    "/api/planes/precios").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST,   "/api/calendar/webhook").permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers(HttpMethod.POST,   "/api/auth/activar").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST,   "/api/especialidades").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/especialidades/**").hasRole("ADMIN")
                .requestMatchers(RUTAS_FINANZAS).hasAuthority(FUNCION_FINANZAS)
                .requestMatchers(RUTAS_ESTUDIOS).hasAuthority(FUNCION_ESTUDIOS)
                .anyRequest().authenticated())
            .exceptionHandling(e -> e
                .authenticationEntryPoint(authenticationEntryPoint())
                .accessDeniedHandler(accessDeniedHandler()))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public AuthenticationEntryPoint authenticationEntryPoint() {
        return (req, res, exc) -> {
            res.setStatus(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED);
            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
            res.getWriter().write("{\"error\":\"No autenticado\"}");
        };
    }

    @Bean
    public AccessDeniedHandler accessDeniedHandler() {
        return (req, res, exc) -> {
            String uri = req.getRequestURI();
            boolean finanzas = uri.startsWith("/api/finanzas") || uri.startsWith("/api/cobros-os")
                    || uri.equals("/api/dashboard/ingresos-anuales");
            res.setStatus(jakarta.servlet.http.HttpServletResponse.SC_FORBIDDEN);
            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
            res.setCharacterEncoding("UTF-8");
            boolean estudios = uri.startsWith("/api/estudios");
            res.getWriter().write(finanzas ? "{\"error\":\"Finanzas no está incluido en tu plan.\"}"
                    : estudios ? "{\"error\":\"El editor de radiografías no está incluido en tu plan.\"}"
                    : "{\"error\":\"Acceso denegado\"}");
        };
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(
            "http://localhost:5173",
            "http://localhost:4000",
            "https://holadocapp.com",
            "https://www.holadocapp.com",
            "https://simpleodonto-production.up.railway.app"
        ));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
