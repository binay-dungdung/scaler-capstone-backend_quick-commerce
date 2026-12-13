package com.binaydungdung.quickcommerce.shared.domain.outcome;

import java.util.function.Function;

public sealed interface Result<S, F> {

    static <S, F> Result<S, F> success(S value) {
        return new Success<>(value);
    }
    static <S, F> Result<S, F> failure(F reason) {
        return new Failure<>(reason);
    }

    default boolean isSuccess() {
        return this instanceof Success<S, F>;
    }

    default boolean isFailure() {
        return this instanceof Failure<S, F>;
    }

    default <R> R fold(Function<S, R> onSuccess, Function<F, R> onFailure) {
        if (this instanceof Success<S, F> success) {
            return onSuccess.apply(success.value());
        }
        if (this instanceof Failure<S, F> failure) {
            return onFailure.apply(failure.reason());
        }
        throw new IllegalStateException("Result has only Success and Failure");
    }

    record Success<S, F>(S value) implements Result<S, F> {
    }

    record Failure<S, F>(F reason) implements Result<S, F> {
    }
}