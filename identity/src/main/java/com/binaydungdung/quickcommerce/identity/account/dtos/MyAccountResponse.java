package com.binaydungdung.quickcommerce.identity.account.dtos;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** What the app shows about the signed-in account. Roles are sorted by name, so the answer does not change. */
public record MyAccountResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(example = "binay@example.com", nullable = true,
            description = "Null for an account signed up with a mobile number alone") String email,
        @Schema(requiredMode = REQUIRED, example = "Binay") String displayName,
        @Schema(example = "+919876543210", nullable = true,
            description = "The verified mobile number for OTP login; null until one is added") String mobileNumber,
        @Schema(requiredMode = REQUIRED, description = "The roles the account has now; the access token can lag "
            + "behind until the app refreshes it") List<Role> roles,
        @Schema(requiredMode = REQUIRED) Instant createdAt
) {

    public static MyAccountResponse of(AccountDetails account) {
        return new MyAccountResponse(account.id().value(), account.email(), account.displayName(),
                account.mobileNumber(), account.roles().stream().sorted(Comparator.comparing(Role::name)).toList(),
                account.createdAt());
    }
}
