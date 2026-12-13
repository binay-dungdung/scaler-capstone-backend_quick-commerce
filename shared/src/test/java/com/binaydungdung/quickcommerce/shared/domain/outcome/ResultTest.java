package com.binaydungdung.quickcommerce.shared.domain.outcome;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ResultTest {

    @Test
    void foldWhenSuccessShouldUseSuccessBranch() {
        Result<String, Integer> result = Result.success("ok");

        String folded = result.fold(value -> "success:" + value, reason -> "failure:" + reason);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.isFailure()).isFalse();
        assertThat(folded).isEqualTo("success:ok");
    }

    @Test
    void foldWhenFailureShouldUseFailureBranch() {
        Result<String, Integer> result = Result.failure(404);

        String folded = result.fold(value -> "success:" + value, reason -> "failure:" + reason);

        assertThat(result.isFailure()).isTrue();
        assertThat(result.isSuccess()).isFalse();
        assertThat(folded).isEqualTo("failure:404");
    }
}