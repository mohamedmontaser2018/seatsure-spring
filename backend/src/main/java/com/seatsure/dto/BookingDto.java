package com.seatsure.dto;

import java.time.Instant;

public record BookingDto(Long id, Long eventId, String eventName, String seatId, String username, Instant bookedAt) {
}
