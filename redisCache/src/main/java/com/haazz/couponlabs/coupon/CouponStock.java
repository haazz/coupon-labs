package com.haazz.couponlabs.coupon;

import java.util.List;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

@Component
public class CouponStock {

    private static final String INITIALIZE_SCRIPT = """
        if redis.call('exists', KEYS[1]) == 1 then
            return 0
        end
        redis.call('del', KEYS[2])
        redis.call('set', KEYS[1], ARGV[1])
        return 1
        """;

    private static final String ACQUIRE_SCRIPT = """
        if redis.call('exists', KEYS[1]) == 0 then
            return 3
        end
        if redis.call('sismember', KEYS[2], ARGV[1]) == 1 then
            return 1
        end
        local stock = tonumber(redis.call('get', KEYS[1]))
        if stock <= 0 then
            return 2
        end
        redis.call('sadd', KEYS[2], ARGV[1])
        redis.call('decr', KEYS[1])
        return 0
        """;

    private static final String RELEASE_SCRIPT = """
        if redis.call('srem', KEYS[2], ARGV[1]) == 1 then
            redis.call('incr', KEYS[1])
            return 1
        end
        return 0
        """;

    private static final String DELETE_SCRIPT = """
        return redis.call('del', KEYS[1], KEYS[2])
        """;

    private final RedissonClient redissonClient;

    public CouponStock(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    public void initialize(Long couponId, int quantity) {
        try {
            Long initialized = script().eval(RScript.Mode.READ_WRITE, INITIALIZE_SCRIPT,
                RScript.ReturnType.INTEGER, keys(couponId), Integer.toString(quantity));
            if (initialized == null || initialized != 1L) {
                throw new CouponIssueException(CouponIssueError.STOCK_SERVICE_UNAVAILABLE);
            }
        } catch (CouponIssueException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    public CouponStockAcquisition acquire(Long couponId, Long memberId) {
        try {
            Long result = script().eval(RScript.Mode.READ_WRITE, ACQUIRE_SCRIPT,
                RScript.ReturnType.INTEGER, keys(couponId), memberId.toString());
            if (result == null || result < 0 || result >= CouponStockAcquisition.values().length) {
                throw new CouponIssueException(CouponIssueError.STOCK_SERVICE_UNAVAILABLE);
            }
            return CouponStockAcquisition.values()[result.intValue()];
        } catch (CouponIssueException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    public void release(Long couponId, Long memberId) {
        try {
            script().eval(RScript.Mode.READ_WRITE, RELEASE_SCRIPT, RScript.ReturnType.INTEGER,
                keys(couponId), memberId.toString());
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    public void delete(Long couponId) {
        try {
            script().eval(RScript.Mode.READ_WRITE, DELETE_SCRIPT, RScript.ReturnType.INTEGER,
                keys(couponId));
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    public int getRemaining(Long couponId) {
        try {
            String value = redissonClient.<String>getBucket(
                stockKey(couponId), StringCodec.INSTANCE).get();
            if (value == null) {
                throw new CouponIssueException(CouponIssueError.STOCK_SERVICE_UNAVAILABLE);
            }
            return Integer.parseInt(value);
        } catch (CouponIssueException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    private RScript script() {
        return redissonClient.getScript(StringCodec.INSTANCE);
    }

    private List<Object> keys(Long couponId) {
        return List.of(stockKey(couponId), membersKey(couponId));
    }

    private String stockKey(Long couponId) {
        return "coupon:{" + couponId + "}:stock";
    }

    private String membersKey(Long couponId) {
        return "coupon:{" + couponId + "}:members";
    }

    private CouponIssueException unavailable(RuntimeException cause) {
        return new CouponIssueException(CouponIssueError.STOCK_SERVICE_UNAVAILABLE, cause);
    }
}
