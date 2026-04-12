package com.haazz.couponlabs.coupon;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class TransactionalCouponCreator {

    private final CouponRepository couponRepository;
    private final CouponStock couponStock;

    public TransactionalCouponCreator(CouponRepository couponRepository, CouponStock couponStock) {
        this.couponRepository = couponRepository;
        this.couponStock = couponStock;
    }

    @Transactional
    public Coupon create(CreateCouponRequest request, String normalizedCode) {
        Coupon coupon = couponRepository.saveAndFlush(new Coupon(
            request.name(), normalizedCode, request.maxIssuedCount(),
            request.startAt(), request.endAt()));
        couponStock.initialize(coupon.getId(), coupon.getMaxIssuedCount());
        deleteStockAfterRollback(coupon.getId());
        return coupon;
    }

    private void deleteStockAfterRollback(Long couponId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    couponStock.delete(couponId);
                }
            }
        });
    }
}
