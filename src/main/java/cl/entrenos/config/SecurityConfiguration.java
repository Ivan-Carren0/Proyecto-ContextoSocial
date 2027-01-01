package cl.entrenos.config;

import cl.entrenos.account.security.AccountUserDetailsService;
import cl.entrenos.account.security.AccountTypeAuthenticationProvider;
import cl.entrenos.account.security.AuthRateLimitService;
import cl.entrenos.account.security.DatabaseSecurityContextRepository;
import cl.entrenos.account.security.LoginAccountTypeDetails;
import cl.entrenos.account.security.LoginAttemptLimitFilter;
import cl.entrenos.activity.web.ActivityDetailController;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;

@Configuration
@EnableConfigurationProperties(cl.entrenos.account.security.AuthRateLimitProperties.class)
public class SecurityConfiguration {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    AuthenticationProvider authenticationProvider(AccountUserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider delegate = new DaoAuthenticationProvider(userDetailsService);
        delegate.setPasswordEncoder(passwordEncoder);
        return new AccountTypeAuthenticationProvider(delegate);
    }

    @Bean
    CookieCsrfTokenRepository csrfTokenRepository(
            @Value("${server.servlet.session.cookie.secure:false}")
            boolean secureCookie) {

        CookieCsrfTokenRepository repository = new CookieCsrfTokenRepository();

        repository.setCookieCustomizer(cookie -> cookie.httpOnly(true)
                        .secure(secureCookie)
                        .sameSite("Lax")
                        .path("/")
        );
        return repository;
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthenticationProvider authenticationProvider,
            AuthRateLimitService rateLimitService,
            DatabaseSecurityContextRepository contextRepository,
            CookieCsrfTokenRepository csrfTokenRepository,
            RequestMappingHandlerMapping requestMappingHandlerMapping)
            throws Exception {

        http.authenticationProvider(authenticationProvider)
                .securityContext(context ->
                        context.securityContextRepository(contextRepository))
                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS))
                .requestCache(cache ->
                        cache.requestCache(new NullRequestCache()))
                .csrf(csrf ->
                        csrf.csrfTokenRepository(csrfTokenRepository)
                                .ignoringRequestMatchers(request ->
                                        HttpMethod.POST.matches(request.getMethod())
                                                && "/internal/jobs/activity-cancellation-notices"
                                                .equals(request.getRequestURI().substring(
                                                        request.getContextPath().length()))))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> {
                            if (isApiRequest(request)) {
                                writeApiError(response, HttpServletResponse.SC_UNAUTHORIZED,
                                        "AUTHENTICATION_REQUIRED", "Se requiere una sesión autenticada.");
                                return;
                            }
                            if (isActivityDetailHandler(request, requestMappingHandlerMapping)) {
                                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                                return;
                            }
                            response.sendRedirect(request.getContextPath() + "/login");
                        })
                        .accessDeniedHandler((request, response, exception) -> {
                            if (isApiRequest(request)) {
                                writeApiError(response, HttpServletResponse.SC_FORBIDDEN,
                                        "REQUEST_FORBIDDEN", "La solicitud fue rechazada por autorización o CSRF.");
                                return;
                            }
                            response.sendError(HttpServletResponse.SC_FORBIDDEN);
                        }))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                "/",
                                "/registro",
                                "/registro/**",
                                "/login",
                                "/recuperar-contrasena",
                                "/restablecer-contrasena",
                                "/css/**",
                                "/js/**",
                                "/error"
                        ).permitAll()

                        .requestMatchers(HttpMethod.POST,
                                "/internal/jobs/activity-cancellation-notices").permitAll()

                        .requestMatchers(HttpMethod.GET, "/actividades").permitAll()
                        .requestMatchers(new RegexRequestMatcher(
                                "^/actividades/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                                HttpMethod.GET.name())).permitAll()
                        .requestMatchers(HttpMethod.GET, "/personas/*/perfil").permitAll()
                        .requestMatchers(HttpMethod.GET, "/novedades").permitAll()
                        .requestMatchers("/organizaciones/novedades", "/organizaciones/novedades/**")
                        .hasRole("ORGANIZATION")
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .authenticationDetailsSource(LoginAccountTypeDetails::new)
                        .securityContextRepository(contextRepository)
                        .successHandler((request, response, authentication) -> {

                            rateLimitService.clearSuccessfulLogin(authentication.getName());

                            String destination = authentication
                                    .getAuthorities()
                                    .stream()
                                    .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"))
                                    ? "/admin/personas/revision"
                                    : "/cuenta/acceso";

                            response.sendRedirect(
                                    request.getContextPath() + destination
                            );
                        }).permitAll())
                .logout(logout ->
                        logout.logoutSuccessUrl("/login?logout").permitAll())

                .addFilterBefore(
                        new LoginAttemptLimitFilter(rateLimitService),
                        UsernamePasswordAuthenticationFilter.class)

                .headers(headers -> headers
                        .contentSecurityPolicy(policy ->
                                policy.policyDirectives(
                                        "default-src 'self'; "
                                                + "style-src 'self'; "
                                                + "img-src 'self' data:; "
                                                + "form-action 'self'; "
                                                + "object-src 'none'; "
                                                + "base-uri 'self'; "
                                                + "frame-ancestors 'none'"
                                ))

                        .frameOptions(frame -> frame.deny())

                        .referrerPolicy(referrer ->
                                referrer.policy(
                                        org.springframework.security.web.header.writers
                                                .ReferrerPolicyHeaderWriter
                                                .ReferrerPolicy.NO_REFERRER
                                ))
                );
        return http.build();
    }

    private static boolean isActivityDetailHandler(
            HttpServletRequest request,
            RequestMappingHandlerMapping handlerMapping) {

        String requestPath = request.getRequestURI().substring(request.getContextPath().length());
        if ("/actividades/guardadas".equals(requestPath)) {
            return false;
        }

        try {
            var handlerChain = handlerMapping.getHandler(request);
            return handlerChain != null
                    && handlerChain.getHandler() instanceof HandlerMethod handlerMethod
                    && handlerMethod.getBeanType() == ActivityDetailController.class;
        } catch (Exception exception) {
            return false;
        }
    }

    private static boolean isApiRequest(HttpServletRequest request) {
        String requestPath = request.getRequestURI().substring(request.getContextPath().length());
        return "/api".equals(requestPath) || requestPath.startsWith("/api/")
                || requestPath.startsWith("/internal/jobs/");
    }

    private static void writeApiError(HttpServletResponse response, int status, String code, String message)
            throws java.io.IOException {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json");
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
