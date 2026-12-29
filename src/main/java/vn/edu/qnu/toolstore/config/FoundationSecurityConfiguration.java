package vn.edu.qnu.toolstore.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class FoundationSecurityConfiguration {

    // Temporary fail-closed chain. ACC will implement the actual authentication
    // and authorization rules. Never allow unfinished business endpoints.
    @Bean
    SecurityFilterChain toolStoreSecurity(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/css/**", "/webjars/bootstrap/5.3.8/**").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/", "/css/**", "/webjars/bootstrap/5.3.8/**").permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
