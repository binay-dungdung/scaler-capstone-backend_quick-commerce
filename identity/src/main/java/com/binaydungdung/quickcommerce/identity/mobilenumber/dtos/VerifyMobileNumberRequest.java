package com.binaydungdung.quickcommerce.identity.mobilenumber.dtos;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.VerifyMobileNumberCommand;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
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

    public MobileNumber number() {
        return new MobileNumber(mobileNumber);
    }

    public VerifyMobileNumberCommand toCommand(AccountId accountId) {
        return new VerifyMobileNumberCommand(accountId, number(), code);
    }
}
