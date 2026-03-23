package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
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
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;

class TransactionalCouponIssuerTest {

    CouponRepository couponRepository = mock(CouponRepository.class);
    CouponIssueRepository couponIssueRepository = mock(CouponIssueRepository.class);
    Clock clock = Clock.fixed(Instant.parse("2026-07-15T00:00:00Z"), ZoneOffset.UTC);
    TransactionalCouponIssuer issuer =
        new TransactionalCouponIssuer(couponRepository, couponIssueRepository, clock);
    Coupon coupon = mock(Coupon.class);

    @Test
    void issuesCouponAfterIncreasingCount() {
        givenIssuableCoupon();
        when(couponRepository.increaseIssuedCountIfAvailable(1L)).thenReturn(1);
        when(couponIssueRepository.saveAndFlush(any(CouponIssue.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        CouponIssue issue = issuer.issue("WELCOME", 1L);

        assertThat(issue.getMemberId()).isEqualTo(1L);
        InOrder operationOrder = inOrder(couponRepository, couponIssueRepository);
        operationOrder.verify(couponRepository).increaseIssuedCountIfAvailable(1L);
        operationOrder.verify(couponIssueRepository).saveAndFlush(any(CouponIssue.class));
    }

    @Test
    void rejectsIssueWhenConditionalUpdateChangesNoRows() {
        givenIssuableCoupon();
        when(couponRepository.increaseIssuedCountIfAvailable(1L)).thenReturn(0);

        assertThatThrownBy(() -> issuer.issue("WELCOME", 1L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.ISSUE_LIMIT_EXCEEDED));

        verify(couponIssueRepository, never()).saveAndFlush(any(CouponIssue.class));
    }

    @Test
    void convertsCouponMemberConstraintViolationToDuplicateIssue() {
        givenIssuableCoupon();
        when(couponRepository.increaseIssuedCountIfAvailable(1L)).thenReturn(1);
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
    }

    @Test
    void doesNotConvertOtherIntegrityViolations() {
        givenIssuableCoupon();
        when(couponRepository.increaseIssuedCountIfAvailable(1L)).thenReturn(1);
        ConstraintViolationException violation = mock(ConstraintViolationException.class);
        when(violation.getConstraintName()).thenReturn("another_constraint");
        DataIntegrityViolationException failure =
            new DataIntegrityViolationException("other failure", violation);
        when(couponIssueRepository.saveAndFlush(any(CouponIssue.class))).thenThrow(failure);

        assertThatThrownBy(() -> issuer.issue("WELCOME", 1L)).isSameAs(failure);
    }

    private void givenIssuableCoupon() {
        when(couponRepository.findIssuableByCode(any(), any())).thenReturn(Optional.of(coupon));
        when(coupon.getId()).thenReturn(1L);
    }
}
