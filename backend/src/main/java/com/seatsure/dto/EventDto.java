package com.seatsure.dto;

import java.time.LocalDateTime;
import java.util.List;

public record EventDto(Long id, String name, String venue, LocalDateTime eventDate, List<String> seatIds) {
}
