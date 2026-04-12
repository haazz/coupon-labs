package com.haazz.couponlabs.coupon;

import java.time.LocalDateTime;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionalCouponIssuer {

    private final CouponRepository couponRepository;
    private final CouponIssueRepository couponIssueRepository;

    public TransactionalCouponIssuer(CouponRepository couponRepository,
                                     CouponIssueRepository couponIssueRepository) {
        this.couponRepository = couponRepository;
        this.couponIssueRepository = couponIssueRepository;
    }

    @Transactional
    public CouponIssue issue(Long couponId, Long memberId, LocalDateTime issuedAt) {
        Coupon coupon = couponRepository.getReferenceById(couponId);
        try {
            return couponIssueRepository.saveAndFlush(new CouponIssue(coupon, memberId, issuedAt));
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
