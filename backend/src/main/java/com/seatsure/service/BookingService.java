package com.seatsure.service;

import com.seatsure.dto.BookingDto;
import com.seatsure.dto.HoldResponse;
import com.seatsure.exception.HoldNotOwnedException;
import com.seatsure.exception.ResourceNotFoundException;
import com.seatsure.exception.SeatUnavailableException;
import com.seatsure.model.Booking;
import com.seatsure.model.Event;
import com.seatsure.model.User;
import com.seatsure.repository.BookingRepository;
import com.seatsure.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BookingService {

    private final EventService eventService;
    private final SeatHoldService seatHoldService;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;

    /**
     * Places a hold on a seat. Rejects immediately (no waiting, no polling)
     * if the seat is already booked or already held by anyone - including
     * the caller themselves, since a second hold attempt from the same user
     * on the same seat should not silently "extend" someone else's window
     * in a way that's surprising; they get a clear conflict instead.
     */
    public HoldResponse holdSeat(Long eventId, String seatId, String username) {
        Event event = eventService.findEvent(eventId);
        validateSeatExists(event, seatId);

        if (bookingRepository.existsByEventIdAndSeatId(eventId, seatId)) {
            throw new SeatUnavailableException("Seat " + seatId + " is already booked");
        }

        boolean acquired = seatHoldService.tryHold(eventId, seatId, username);
        if (!acquired) {
            throw new SeatUnavailableException("Seat " + seatId + " is currently held by another user");
        }

        return new HoldResponse(eventId, seatId, username, seatHoldService.getTtlSeconds());
    }

    /**
     * Confirms a hold into a permanent booking. The Redis compare-and-delete
     * is the linchpin: it atomically verifies this caller still owns the
     * hold AND removes it in one step, so a duplicate confirm racing in
     * behind it (or a confirm arriving after the TTL already expired) is
     * rejected before it ever touches the database.
     */
    @Transactional
    public BookingDto confirmHold(Long eventId, String seatId, String username) {
        Event event = eventService.findEvent(eventId);
        validateSeatExists(event, seatId);

        boolean owned = seatHoldService.releaseIfOwnedBy(eventId, seatId, username);
        if (!owned) {
            throw new HoldNotOwnedException(
                    "No active hold on seat " + seatId + " owned by " + username + " (it may have expired)");
        }

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));

        Booking booking = Booking.builder()
                .event(event)
                .seatId(seatId)
                .user(user)
                .bookedAt(Instant.now())
                .build();

        try {
            booking = bookingRepository.save(booking);
        } catch (DataIntegrityViolationException e) {
            // Belt-and-braces: the unique (event_id, seat_id) constraint would
            // only ever trip here if data was seeded inconsistently, since the
            // Redis compare-and-delete already guarantees at most one winner.
            throw new SeatUnavailableException("Seat " + seatId + " was already booked");
        }

        return toDto(booking);
    }

    /**
     * Releases a hold early (user changed their mind before the TTL lapsed).
     * Same atomic compare-and-delete as confirm, just without persisting a booking.
     */
    public void releaseHold(Long eventId, String seatId, String username) {
        boolean owned = seatHoldService.releaseIfOwnedBy(eventId, seatId, username);
        if (!owned) {
            throw new HoldNotOwnedException("No active hold on seat " + seatId + " owned by " + username);
        }
    }

    @Transactional(readOnly = true)
    public List<BookingDto> myBookings(String username) {
        return bookingRepository.findByUserUsernameOrderByBookedAtDesc(username).stream()
                .map(this::toDto)
                .toList();
    }

    private void validateSeatExists(Event event, String seatId) {
        if (!event.getSeatIds().contains(seatId)) {
            throw new ResourceNotFoundException("Seat " + seatId + " does not exist for event " + event.getId());
        }
    }

    private BookingDto toDto(Booking booking) {
        return new BookingDto(
                booking.getId(),
                booking.getEvent().getId(),
                booking.getEvent().getName(),
                booking.getSeatId(),
                booking.getUser().getUsername(),
                booking.getBookedAt()
        );
    }
}
