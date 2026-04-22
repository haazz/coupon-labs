package com.haazz.couponlabs.coupon;

import org.springframework.http.HttpStatus;

public enum CouponIssueError {
    COUPON_NOT_FOUND(HttpStatus.NOT_FOUND, "발급 가능한 쿠폰을 찾을 수 없습니다."),
    ALREADY_ISSUED(HttpStatus.CONFLICT, "이미 발급받은 쿠폰입니다."),
    ISSUE_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "쿠폰 발급 한도를 초과했습니다."),
    STOCK_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "쿠폰 재고 서비스를 사용할 수 없습니다."),
    MESSAGE_QUEUE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "쿠폰 발급 요청을 전달할 수 없습니다."),
    MESSAGE_QUEUE_RESULT_UNKNOWN(HttpStatus.SERVICE_UNAVAILABLE, "쿠폰 발급 요청의 전달 결과를 확인할 수 없습니다.");

    private final HttpStatus status;
    private final String message;

    CouponIssueError(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }
}
