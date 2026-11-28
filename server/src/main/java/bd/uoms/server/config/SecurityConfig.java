package bd.uoms.server.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http) throws Exception {
        return http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/sync/events").hasAuthority("SCOPE_sync:write")
                .requestMatchers(HttpMethod.GET, "/api/v1/bootstrap", "/api/v1/sync/changes", "/api/v1/sync/transfers").hasAuthority("SCOPE_sync:read")
                .requestMatchers("/api/v1/admin/devices/**").hasAuthority("SCOPE_devices:admin")
                .requestMatchers("/api/v1/admin/branches/*/cash-opening").hasAuthority("SCOPE_finance:opening")
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
            .build();
    }
}
