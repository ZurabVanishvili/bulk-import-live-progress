package dev.zurab.bulkimport.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Passwords of the demo users, supplied through the environment. */
@Validated
@ConfigurationProperties("app.security")
public record SecurityProperties(@NotBlank String userPassword, @NotBlank String adminPassword) {
}
