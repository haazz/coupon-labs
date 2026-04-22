package com.haazz.couponlabs.coupon;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class CouponIssueConsumer {

    private final TransactionalCouponIssuer transactionalCouponIssuer;

    public CouponIssueConsumer(TransactionalCouponIssuer transactionalCouponIssuer) {
        this.transactionalCouponIssuer = transactionalCouponIssuer;
    }

    @KafkaListener(
        topics = "${coupon.issue.topic}",
        concurrency = "${coupon.issue.consumer-concurrency}"
    )
    public void consume(CouponIssueRequested event) {
        try {
            transactionalCouponIssuer.issue(event.couponId(), event.memberId(), event.issuedAt());
        } catch (CouponIssueException exception) {
            if (exception.getError() != CouponIssueError.ALREADY_ISSUED) {
                throw exception;
            }
        }
    }
}
