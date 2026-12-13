package com.binaydungdung.quickcommerce.identity.configs;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IdentityConfigurationTest {

    @Test
    void jwtAuthenticationConverterShouldMapRolesClaimToAuthoritiesAndAccountToPrincipal() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("6f1c2d3e-0000-4000-8000-000000000001")
                .claim("roles", List.of("CUSTOMER", "PLATFORM_ADMIN"))
                .build();

        AbstractAuthenticationToken authentication =
                new IdentityConfiguration().accessTokenAuthenticationConverter().convert(jwt);

        assertThat(authentication.getName()).isEqualTo("6f1c2d3e-0000-4000-8000-000000000001");
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_CUSTOMER", "ROLE_PLATFORM_ADMIN");
    }
}
