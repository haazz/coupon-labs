package com.haazz.couponlabs.coupon;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponRepository extends JpaRepository<Coupon, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select c from Coupon c
        where c.code = :code
          and c.status = com.haazz.couponlabs.coupon.CouponStatus.ACTIVE
          and c.startAt <= :now
          and c.endAt > :now
        """)
    Optional<Coupon> findIssuableByCodeForUpdate(@Param("code") String code,
                                                  @Param("now") LocalDateTime now);
}
