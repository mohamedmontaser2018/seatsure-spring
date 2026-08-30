package com.seatsure.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises SeatHoldService against a REAL Redis server (the WSL2 instance
 * on localhost:6379 - see application-test.properties). No mocks: these
 * tests prove the actual atomicity guarantees Redis gives us for SET NX EX
 * and the Lua compare-and-delete script, under genuine concurrent access
 * from multiple JVM threads hitting the same Redis connection pool.
 */
@SpringBootTest
@ActiveProfiles("test")
class SeatHoldServiceTest {

    @Autowired
    private SeatHoldService seatHoldService;

    private static final Long EVENT_ID = 999L;

    private String seat() {
        return "SEAT-" + UUID.randomUUID();
    }

    @Test
    void concurrentHoldAttempts_onlyOneWinsTheSeat() throws Exception {
        String seatId = seat();
        int contenders = 8;
        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch go = new CountDownLatch(1);

        try {
            var tasks = new java.util.ArrayList<Callable<Boolean>>();
            for (int i = 0; i < contenders; i++) {
                String user = "racer-" + i;
                tasks.add(() -> {
                    ready.countDown();
                    go.await();
                    return seatHoldService.tryHold(EVENT_ID, seatId, user);
                });
            }

            var futures = tasks.stream().map(pool::submit).toList();
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            long winners = 0;
            for (Future<Boolean> f : futures) {
                if (f.get(5, TimeUnit.SECONDS)) {
                    winners++;
                }
            }

            assertThat(winners)
                    .as("Exactly one of %d concurrent hold attempts on the same seat should succeed", contenders)
                    .isEqualTo(1);
            assertThat(seatHoldService.isHeld(EVENT_ID, seatId)).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void heldSeat_isUnavailableToOthersWhileActive() {
        String seatId = seat();

        boolean firstHold = seatHoldService.tryHold(EVENT_ID, seatId, "alice");
        assertThat(firstHold).isTrue();
        assertThat(seatHoldService.isHeld(EVENT_ID, seatId)).isTrue();
        assertThat(seatHoldService.currentHolder(EVENT_ID, seatId)).isEqualTo("alice");

        boolean secondHold = seatHoldService.tryHold(EVENT_ID, seatId, "bob");
        assertThat(secondHold)
                .as("A seat already held by someone else must be rejected immediately")
                .isFalse();
        assertThat(seatHoldService.currentHolder(EVENT_ID, seatId)).isEqualTo("alice");
    }

    @Test
    void heldSeat_becomesAvailableAgainAfterTtlExpires() throws Exception {
        String seatId = seat();

        assertThat(seatHoldService.tryHold(EVENT_ID, seatId, "alice")).isTrue();
        assertThat(seatHoldService.isHeld(EVENT_ID, seatId)).isTrue();

        // test profile sets seatsure.hold.ttl-seconds=2
        Thread.sleep(2500);

        assertThat(seatHoldService.isHeld(EVENT_ID, seatId))
                .as("Hold should have expired via Redis's own key TTL - no cron job involved")
                .isFalse();
        assertThat(seatHoldService.currentHolder(EVENT_ID, seatId)).isNull();

        boolean newHold = seatHoldService.tryHold(EVENT_ID, seatId, "bob");
        assertThat(newHold)
                .as("A fresh hold attempt after expiry must succeed")
                .isTrue();
        assertThat(seatHoldService.currentHolder(EVENT_ID, seatId)).isEqualTo("bob");
    }

    @Test
    void releaseIfOwnedBy_rejectsNonOwnerAndAcceptsOwner() {
        String seatId = seat();
        assertThat(seatHoldService.tryHold(EVENT_ID, seatId, "alice")).isTrue();

        boolean nonOwnerRelease = seatHoldService.releaseIfOwnedBy(EVENT_ID, seatId, "mallory");
        assertThat(nonOwnerRelease)
                .as("A user who doesn't own the hold must not be able to release/confirm it")
                .isFalse();
        assertThat(seatHoldService.isHeld(EVENT_ID, seatId))
                .as("Hold must remain intact after a rejected non-owner release attempt")
                .isTrue();

        boolean ownerRelease = seatHoldService.releaseIfOwnedBy(EVENT_ID, seatId, "alice");
        assertThat(ownerRelease).isTrue();
        assertThat(seatHoldService.isHeld(EVENT_ID, seatId)).isFalse();
    }

    @Test
    void releaseIfOwnedBy_expiredHoldIsRejected() throws Exception {
        String seatId = seat();
        assertThat(seatHoldService.tryHold(EVENT_ID, seatId, "alice")).isTrue();

        Thread.sleep(2500); // ttl-seconds=2 in test profile

        boolean releaseAfterExpiry = seatHoldService.releaseIfOwnedBy(EVENT_ID, seatId, "alice");
        assertThat(releaseAfterExpiry)
                .as("Even the original owner cannot confirm/release a hold that already expired")
                .isFalse();
    }

    @Test
    void doubleConfirmRace_onlyOneCallerWinsTheCompareAndDelete() throws Exception {
        String seatId = seat();
        assertThat(seatHoldService.tryHold(EVENT_ID, seatId, "alice")).isTrue();

        int attempts = 6;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch go = new CountDownLatch(1);

        try {
            var tasks = new java.util.ArrayList<Callable<Boolean>>();
            for (int i = 0; i < attempts; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    go.await();
                    return seatHoldService.releaseIfOwnedBy(EVENT_ID, seatId, "alice");
                });
            }

            var futures = tasks.stream().map(pool::submit).toList();
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            long winners = 0;
            for (Future<Boolean> f : futures) {
                if (f.get(5, TimeUnit.SECONDS)) {
                    winners++;
                }
            }

            assertThat(winners)
                    .as("Only one of %d simultaneous confirm/release attempts on the same hold may succeed", attempts)
                    .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }
}
