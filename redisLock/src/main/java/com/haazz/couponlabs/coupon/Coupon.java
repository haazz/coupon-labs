package com.haazz.couponlabs.coupon;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "coupons")
public class Coupon {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private int maxIssuedCount;

    @Column(nullable = false)
    private int issuedCount;

    @Column(nullable = false)
    private LocalDateTime startAt;

    @Column(nullable = false)
    private LocalDateTime endAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CouponStatus status;

    protected Coupon() {
    }

    public Coupon(String name, String code, int maxIssuedCount, LocalDateTime startAt,
                  LocalDateTime endAt) {
        this.name = name;
        this.code = code;
        this.maxIssuedCount = maxIssuedCount;
        this.startAt = startAt;
        this.endAt = endAt;
        this.status = CouponStatus.ACTIVE;
    }

    public void issue() {
        if (issuedCount >= maxIssuedCount) {
            throw new CouponIssueException(CouponIssueError.ISSUE_LIMIT_EXCEEDED);
        }
        issuedCount++;
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public int getIssuedCount() {
        return issuedCount;
    }
}
