package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazz.couponlabs.IntegrationTestSupport;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CouponStockTest extends IntegrationTestSupport {

    private static final AtomicLong IDS = new AtomicLong(1_000_000L);

    @Autowired CouponStock couponStock;

    Long couponId = IDS.incrementAndGet();

    @AfterEach
    void cleanUp() {
        couponStock.delete(couponId);
    }

    @Test
    void initializesAndAcquiresStock() {
        couponStock.initialize(couponId, 2);

        assertThat(couponStock.acquire(couponId, 1L))
            .isEqualTo(CouponStockAcquisition.ACQUIRED);
        assertThat(couponStock.getRemaining(couponId)).isEqualTo(1);
        assertThat(couponStock.acquire(couponId, 1L))
            .isEqualTo(CouponStockAcquisition.ALREADY_ISSUED);
        assertThat(couponStock.acquire(couponId, 2L))
            .isEqualTo(CouponStockAcquisition.ACQUIRED);
        assertThat(couponStock.acquire(couponId, 3L))
            .isEqualTo(CouponStockAcquisition.SOLD_OUT);
        assertThat(couponStock.getRemaining(couponId)).isZero();
    }

    @Test
    void rejectsDuplicateInitializationWithoutResettingStock() {
        couponStock.initialize(couponId, 2);
        couponStock.acquire(couponId, 1L);

        assertThatThrownBy(() -> couponStock.initialize(couponId, 2))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.STOCK_SERVICE_UNAVAILABLE));
        assertThat(couponStock.getRemaining(couponId)).isEqualTo(1);
    }

    @Test
    void releasesAcquisitionOnlyOnce() {
        couponStock.initialize(couponId, 1);
        couponStock.acquire(couponId, 1L);

        couponStock.release(couponId, 1L);
        couponStock.release(couponId, 1L);

        assertThat(couponStock.getRemaining(couponId)).isEqualTo(1);
        assertThat(couponStock.acquire(couponId, 1L))
            .isEqualTo(CouponStockAcquisition.ACQUIRED);
    }

    @Test
    void reportsMissingStock() {
        assertThat(couponStock.acquire(couponId, 1L))
            .isEqualTo(CouponStockAcquisition.STOCK_NOT_INITIALIZED);
    }
}
