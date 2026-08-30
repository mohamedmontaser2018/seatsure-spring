package com.seatsure.controller;

import com.seatsure.dto.EventDto;
import com.seatsure.dto.SeatStatusDto;
import com.seatsure.service.EventService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/events")
@RequiredArgsConstructor
public class EventController {

    private final EventService eventService;

    @GetMapping
    public List<EventDto> listEvents() {
        return eventService.listEvents();
    }

    @GetMapping("/{eventId}")
    public EventDto getEvent(@PathVariable Long eventId) {
        return eventService.getEvent(eventId);
    }

    @GetMapping("/{eventId}/seats")
    public List<SeatStatusDto> getSeats(@PathVariable Long eventId,
                                         @AuthenticationPrincipal UserDetails principal) {
        String username = principal == null ? null : principal.getUsername();
        return eventService.getSeatAvailability(eventId, username);
    }
}
