package com.seatsure.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;

/**
 * The centerpiece of SeatSure: atomic, TTL-based seat holds backed by Redis.
 * <p>
 * Redis is not used here as a cache in front of the "real" database - it IS
 * the source of truth for the transient hold state. A seat's lifecycle is:
 * <pre>
 *   AVAILABLE --hold()--> HELD (Redis key with TTL) --confirm()--> BOOKED (row in H2)
 *                              |
 *                              +--TTL lapses / release()--> AVAILABLE again
 * </pre>
 * <p>
 * Two correctness properties matter here and both hinge on Redis primitives
 * that are atomic at the server level (single-threaded command execution),
 * not on any locking done in application code:
 * <ol>
 *   <li><b>Acquiring a hold</b> uses {@code SET key value NX EX ttl} (Spring
 *   Data Redis's {@code setIfAbsent(key, value, ttl)} maps directly onto this
 *   single Redis command). There is no separate "check if held" followed by
 *   "set it" - that would leave a race window where two racing requests could
 *   both observe "not held" and both write. NX+EX makes the check-and-set one
 *   atomic step, so under a real concurrent race exactly one caller's SET
 *   succeeds and returns true; the other's SET is a no-op and returns false.</li>
 *   <li><b>Releasing/confirming a hold</b> uses a Lua script executed via
 *   {@code EVAL} that does {@code GET} then conditionally {@code DEL} inside
 *   Redis's single-threaded script execution. A plain {@code GET} followed by
 *   application-side {@code DEL} has its own race: two callers could both GET
 *   the same owner value before either DELs, and both would think they own
 *   the confirm. The Lua script closes that window the same way NX+EX does.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class SeatHoldService {

    private final RedisTemplate<String, String> redisTemplate;
    private final DefaultRedisScript<Long> compareAndDeleteScript;

    @Value("${seatsure.hold.ttl-seconds}")
    private long ttlSeconds;

    private String holdKey(Long eventId, String seatId) {
        return "seatsure:hold:%d:%s".formatted(eventId, seatId);
    }

    /**
     * Attempts to place a hold on a seat for the given user.
     *
     * @return true if this call won the hold, false if the seat was already held
     */
    public boolean tryHold(Long eventId, String seatId, String username) {
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(holdKey(eventId, seatId), username, Duration.ofSeconds(ttlSeconds));
        return Boolean.TRUE.equals(acquired);
    }

    /**
     * Returns the username currently holding the seat, or null if the seat
     * is not held (never held, hold expired, or already booked/released).
     */
    public String currentHolder(Long eventId, String seatId) {
        return redisTemplate.opsForValue().get(holdKey(eventId, seatId));
    }

    public boolean isHeld(Long eventId, String seatId) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(holdKey(eventId, seatId)));
    }

    /**
     * Remaining seconds on the hold's TTL, or -1 if there is no active hold.
     */
    public long ttlRemainingSeconds(Long eventId, String seatId) {
        Long ttl = redisTemplate.getExpire(holdKey(eventId, seatId));
        return ttl == null ? -1 : ttl;
    }

    /**
     * Atomically deletes the hold only if it is still owned by {@code username}.
     * Used both by "confirm" (right before persisting the permanent booking)
     * and by "release early". Returns true only for the single caller that
     * actually owned and removed the hold - a second caller racing on the
     * same hold (e.g. a duplicate confirm) will see it return false because
     * the Lua script already deleted the key on the first, winning call.
     */
    public boolean releaseIfOwnedBy(Long eventId, String seatId, String username) {
        Long result = redisTemplate.execute(
                compareAndDeleteScript,
                Collections.singletonList(holdKey(eventId, seatId)),
                username
        );
        return result != null && result == 1L;
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }
}
