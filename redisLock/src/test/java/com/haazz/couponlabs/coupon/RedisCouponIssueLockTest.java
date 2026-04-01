package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

class RedisCouponIssueLockTest {

    RedissonClient redissonClient = mock(RedissonClient.class);
    RLock lock = mock(RLock.class);
    RedisCouponIssueLock couponIssueLock = new RedisCouponIssueLock(redissonClient);

    @Test
    void waitsForLockAndReleasesIt() {
        when(redissonClient.getLock("coupon:issue:lock:WELCOME")).thenReturn(lock);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        try (CouponIssueLock.LockHandle ignored = couponIssueLock.acquire("WELCOME")) {
            verify(lock).lock();
        }

        verify(lock).unlock();
    }

    @Test
    void failsClosedWhenRedisIsUnavailable() {
        when(redissonClient.getLock("coupon:issue:lock:WELCOME"))
            .thenThrow(new IllegalStateException("redis unavailable"));

        assertThatThrownBy(() -> couponIssueLock.acquire("WELCOME"))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.LOCK_SERVICE_UNAVAILABLE));
    }
}
