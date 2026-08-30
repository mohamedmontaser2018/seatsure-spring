package com.seatsure.dto;

public record HoldResponse(Long eventId, String seatId, String heldBy, long expiresInSeconds) {
}
