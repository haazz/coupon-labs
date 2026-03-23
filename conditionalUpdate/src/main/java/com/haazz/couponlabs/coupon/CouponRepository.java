package com.haazz.couponlabs.coupon;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponRepository extends JpaRepository<Coupon, Long> {

    @Query("""
        select c from Coupon c
        where c.code = :code
          and c.status = com.haazz.couponlabs.coupon.CouponStatus.ACTIVE
          and c.startAt <= :now
          and c.endAt > :now
        """)
    Optional<Coupon> findIssuableByCode(@Param("code") String code,
                                        @Param("now") LocalDateTime now);

    @Modifying
    @Query("""
        update Coupon c
        set c.issuedCount = c.issuedCount + 1
        where c.id = :couponId
          and c.issuedCount < c.maxIssuedCount
        """)
    int increaseIssuedCountIfAvailable(@Param("couponId") Long couponId);
}
