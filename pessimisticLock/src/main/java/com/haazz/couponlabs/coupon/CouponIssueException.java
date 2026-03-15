package com.haazz.couponlabs.coupon;

public class CouponIssueException extends RuntimeException {

    private final CouponIssueError error;

    public CouponIssueException(CouponIssueError error) {
        super(error.getMessage());
        this.error = error;
    }

    public CouponIssueException(CouponIssueError error, Throwable cause) {
        super(error.getMessage(), cause);
        this.error = error;
    }

    public CouponIssueError getError() {
        return error;
    }
}
