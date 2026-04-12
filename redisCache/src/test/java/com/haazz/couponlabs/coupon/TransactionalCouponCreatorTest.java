package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class TransactionalCouponCreatorTest {

    CouponRepository couponRepository = mock(CouponRepository.class);
    CouponStock couponStock = mock(CouponStock.class);
    TransactionalCouponCreator creator =
        new TransactionalCouponCreator(couponRepository, couponStock);

    @Test
    void propagatesStockInitializationFailure() {
        Coupon coupon = mock(Coupon.class);
        when(couponRepository.saveAndFlush(any(Coupon.class))).thenReturn(coupon);
        when(coupon.getId()).thenReturn(1L);
        when(coupon.getMaxIssuedCount()).thenReturn(10);
        CouponIssueException failure =
            new CouponIssueException(CouponIssueError.STOCK_SERVICE_UNAVAILABLE);
        org.mockito.Mockito.doThrow(failure).when(couponStock).initialize(1L, 10);
        LocalDateTime now = LocalDateTime.now();
        CreateCouponRequest request = new CreateCouponRequest(
            "coupon", "welcome", 10, now.minusMinutes(1), now.plusDays(1));

        assertThatThrownBy(() -> creator.create(request, "WELCOME")).isSameAs(failure);

        verify(couponRepository).saveAndFlush(any(Coupon.class));
        verify(couponStock).initialize(1L, 10);
    }
}
