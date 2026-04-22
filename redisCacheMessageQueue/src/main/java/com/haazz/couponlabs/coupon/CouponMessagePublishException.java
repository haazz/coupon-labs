package com.haazz.couponlabs.coupon;

class CouponMessagePublishException extends RuntimeException {

    private final boolean definitelyNotPublished;

    CouponMessagePublishException(boolean definitelyNotPublished, Throwable cause) {
        super(cause);
        this.definitelyNotPublished = definitelyNotPublished;
    }

    boolean isDefinitelyNotPublished() {
        return definitelyNotPublished;
    }
}
