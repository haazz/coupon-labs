package com.haazz.couponlabs.coupon;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class CouponService {

    private final CouponRepository couponRepository;
    private final TransactionalCouponCreator transactionalCouponCreator;
    private final CouponStock couponStock;
    private final CouponIssuePublisher couponIssuePublisher;
    private final Clock clock;

    @Autowired
    public CouponService(CouponRepository couponRepository,
                         TransactionalCouponCreator transactionalCouponCreator,
                         CouponStock couponStock,
                         CouponIssuePublisher couponIssuePublisher) {
        this(couponRepository, transactionalCouponCreator, couponStock, couponIssuePublisher,
            Clock.systemDefaultZone());
    }

    CouponService(CouponRepository couponRepository,
                  TransactionalCouponCreator transactionalCouponCreator,
                  CouponStock couponStock,
                  CouponIssuePublisher couponIssuePublisher,
                  Clock clock) {
        this.couponRepository = couponRepository;
        this.transactionalCouponCreator = transactionalCouponCreator;
        this.couponStock = couponStock;
        this.couponIssuePublisher = couponIssuePublisher;
        this.clock = clock;
    }

    public Coupon create(CreateCouponRequest request) {
        return transactionalCouponCreator.create(request, normalizeCode(request.code()));
    }

    public CouponIssueAccepted issue(String code, Long memberId) {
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
                String eventId = UUID.randomUUID().toString();
                publish(coupon.getId(), memberId, now, eventId);
                return new CouponIssueAccepted(eventId, memberId);
            }
            default -> throw new IllegalStateException("Unsupported stock acquisition: " + acquisition);
        }
    }

    private void publish(Long couponId, Long memberId, LocalDateTime issuedAt, String eventId) {
        try {
            couponIssuePublisher.publish(
                new CouponIssueRequested(eventId, couponId, memberId, issuedAt));
        } catch (CouponMessagePublishException exception) {
            if (exception.isDefinitelyNotPublished()) {
                couponStock.release(couponId, memberId);
                throw new CouponIssueException(CouponIssueError.MESSAGE_QUEUE_UNAVAILABLE, exception);
            }
            throw new CouponIssueException(CouponIssueError.MESSAGE_QUEUE_RESULT_UNKNOWN, exception);
        }
    }

    private String normalizeCode(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
