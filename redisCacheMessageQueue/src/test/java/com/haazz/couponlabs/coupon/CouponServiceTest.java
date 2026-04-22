package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazz.couponlabs.IntegrationTestSupport;
import java.time.Duration;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CouponServiceTest extends IntegrationTestSupport {

    @Autowired CouponService couponService;
    @Autowired CouponRepository couponRepository;
    @Autowired CouponIssueRepository couponIssueRepository;
    @Autowired CouponStock couponStock;

    @BeforeEach
    void setUp() {
        couponIssueRepository.deleteAll();
        couponRepository.deleteAll();
    }

    @Test
    void acceptsIssueAndStoresItAsynchronously() {
        Coupon coupon = createCoupon("WELCOME", 2);

        CouponIssueAccepted accepted = couponService.issue(" welcome ", 1L);

        assertThat(accepted.eventId()).isNotBlank();
        assertThat(accepted.memberId()).isEqualTo(1L);
        assertThat(couponStock.getRemaining(coupon.getId())).isEqualTo(1);
        awaitIssueCount(1);
    }

    @Test
    void rejectsDuplicateBeforePublishingAnotherMessage() {
        Coupon coupon = createCoupon("DUPLICATE", 2);
        couponService.issue("DUPLICATE", 1L);

        assertThatThrownBy(() -> couponService.issue("DUPLICATE", 1L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.ALREADY_ISSUED));
        assertThat(couponStock.getRemaining(coupon.getId())).isEqualTo(1);
        awaitIssueCount(1);
    }

    @Test
    void rejectsRequestBeyondAvailableStock() {
        Coupon coupon = createCoupon("LIMITED", 1);
        couponService.issue("LIMITED", 1L);

        assertThatThrownBy(() -> couponService.issue("LIMITED", 2L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.ISSUE_LIMIT_EXCEEDED));
        assertThat(couponStock.getRemaining(coupon.getId())).isZero();
        awaitIssueCount(1);
    }

    private Coupon createCoupon(String code, int maxIssuedCount) {
        LocalDateTime now = LocalDateTime.now();
        return couponService.create(new CreateCouponRequest(
            "테스트 쿠폰", code, maxIssuedCount,
            now.minusMinutes(1), now.plusDays(1)));
    }

    private void awaitIssueCount(long expected) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            if (couponIssueRepository.count() == expected) {
                return;
            }
            try {
                Thread.sleep(50L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for coupon issues", exception);
            }
        }
        assertThat(couponIssueRepository.count()).isEqualTo(expected);
    }
}
