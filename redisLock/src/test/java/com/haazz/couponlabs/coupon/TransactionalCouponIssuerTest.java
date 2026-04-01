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
import java.time.ZoneOffset;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class TransactionalCouponIssuerTest {

    CouponRepository couponRepository = mock(CouponRepository.class);
    CouponIssueRepository couponIssueRepository = mock(CouponIssueRepository.class);
    Clock clock = Clock.fixed(Instant.parse("2026-07-15T00:00:00Z"), ZoneOffset.UTC);
    TransactionalCouponIssuer issuer =
        new TransactionalCouponIssuer(couponRepository, couponIssueRepository, clock);
    Coupon coupon = mock(Coupon.class);

    @Test
    void convertsCouponMemberConstraintViolationToDuplicateIssue() {
        givenIssuableCoupon();
        ConstraintViolationException violation = mock(ConstraintViolationException.class);
        when(violation.getConstraintName())
            .thenReturn(CouponIssue.COUPON_MEMBER_UNIQUE_CONSTRAINT);
        DataIntegrityViolationException failure =
            new DataIntegrityViolationException("duplicate issue", violation);
        when(couponIssueRepository.saveAndFlush(any(CouponIssue.class))).thenThrow(failure);

        assertThatThrownBy(() -> issuer.issue("WELCOME", 1L))
            .isInstanceOfSatisfying(CouponIssueException.class, exception -> {
                assertThat(exception.getError()).isEqualTo(CouponIssueError.ALREADY_ISSUED);
                assertThat(exception.getCause()).isSameAs(failure);
            });
        verify(coupon, never()).issue();
    }

    @Test
    void doesNotConvertOtherIntegrityViolations() {
        givenIssuableCoupon();
        ConstraintViolationException violation = mock(ConstraintViolationException.class);
        when(violation.getConstraintName()).thenReturn("another_constraint");
        DataIntegrityViolationException failure =
            new DataIntegrityViolationException("other failure", violation);
        when(couponIssueRepository.saveAndFlush(any(CouponIssue.class))).thenThrow(failure);

        assertThatThrownBy(() -> issuer.issue("WELCOME", 1L)).isSameAs(failure);
        verify(coupon, never()).issue();
    }

    private void givenIssuableCoupon() {
        when(couponRepository.findIssuableByCode(any(), any())).thenReturn(Optional.of(coupon));
    }
}
