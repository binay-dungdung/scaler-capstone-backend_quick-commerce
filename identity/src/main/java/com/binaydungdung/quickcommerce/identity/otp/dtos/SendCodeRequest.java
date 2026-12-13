package com.binaydungdung.quickcommerce.identity.otp.dtos;

import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record SendCodeRequest(
        @Schema(requiredMode = REQUIRED, example = "+919876543210",
                description = "E.164: a plus sign, the country code and the number, with no spaces")
        @NotNull @Pattern(regexp = MobileNumber.E164_PATTERN, message = "must be in E.164 form, such as +919876543210")
        String mobileNumber
) {

    public MobileNumber number() {
        return new MobileNumber(mobileNumber);
    }
}
