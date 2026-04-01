package com.haazz.couponlabs.coupon;

import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class RedisCouponIssueLock implements CouponIssueLock {

    private static final Logger log = LoggerFactory.getLogger(RedisCouponIssueLock.class);
    private static final String KEY_PREFIX = "coupon:issue:lock:";

    private final RedissonClient redissonClient;

    public RedisCouponIssueLock(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    @Override
    public LockHandle acquire(String couponCode) {
        try {
            RLock lock = redissonClient.getLock(KEY_PREFIX + couponCode);
            lock.lock();
            return () -> release(lock, couponCode);
        } catch (RuntimeException exception) {
            throw new CouponIssueException(CouponIssueError.LOCK_SERVICE_UNAVAILABLE, exception);
        }
    }

    private void release(RLock lock, String couponCode) {
        try {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        } catch (RuntimeException exception) {
            log.error("Failed to release coupon issue lock for code {}", couponCode, exception);
        }
    }
}
