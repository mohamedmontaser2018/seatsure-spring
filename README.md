# SeatSure

An event ticket / seat booking system built to answer one question honestly: **when two people click the same seat at the same instant, how do you guarantee exactly one of them gets it, without a database transaction doing all the work?**

Stack: **Spring Boot 4 (Java 22)** for the API, **Redis** as the source of truth for transient seat holds, **H2 (file-mode)** via Spring Data JPA for permanent bookings, **Angular 19** for the frontend.

## The core design decision: Redis isn't a cache here

Most apps that reach for Redis use it to cache reads. SeatSure uses it as the *authoritative store* for one specific piece of state: "is this seat currently being held by someone mid-checkout, and by whom?" That state is deliberately never written to the relational database until a booking is confirmed - it's short-lived, expires on its own, and needs to be checked and mutated atomically under real contention. Redis's single-threaded command execution is exactly the right primitive for that; a relational `SELECT ... FOR UPDATE` would work too, but it means holding a DB row lock across however long a user takes to click "confirm," which doesn't scale and doesn't self-expire.

**Placing a hold** uses one atomic Redis command: `SET seatsure:hold:{eventId}:{seatId} {username} NX EX {ttl}` (via Spring Data Redis's `setIfAbsent(key, value, Duration)`, which maps directly onto `SET ... NX PX` in a single round trip). NX means "only if it doesn't already exist." There is no separate "check if held" step before the write - that gap is exactly where a race condition would live. Two requests racing on the same seat both issue the same atomic command; Redis's single-threaded execution model guarantees only one of them can be the one that creates the key. The loser's `SET` is simply a no-op that returns false. No polling, no retry loop, no lock object - the correctness comes from the primitive itself.

**The TTL is the expiry mechanism.** A hold that's never confirmed just stops existing when Redis expires the key - no cron job, no sweeper, no "cleanup" batch process reconciling stale rows. The seat-availability endpoint asks Redis "does this key exist right now?" on every request, so the seat reappears as `AVAILABLE` the instant the TTL lapses, with zero additional code.

**Confirming a hold** (turning it into a permanent booking) has its own race: a plain `GET` to check ownership followed by a `DEL` to release it has a window between the two commands where two concurrent confirms - or a confirm racing an expiry - could both read the same owner value before either deletes. SeatSure closes that window with a small Lua script run via `EVAL`:

```lua
if redis.call('get', KEYS[1]) == ARGV[1] then
  return redis.call('del', KEYS[1])
else
  return 0
end
```

Redis runs the whole script as one atomic unit - no other command, from any client, can interleave between the `GET` and the `DEL`. This is the same primitive used both to confirm a hold and to release one early, and it's what makes a "double-confirm" (someone double-clicking, or two tabs open) safe: only the first caller to run the script observes a match; every other caller - including a legitimate retry - sees the key already gone and gets a clean rejection instead of a duplicate booking.

The permanent booking itself is then a normal `@Transactional` JPA write to H2, with a unique constraint on `(event_id, seat_id)` as a defense-in-depth backstop - it should never actually fire, since the Lua script already guarantees at most one winner, but a portfolio project is a good place to prove you don't trust a single layer.

```
AVAILABLE --hold()--> HELD (Redis key, TTL)  --confirm()--> BOOKED (row in H2)
                          |
                          +--TTL lapses / release()--> AVAILABLE again
```

## Stack details

- **Backend**: Spring Boot 4.1.1, Java 22, Gradle (wrapper, no local Maven/Gradle install needed), Spring Security + JWT (HS512, via `jjwt`), Spring Data JPA, Spring Data Redis, H2 in **file mode** (`jdbc:h2:file:...` - a real persistent file on disk between restarts, not the in-memory mode).
- **Redis**: a real Redis server (not embedded/fake), running under WSL2 Ubuntu on this dev machine, reachable from Windows on `localhost:6379` thanks to WSL2's localhost port forwarding.
- **Frontend**: Angular 19, standalone components, signal-based auth state, an HTTP interceptor that attaches the JWT, a route guard, and a seat grid with a live countdown on your own active hold.

## API

| Method | Path | Auth | Description |
|---|---|---|---|
| POST | `/api/auth/register` | - | Create an account, returns a JWT |
| POST | `/api/auth/login` | - | Returns a JWT |
| GET | `/api/events` | yes | List events |
| GET | `/api/events/{id}` | yes | Event detail |
| GET | `/api/events/{id}/seats` | yes | Live seat availability (BOOKED from H2, everything else derived live from Redis) |
| POST | `/api/events/{id}/seats/{seatId}/hold` | yes | Atomic `SET NX EX` hold attempt - 201 or 409 |
| POST | `/api/events/{id}/seats/{seatId}/confirm` | yes | Atomic compare-and-delete + persist booking - 201, 403 (not your hold), or 409 |
| POST | `/api/events/{id}/seats/{seatId}/release` | yes | Atomic compare-and-delete, no booking created |
| GET | `/api/bookings/me` | yes | Your confirmed bookings |

## Tests - run against real infrastructure, not mocks

All 12 tests run against a **real Redis server** (the WSL2 instance) and a **real H2 file-mode database** - no mocking of either. Last run: **12/12 passing, 0 failures**.

- `SeatHoldServiceTest` (6 tests) - exercises the Redis primitives directly:
  - `concurrentHoldAttempts_onlyOneWinsTheSeat` - fires 8 threads at the same seat via `ExecutorService` + `CountDownLatch`, asserts exactly one `SET NX` wins
  - `heldSeat_isUnavailableToOthersWhileActive`
  - `heldSeat_becomesAvailableAgainAfterTtlExpires` - uses a 2-second TTL (via `application-test.properties`) and proves the seat is claimable again with no cleanup code involved
  - `releaseIfOwnedBy_rejectsNonOwnerAndAcceptsOwner`
  - `releaseIfOwnedBy_expiredHoldIsRejected`
  - `doubleConfirmRace_onlyOneCallerWinsTheCompareAndDelete` - 6 threads racing the Lua script against the same hold, exactly one wins
- `SeatBookingFlowIntegrationTest` (5 tests) - full HTTP flow on a random port using the JDK's `java.net.http.HttpClient` against the real embedded server: register/login, hold rejection for a second user, forbidden confirm for a non-owner, full confirm-to-booking flow, `401` for unauthenticated requests, early release, and an HTTP-layer concurrency race on `/confirm` (5 parallel requests, exactly one `201`).
- `SeatsureApplicationTests` (1 test) - context load.

```
./gradlew test
...
BUILD SUCCESSFUL
```

## Running it locally

**Redis** (WSL2):
```bash
wsl -d Ubuntu-22.04 -e bash -c "sudo service redis-server start"
```

**Backend**:
```bash
cd backend
./gradlew bootRun
# API on http://localhost:8080
```

**Frontend**:
```bash
cd frontend
npm install
npm start
# UI on http://localhost:4200
```

On first boot the backend seeds two demo events with a small seat grid so there's something to hold and book immediately.

## What was simplified for scope

- The seat "map" is a flat list of seat IDs (e.g. `AA1`, `AA2`, ...) rendered as a grid by naming convention, not a visual venue layout - the spec explicitly called this out as unnecessary.
- H2 runs in file mode rather than a full external RDBMS - it's a genuinely persistent file on disk (not in-memory), chosen so the project doesn't need a second real database server alongside Redis for this scope.
