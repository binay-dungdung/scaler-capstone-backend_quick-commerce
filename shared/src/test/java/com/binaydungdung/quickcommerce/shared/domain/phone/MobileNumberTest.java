package com.binaydungdung.quickcommerce.shared.domain.phone;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MobileNumberTest {

    @Test
    void anE164NumberIsKeptAsItIs() {
        assertThat(new MobileNumber("+919876543210").value()).isEqualTo("+919876543210");
        assertThat(new MobileNumber("+14155550123").value()).isEqualTo("+14155550123");
    }

    @Test
    void aNumberWithoutTheCountryCodeOrWithSpacesIsRefused() {
        for (String bad : new String[]{"9876543210", "+91 98765 43210", "+0919876543210", "+91987", "+9198765432101234",
                "+91-9876543210", ""}) {
            assertThatThrownBy(() -> new MobileNumber(bad)).as(bad)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("mobile number must be in E.164 form, such as +919876543210");
        }
    }

    @Test
    void onlyTheLastFourDigitsShowInLogs() {
        MobileNumber number = new MobileNumber("+919876543210");

        assertThat(number.masked()).isEqualTo("*********3210");
        assertThat(number).hasToString("*********3210");
    }
}
