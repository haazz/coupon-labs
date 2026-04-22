package com.haazz.couponlabs.coupon;

import java.time.LocalDateTime;

public record CouponIssueRequested(
    String eventId,
    Long couponId,
    Long memberId,
    LocalDateTime issuedAt
) {
}
