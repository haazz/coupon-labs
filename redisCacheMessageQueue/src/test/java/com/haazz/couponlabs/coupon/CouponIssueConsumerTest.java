package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class CouponIssueConsumerTest {

    TransactionalCouponIssuer issuer = mock(TransactionalCouponIssuer.class);
    CouponIssueConsumer consumer = new CouponIssueConsumer(issuer);
    CouponIssueRequested event = new CouponIssueRequested(
        "event-1", 1L, 2L, LocalDateTime.now());

    @Test
    void treatsDuplicateDeliveryAsSuccess() {
        doThrow(new CouponIssueException(CouponIssueError.ALREADY_ISSUED))
            .when(issuer).issue(event.couponId(), event.memberId(), event.issuedAt());

        assertThatCode(() -> consumer.consume(event)).doesNotThrowAnyException();
    }

    @Test
    void propagatesOtherFailuresForRetry() {
        RuntimeException failure = new RuntimeException("database unavailable");
        doThrow(failure).when(issuer)
            .issue(event.couponId(), event.memberId(), event.issuedAt());

        assertThatThrownBy(() -> consumer.consume(event)).isSameAs(failure);
    }
}
