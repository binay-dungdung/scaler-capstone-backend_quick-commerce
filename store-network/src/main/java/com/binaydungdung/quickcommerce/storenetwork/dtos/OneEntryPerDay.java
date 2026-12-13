package com.binaydungdung.quickcommerce.storenetwork.dtos;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** A list of opening hours may name each day of the week only once. Null entries are left to {@code @NotNull}. */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = OneEntryPerDay.Validator.class)
@interface OneEntryPerDay {

    String message() default "must name each day at most once";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<OneEntryPerDay, List<OpeningHoursRequest>> {

        @Override
        public boolean isValid(List<OpeningHoursRequest> hours, ConstraintValidatorContext context) {
            if (hours == null) {
                return true;
            }
            Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
            return hours.stream()
                    .filter(Objects::nonNull)
                    .map(OpeningHoursRequest::day)
                    .filter(Objects::nonNull)
                    .allMatch(days::add);
        }
    }
}