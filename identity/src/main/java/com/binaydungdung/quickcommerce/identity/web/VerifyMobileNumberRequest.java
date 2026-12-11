package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.MobileNumber;
import com.binaydungdung.quickcommerce.identity.api.VerifyMobileNumberCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record VerifyMobileNumberRequest(
        @Schema(requiredMode = REQUIRED, example = "+919876543210")
        @NotNull @Pattern(regexp = MobileNumber.E164_PATTERN, message = "must be in E.164 form, such as +919876543210")
        String mobileNumber,
        @Schema(requiredMode = REQUIRED, example = "041977", description = "The six digits from the SMS")
        @NotNull @Pattern(regexp = "^[0-9]{6}$", message = "must be six digits") String code
) {

    MobileNumber number() {
        return new MobileNumber(mobileNumber);
    }

    VerifyMobileNumberCommand toCommand(AccountId accountId) {
        return new VerifyMobileNumberCommand(accountId, number(), code);
    }
}
