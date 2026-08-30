package com.seatsure.dto;

public record SeatStatusDto(String seatId, SeatStatus status, boolean heldByMe) {
}
