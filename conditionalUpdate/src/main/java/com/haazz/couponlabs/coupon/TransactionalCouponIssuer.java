package com.haazz.couponlabs.coupon;

import java.time.Clock;
import java.time.LocalDateTime;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionalCouponIssuer {

    private final CouponRepository couponRepository;
    private final CouponIssueRepository couponIssueRepository;
    private final Clock clock;

    @Autowired
    public TransactionalCouponIssuer(CouponRepository couponRepository,
                                     CouponIssueRepository couponIssueRepository) {
        this(couponRepository, couponIssueRepository, Clock.systemDefaultZone());
    }

    TransactionalCouponIssuer(CouponRepository couponRepository,
                              CouponIssueRepository couponIssueRepository, Clock clock) {
        this.couponRepository = couponRepository;
        this.couponIssueRepository = couponIssueRepository;
        this.clock = clock;
    }

    @Transactional
    public CouponIssue issue(String code, Long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        Coupon coupon = couponRepository.findIssuableByCode(code, now)
            .orElseThrow(() -> new CouponIssueException(CouponIssueError.COUPON_NOT_FOUND));

        int updated = couponRepository.increaseIssuedCountIfAvailable(coupon.getId());
        if (updated == 0) {
            throw new CouponIssueException(CouponIssueError.ISSUE_LIMIT_EXCEEDED);
        }

        try {
            return couponIssueRepository.saveAndFlush(new CouponIssue(coupon, memberId, now));
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateIssue(exception)) {
                throw new CouponIssueException(CouponIssueError.ALREADY_ISSUED, exception);
            }
            throw exception;
        }
    }

    private boolean isDuplicateIssue(Throwable exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation) {
                String constraintName = violation.getConstraintName();
                if (constraintName != null && constraintName.contains(".")) {
                    constraintName = constraintName.substring(constraintName.lastIndexOf('.') + 1);
                }
                return CouponIssue.COUPON_MEMBER_UNIQUE_CONSTRAINT
                    .equalsIgnoreCase(constraintName);
            }
            cause = cause.getCause();
        }
        return false;
    }
}
