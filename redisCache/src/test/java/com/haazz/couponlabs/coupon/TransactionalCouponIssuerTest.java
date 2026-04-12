package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class TransactionalCouponIssuerTest {

    CouponRepository couponRepository = mock(CouponRepository.class);
    CouponIssueRepository couponIssueRepository = mock(CouponIssueRepository.class);
    TransactionalCouponIssuer issuer =
        new TransactionalCouponIssuer(couponRepository, couponIssueRepository);
    Coupon coupon = mock(Coupon.class);

    @Test
    void insertsIssueWithoutUpdatingCoupon() {
        when(couponRepository.getReferenceById(1L)).thenReturn(coupon);
        when(couponIssueRepository.saveAndFlush(any(CouponIssue.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        CouponIssue issue = issuer.issue(1L, 2L, LocalDateTime.now());

        assertThat(issue.getMemberId()).isEqualTo(2L);
    }

    @Test
    void convertsCouponMemberConstraintViolationToDuplicateIssue() {
        when(couponRepository.getReferenceById(1L)).thenReturn(coupon);
        ConstraintViolationException violation = mock(ConstraintViolationException.class);
        when(violation.getConstraintName())
            .thenReturn(CouponIssue.COUPON_MEMBER_UNIQUE_CONSTRAINT);
        DataIntegrityViolationException failure =
            new DataIntegrityViolationException("duplicate issue", violation);
        when(couponIssueRepository.saveAndFlush(any(CouponIssue.class))).thenThrow(failure);

        assertThatThrownBy(() -> issuer.issue(1L, 2L, LocalDateTime.now()))
            .isInstanceOfSatisfying(CouponIssueException.class, exception -> {
                assertThat(exception.getError()).isEqualTo(CouponIssueError.ALREADY_ISSUED);
                assertThat(exception.getCause()).isSameAs(failure);
            });
    }

    @Test
    void doesNotConvertOtherIntegrityViolations() {
        when(couponRepository.getReferenceById(1L)).thenReturn(coupon);
        ConstraintViolationException violation = mock(ConstraintViolationException.class);
        when(violation.getConstraintName()).thenReturn("another_constraint");
        DataIntegrityViolationException failure =
            new DataIntegrityViolationException("other failure", violation);
        when(couponIssueRepository.saveAndFlush(any(CouponIssue.class))).thenThrow(failure);

        assertThatThrownBy(() -> issuer.issue(1L, 2L, LocalDateTime.now())).isSameAs(failure);
    }
}
