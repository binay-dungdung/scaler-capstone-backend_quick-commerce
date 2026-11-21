package com.binaydungdung.quickcommerce.identity.config;

import com.binaydungdung.quickcommerce.identity.security.JwtProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class IdentityConfiguration {
}