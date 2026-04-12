package com.haazz.couponlabs.coupon;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record IssueCouponRequest(@NotNull @Positive Long memberId) {
}
