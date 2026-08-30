package com.seatsure;

import tools.jackson.databind.ObjectMapper;
import com.seatsure.dto.*;
import com.seatsure.model.Event;
import com.seatsure.repository.BookingRepository;
import com.seatsure.repository.EventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end flow over REAL HTTP (random port) against the real Spring
 * context: real H2 file DB (test profile) + real Redis (WSL2). Covers
 * register -> login -> hold -> availability -> confirm -> booked -> reject,
 * plus an HTTP-layer concurrency race on confirming the same hold twice.
 * <p>
 * Uses the JDK's built-in java.net.http.HttpClient to issue genuine HTTP
 * requests against the embedded server - no mocking of the web layer.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SeatBookingFlowIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private BookingRepository bookingRepository;

    private final HttpClient client = HttpClient.newHttpClient();

    private Long eventId;
    private String seatA;
    private String seatB;

    @BeforeEach
    void seedEvent() {
        Event event = eventRepository.save(Event.builder()
                .name("Test Concert")
                .venue("Test Arena")
                .eventDate(LocalDateTime.now().plusDays(10))
                .seatIds(List.of("T1", "T2"))
                .build());
        eventId = event.getId();
        seatA = "T1";
        seatB = "T2";
    }

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    private HttpResponse<String> send(String method, String path, String token, Object body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body));
        builder.method(method, publisher);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private <T> T parse(HttpResponse<String> response, Class<T> type) throws Exception {
        try {
            return mapper.readValue(response.body(), type);
        } catch (Exception e) {
            throw new AssertionError("Failed to parse response as " + type.getSimpleName()
                    + " - status=" + response.statusCode() + " body=[" + response.body() + "]", e);
        }
    }

    private String registerAndLogin(String usernamePrefix) throws Exception {
        String username = usernamePrefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        RegisterRequest req = new RegisterRequest(username, username + "@example.com", "password123");
        HttpResponse<String> resp = send("POST", "/api/auth/register", null, req);
        assertThat(resp.statusCode()).isEqualTo(201);
        return parse(resp, AuthResponse.class).token();
    }

    @Test
    void registerThenLogin_succeeds() throws Exception {
        String username = "logintest-" + UUID.randomUUID().toString().substring(0, 8);
        RegisterRequest reg = new RegisterRequest(username, username + "@example.com", "password123");
        HttpResponse<String> regResp = send("POST", "/api/auth/register", null, reg);
        assertThat(regResp.statusCode()).isEqualTo(201);

        LoginRequest login = new LoginRequest(username, "password123");
        HttpResponse<String> loginResp = send("POST", "/api/auth/login", null, login);
        assertThat(loginResp.statusCode()).isEqualTo(200);
        assertThat(parse(loginResp, AuthResponse.class).username()).isEqualTo(username);
    }

    @Test
    void unauthenticatedRequest_isRejected() throws Exception {
        HttpResponse<String> resp = send("GET", "/api/bookings/me", null, null);
        assertThat(resp.statusCode()).isEqualTo(401);
    }

    @Test
    void fullHoldConfirmFlow_reflectsLiveStateAndRejectsSecondHolder() throws Exception {
        String tokenA = registerAndLogin("alice");
        String tokenB = registerAndLogin("bob");

        // alice holds T1
        HttpResponse<String> holdResp = send("POST", "/api/events/" + eventId + "/seats/" + seatA + "/hold", tokenA, null);
        assertThat(holdResp.statusCode()).isEqualTo(201);

        // availability reflects the hold: HELD for both, heldByMe true only for alice
        SeatStatusDto[] seatsAsAlice = parse(send("GET", "/api/events/" + eventId + "/seats", tokenA, null), SeatStatusDto[].class);
        SeatStatusDto seatAAsAlice = findSeat(seatsAsAlice, seatA);
        assertThat(seatAAsAlice.status()).isEqualTo(SeatStatus.HELD);
        assertThat(seatAAsAlice.heldByMe()).isTrue();

        SeatStatusDto[] seatsAsBob = parse(send("GET", "/api/events/" + eventId + "/seats", tokenB, null), SeatStatusDto[].class);
        SeatStatusDto seatAAsBob = findSeat(seatsAsBob, seatA);
        assertThat(seatAAsBob.status()).isEqualTo(SeatStatus.HELD);
        assertThat(seatAAsBob.heldByMe()).isFalse();

        // bob tries to hold the same seat -> conflict
        HttpResponse<String> bobHoldResp = send("POST", "/api/events/" + eventId + "/seats/" + seatA + "/hold", tokenB, null);
        assertThat(bobHoldResp.statusCode()).isEqualTo(409);

        // bob cannot confirm alice's hold either
        HttpResponse<String> bobConfirmResp = send("POST", "/api/events/" + eventId + "/seats/" + seatA + "/confirm", tokenB, null);
        assertThat(bobConfirmResp.statusCode()).isEqualTo(403);

        // alice confirms her own hold -> permanent booking
        HttpResponse<String> confirmResp = send("POST", "/api/events/" + eventId + "/seats/" + seatA + "/confirm", tokenA, null);
        assertThat(confirmResp.statusCode()).isEqualTo(201);
        assertThat(parse(confirmResp, BookingDto.class).seatId()).isEqualTo(seatA);

        // now BOOKED for everyone
        SeatStatusDto[] seatsAfterBooking = parse(send("GET", "/api/events/" + eventId + "/seats", tokenB, null), SeatStatusDto[].class);
        assertThat(findSeat(seatsAfterBooking, seatA).status()).isEqualTo(SeatStatus.BOOKED);

        // bob can no longer hold it, it's permanently booked
        HttpResponse<String> bobHoldAfterBooking = send("POST", "/api/events/" + eventId + "/seats/" + seatA + "/hold", tokenB, null);
        assertThat(bobHoldAfterBooking.statusCode()).isEqualTo(409);

        // alice sees it in her bookings
        BookingDto[] myBookings = parse(send("GET", "/api/bookings/me", tokenA, null), BookingDto[].class);
        assertThat(myBookings).extracting(BookingDto::seatId).contains(seatA);
    }

    @Test
    void releaseHold_makesSeatAvailableAgainImmediately() throws Exception {
        String tokenA = registerAndLogin("carol");
        String tokenB = registerAndLogin("dave");

        send("POST", "/api/events/" + eventId + "/seats/" + seatB + "/hold", tokenA, null);

        HttpResponse<String> releaseResp = send("POST", "/api/events/" + eventId + "/seats/" + seatB + "/release", tokenA, null);
        assertThat(releaseResp.statusCode()).isEqualTo(204);

        HttpResponse<String> bobHold = send("POST", "/api/events/" + eventId + "/seats/" + seatB + "/hold", tokenB, null);
        assertThat(bobHold.statusCode()).isEqualTo(201);
    }

    @Test
    void concurrentConfirm_onlyOneRequestCreatesABooking() throws Exception {
        String tokenA = registerAndLogin("racer");

        send("POST", "/api/events/" + eventId + "/seats/" + seatA + "/hold", tokenA, null);

        int attempts = 5;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Callable<Integer>> tasks = new java.util.ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    go.await();
                    HttpResponse<String> resp = send("POST", "/api/events/" + eventId + "/seats/" + seatA + "/confirm", tokenA, null);
                    return resp.statusCode();
                });
            }

            var futures = tasks.stream().map(pool::submit).toList();
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            long created = 0;
            for (Future<Integer> f : futures) {
                if (f.get(5, TimeUnit.SECONDS) == 201) {
                    created++;
                }
            }

            assertThat(created)
                    .as("Exactly one of %d concurrent confirm requests on the same hold should create a booking", attempts)
                    .isEqualTo(1);
            assertThat(bookingRepository.findByEventIdAndSeatId(eventId, seatA)).isPresent();
        } finally {
            pool.shutdownNow();
        }
    }

    private SeatStatusDto findSeat(SeatStatusDto[] seats, String seatId) {
        for (SeatStatusDto s : seats) {
            if (s.seatId().equals(seatId)) {
                return s;
            }
        }
        throw new AssertionError("Seat not found: " + seatId);
    }
}
