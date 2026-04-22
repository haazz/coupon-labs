package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CouponServicePublishFailureTest {

    CouponRepository couponRepository = mock(CouponRepository.class);
    TransactionalCouponCreator creator = mock(TransactionalCouponCreator.class);
    CouponStock couponStock = mock(CouponStock.class);
    CouponIssuePublisher publisher = mock(CouponIssuePublisher.class);
    Clock clock = Clock.fixed(Instant.parse("2026-07-15T00:00:00Z"), ZoneOffset.UTC);
    CouponService service = new CouponService(
        couponRepository, creator, couponStock, publisher, clock);
    Coupon coupon = mock(Coupon.class);

    @Test
    void releasesStockWhenMessageWasDefinitelyNotPublished() {
        prepareAcquisition();
        org.mockito.Mockito.doThrow(new CouponMessagePublishException(true,
            new RuntimeException("serialization failure")))
            .when(publisher).publish(any(CouponIssueRequested.class));

        assertThatThrownBy(() -> service.issue(" welcome ", 2L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.MESSAGE_QUEUE_UNAVAILABLE));

        verify(couponStock).release(1L, 2L);
    }

    @Test
    void keepsStockWhenPublishResultIsUnknown() {
        prepareAcquisition();
        org.mockito.Mockito.doThrow(new CouponMessagePublishException(false,
            new RuntimeException("timeout")))
            .when(publisher).publish(any(CouponIssueRequested.class));

        assertThatThrownBy(() -> service.issue("WELCOME", 2L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.MESSAGE_QUEUE_RESULT_UNKNOWN));

        verify(couponStock, never()).release(1L, 2L);
    }

    private void prepareAcquisition() {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), clock.getZone());
        when(couponRepository.findIssuableByCode("WELCOME", now))
            .thenReturn(Optional.of(coupon));
        when(coupon.getId()).thenReturn(1L);
        when(couponStock.acquire(1L, 2L)).thenReturn(CouponStockAcquisition.ACQUIRED);
    }
}
