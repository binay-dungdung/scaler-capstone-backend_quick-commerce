package com.binaydungdung.quickcommerce.identity.otp.dtos;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginCommand;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record OtpLoginRequest(
        @Schema(requiredMode = REQUIRED, example = "+919876543210")
        @NotNull @Pattern(regexp = MobileNumber.E164_PATTERN, message = "must be in E.164 form, such as +919876543210")
        String mobileNumber,
        @Schema(requiredMode = REQUIRED, example = "041977", description = "The six digits from the SMS")
        @NotNull @Pattern(regexp = "^[0-9]{6}$", message = "must be six digits") String code,
        @Schema(example = "Binay", description = "Needed only to sign up, when no account has the number. Without it, "
            + "a right code for such a number gets DISPLAY_NAME_REQUIRED and keeps working")
        @Size(max = 100) String displayName
) {

    public MobileNumber number() {
        return new MobileNumber(mobileNumber);
    }

    public OtpLoginCommand toCommand(ClientInfo client) {
        return new OtpLoginCommand(number(), code, displayName, client);
    }
}
