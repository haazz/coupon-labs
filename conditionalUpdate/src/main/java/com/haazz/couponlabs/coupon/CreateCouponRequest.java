package com.haazz.couponlabs.coupon;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public record CreateCouponRequest(
    @NotBlank String name,
    @NotBlank String code,
    @Min(1) int maxIssuedCount,
    @NotNull LocalDateTime startAt,
    @NotNull @Future LocalDateTime endAt
) {
    @AssertTrue(message = "endAt은 startAt보다 이후여야 합니다.")
    public boolean isPeriodValid() {
        return startAt == null || endAt == null || endAt.isAfter(startAt);
    }
}
