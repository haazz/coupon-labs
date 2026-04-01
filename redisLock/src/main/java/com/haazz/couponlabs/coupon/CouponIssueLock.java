package com.haazz.couponlabs.coupon;

public interface CouponIssueLock {

    LockHandle acquire(String couponCode);

    interface LockHandle extends AutoCloseable {

        @Override
        void close();
    }
}
