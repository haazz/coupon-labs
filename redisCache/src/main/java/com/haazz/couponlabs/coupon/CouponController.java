package com.haazz.couponlabs.coupon;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/coupons")
public class CouponController {

    private final CouponService couponService;

    public CouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody CreateCouponRequest request) {
        Coupon coupon = couponService.create(request);
        return Map.of("couponId", coupon.getId(), "code", coupon.getCode());
    }

    @PostMapping("/{code}/issues")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> issue(@PathVariable String code,
                                     @Valid @RequestBody IssueCouponRequest request) {
        CouponIssue issue = couponService.issue(code, request.memberId());
        return Map.of("couponIssueId", issue.getId(), "memberId", issue.getMemberId());
    }
}
