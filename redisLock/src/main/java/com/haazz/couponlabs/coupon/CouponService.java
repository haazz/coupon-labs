package com.haazz.couponlabs.coupon;

import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CouponService {

    private final CouponRepository couponRepository;
    private final CouponIssueLock couponIssueLock;
    private final TransactionalCouponIssuer transactionalCouponIssuer;

    public CouponService(CouponRepository couponRepository, CouponIssueLock couponIssueLock,
                         TransactionalCouponIssuer transactionalCouponIssuer) {
        this.couponRepository = couponRepository;
        this.couponIssueLock = couponIssueLock;
        this.transactionalCouponIssuer = transactionalCouponIssuer;
    }

    @Transactional
    public Coupon create(CreateCouponRequest request) {
        return couponRepository.save(new Coupon(
            request.name(), normalizeCode(request.code()), request.maxIssuedCount(),
            request.startAt(), request.endAt()));
    }

    public CouponIssue issue(String code, Long memberId) {
        String normalizedCode = normalizeCode(code);
        try (CouponIssueLock.LockHandle ignored = couponIssueLock.acquire(normalizedCode)) {
            return transactionalCouponIssuer.issue(normalizedCode, memberId);
        }
    }

    private String normalizeCode(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
