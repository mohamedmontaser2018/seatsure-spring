package com.seatsure.controller;

import com.seatsure.dto.BookingDto;
import com.seatsure.dto.HoldResponse;
import com.seatsure.service.BookingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class BookingController {

    private final BookingService bookingService;

    @PostMapping("/api/events/{eventId}/seats/{seatId}/hold")
    public ResponseEntity<HoldResponse> holdSeat(@PathVariable Long eventId,
                                                  @PathVariable String seatId,
                                                  @AuthenticationPrincipal UserDetails principal) {
        HoldResponse response = bookingService.holdSeat(eventId, seatId, principal.getUsername());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/api/events/{eventId}/seats/{seatId}/confirm")
    public ResponseEntity<BookingDto> confirmHold(@PathVariable Long eventId,
                                                    @PathVariable String seatId,
                                                    @AuthenticationPrincipal UserDetails principal) {
        BookingDto booking = bookingService.confirmHold(eventId, seatId, principal.getUsername());
        return ResponseEntity.status(HttpStatus.CREATED).body(booking);
    }

    @PostMapping("/api/events/{eventId}/seats/{seatId}/release")
    public ResponseEntity<Void> releaseHold(@PathVariable Long eventId,
                                             @PathVariable String seatId,
                                             @AuthenticationPrincipal UserDetails principal) {
        bookingService.releaseHold(eventId, seatId, principal.getUsername());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/bookings/me")
    public List<BookingDto> myBookings(@AuthenticationPrincipal UserDetails principal) {
        return bookingService.myBookings(principal.getUsername());
    }
}
