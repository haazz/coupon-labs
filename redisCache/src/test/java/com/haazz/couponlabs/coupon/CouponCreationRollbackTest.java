package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

import com.haazz.couponlabs.IntegrationTestSupport;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class CouponCreationRollbackTest extends IntegrationTestSupport {

    @Autowired CouponService couponService;
    @Autowired CouponRepository couponRepository;
    @Autowired CouponIssueRepository couponIssueRepository;

    @MockitoBean CouponStock couponStock;

    @BeforeEach
    void setUp() {
        couponIssueRepository.deleteAll();
        couponRepository.deleteAll();
    }

    @Test
    void rollsBackCouponWhenStockInitializationFails() {
        CouponIssueException failure =
            new CouponIssueException(CouponIssueError.STOCK_SERVICE_UNAVAILABLE);
        doThrow(failure).when(couponStock).initialize(anyLong(), anyInt());
        LocalDateTime now = LocalDateTime.now();
        CreateCouponRequest request = new CreateCouponRequest(
            "가입 쿠폰", "WELCOME", 10, now.minusMinutes(1), now.plusDays(1));

        assertThatThrownBy(() -> couponService.create(request)).isSameAs(failure);

        assertThat(couponRepository.count()).isZero();
    }
}
