package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazz.couponlabs.IntegrationTestSupport;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CouponIssueConcurrencyTest extends IntegrationTestSupport {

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
    void issuesOnlyAvailableQuantityUnderConcurrency() throws Exception {
        Coupon coupon = createCoupon("LIMITED", 20);

        int successes = runConcurrently(100, index ->
            issueAndReportSuccess("LIMITED", (long) index + 1));

        assertThat(successes).isEqualTo(20);
        assertThat(couponStock.getRemaining(coupon.getId())).isZero();
        assertThat(couponIssueRepository.count()).isEqualTo(20);
    }

    @Test
    void issuesOnceForConcurrentRequestsFromSameMember() throws Exception {
        Coupon coupon = createCoupon("DUPLICATE", 20);

        int successes = runConcurrently(20, index ->
            issueAndReportSuccess("DUPLICATE", 1L));

        assertThat(successes).isEqualTo(1);
        assertThat(couponStock.getRemaining(coupon.getId())).isEqualTo(19);
        assertThat(couponIssueRepository.count()).isEqualTo(1);
    }

    @Test
    void issuesDifferentCouponsIndependently() throws Exception {
        Coupon couponA = createCoupon("COUPON-A", 10);
        Coupon couponB = createCoupon("COUPON-B", 10);

        int successes = runConcurrently(40, index -> {
            String code = index % 2 == 0 ? "COUPON-A" : "COUPON-B";
            return issueAndReportSuccess(code, (long) index + 1);
        });

        assertThat(successes).isEqualTo(20);
        assertThat(couponStock.getRemaining(couponA.getId())).isZero();
        assertThat(couponStock.getRemaining(couponB.getId())).isZero();
        assertThat(couponIssueRepository.count()).isEqualTo(20);
    }

    private int runConcurrently(int requestCount, IssueCall issueCall) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(requestCount);
        CountDownLatch ready = new CountDownLatch(requestCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < requestCount; index++) {
                int requestIndex = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return issueCall.issue(requestIndex);
                }));
            }
            ready.await();
            start.countDown();

            int successes = 0;
            for (Future<Boolean> future : futures) {
                if (future.get()) {
                    successes++;
                }
            }
            return successes;
        } finally {
            executor.shutdownNow();
        }
    }

    private boolean issueAndReportSuccess(String code, Long memberId) {
        try {
            couponService.issue(code, memberId);
            return true;
        } catch (CouponIssueException exception) {
            return false;
        }
    }

    private Coupon createCoupon(String code, int maxIssuedCount) {
        LocalDateTime now = LocalDateTime.now();
        return couponService.create(new CreateCouponRequest(
            "테스트 쿠폰", code, maxIssuedCount,
            now.minusMinutes(1), now.plusDays(1)));
    }

    @FunctionalInterface
    private interface IssueCall {
        boolean issue(int index);
    }
}
