package com.haazz.couponlabs.coupon;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class CouponService {

    private final CouponRepository couponRepository;
    private final TransactionalCouponCreator transactionalCouponCreator;
    private final TransactionalCouponIssuer transactionalCouponIssuer;
    private final CouponStock couponStock;
    private final Clock clock;

    @Autowired
    public CouponService(CouponRepository couponRepository,
                         TransactionalCouponCreator transactionalCouponCreator,
                         TransactionalCouponIssuer transactionalCouponIssuer,
                         CouponStock couponStock) {
        this(couponRepository, transactionalCouponCreator, transactionalCouponIssuer,
            couponStock, Clock.systemDefaultZone());
    }

    CouponService(CouponRepository couponRepository,
                  TransactionalCouponCreator transactionalCouponCreator,
                  TransactionalCouponIssuer transactionalCouponIssuer,
                  CouponStock couponStock, Clock clock) {
        this.couponRepository = couponRepository;
        this.transactionalCouponCreator = transactionalCouponCreator;
        this.transactionalCouponIssuer = transactionalCouponIssuer;
        this.couponStock = couponStock;
        this.clock = clock;
    }

    public Coupon create(CreateCouponRequest request) {
        return transactionalCouponCreator.create(request, normalizeCode(request.code()));
    }

    public CouponIssue issue(String code, Long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        Coupon coupon = couponRepository.findIssuableByCode(normalizeCode(code), now)
            .orElseThrow(() -> new CouponIssueException(CouponIssueError.COUPON_NOT_FOUND));

        CouponStockAcquisition acquisition = couponStock.acquire(coupon.getId(), memberId);
        switch (acquisition) {
            case ALREADY_ISSUED -> throw new CouponIssueException(CouponIssueError.ALREADY_ISSUED);
            case SOLD_OUT -> throw new CouponIssueException(CouponIssueError.ISSUE_LIMIT_EXCEEDED);
            case STOCK_NOT_INITIALIZED ->
                throw new CouponIssueException(CouponIssueError.STOCK_SERVICE_UNAVAILABLE);
            case ACQUIRED -> {
                try {
                    return transactionalCouponIssuer.issue(coupon.getId(), memberId, now);
                } catch (RuntimeException exception) {
                    couponStock.release(coupon.getId(), memberId);
                    throw exception;
                }
            }
            default -> throw new IllegalStateException("Unsupported stock acquisition: " + acquisition);
        }
    }

    private String normalizeCode(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
