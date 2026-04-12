package com.haazz.couponlabs.coupon;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(CouponIssueException.class)
    public ResponseEntity<Map<String, String>> handle(CouponIssueException exception) {
        CouponIssueError error = exception.getError();
        return ResponseEntity.status(error.getStatus())
            .body(Map.of("code", error.name(), "message", error.getMessage()));
    }
}
