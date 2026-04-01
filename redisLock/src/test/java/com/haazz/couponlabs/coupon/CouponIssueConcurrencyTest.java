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
    @Autowired CouponIssueLock couponIssueLock;
    @Autowired CouponRepository couponRepository;
    @Autowired CouponIssueRepository couponIssueRepository;

    @BeforeEach
    void setUp() {
        couponIssueRepository.deleteAll();
        couponRepository.deleteAll();
    }

    @Test
    void issuesOnlyAvailableQuantityUnderConcurrency() throws Exception {
        createCoupon("LIMITED", 20);

        int successes = runConcurrently(50, index ->
            issueAndReportSuccess("LIMITED", (long) index + 1));

        assertThat(successes).isEqualTo(20);
        assertThat(couponRepository.findAll().get(0).getIssuedCount()).isEqualTo(20);
        assertThat(couponIssueRepository.count()).isEqualTo(20);
    }

    @Test
    void issuesOnceForConcurrentRequestsFromSameMember() throws Exception {
        createCoupon("DUPLICATE", 20);

        int successes = runConcurrently(20, index ->
            issueAndReportSuccess("DUPLICATE", 1L));

        assertThat(successes).isEqualTo(1);
        assertThat(couponRepository.findAll().get(0).getIssuedCount()).isEqualTo(1);
        assertThat(couponIssueRepository.count()).isEqualTo(1);
    }

    @Test
    void releasesLockAfterTransactionalFailure() {
        createCoupon("ROLLBACK", 2);
        couponService.issue("ROLLBACK", 1L);

        assertThat(issueAndReportSuccess("ROLLBACK", 1L)).isFalse();
        assertThat(issueAndReportSuccess("ROLLBACK", 2L)).isTrue();
        assertThat(couponRepository.findAll().get(0).getIssuedCount()).isEqualTo(2);
        assertThat(couponIssueRepository.count()).isEqualTo(2);
    }

    @Test
    void differentCouponsDoNotBlockEachOther() throws Exception {
        createCoupon("COUPON-A", 1);
        createCoupon("COUPON-B", 1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch lockAcquired = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        try {
            Future<?> lockHolder = executor.submit(() -> {
                try (CouponIssueLock.LockHandle ignored = couponIssueLock.acquire("COUPON-A")) {
                    lockAcquired.countDown();
                    releaseLock.await();
                }
                return null;
            });
            lockAcquired.await();

            CouponIssue issue = couponService.issue("COUPON-B", 1L);

            assertThat(issue.getId()).isNotNull();
            releaseLock.countDown();
            lockHolder.get();
        } finally {
            releaseLock.countDown();
            executor.shutdownNow();
        }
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

    private void createCoupon(String code, int maxIssuedCount) {
        LocalDateTime now = LocalDateTime.now();
        couponService.create(new CreateCouponRequest(
            "테스트 쿠폰", code, maxIssuedCount, now.minusMinutes(1), now.plusDays(1)));
    }

    @FunctionalInterface
    private interface IssueCall {
        boolean issue(int index);
    }
}
