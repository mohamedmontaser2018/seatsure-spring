package com.seatsure.service;

import com.seatsure.dto.EventDto;
import com.seatsure.dto.SeatStatus;
import com.seatsure.dto.SeatStatusDto;
import com.seatsure.exception.ResourceNotFoundException;
import com.seatsure.model.Event;
import com.seatsure.repository.BookingRepository;
import com.seatsure.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EventService {

    private final EventRepository eventRepository;
    private final BookingRepository bookingRepository;
    private final SeatHoldService seatHoldService;

    public List<EventDto> listEvents() {
        return eventRepository.findAll().stream().map(this::toDto).toList();
    }

    public EventDto getEvent(Long eventId) {
        return toDto(findEvent(eventId));
    }

    public Event findEvent(Long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
    }

    /**
     * Live seat availability: BOOKED comes from the relational store,
     * everything else is derived live from current Redis hold state -
     * a seat automatically reappears as AVAILABLE the instant its Redis
     * hold key expires, with no batch job needed to reconcile it.
     */
    public List<SeatStatusDto> getSeatAvailability(Long eventId, String requestingUsername) {
        Event event = findEvent(eventId);
        var bookedSeats = bookingRepository.findByEventId(eventId).stream()
                .map(b -> b.getSeatId())
                .collect(java.util.stream.Collectors.toSet());

        return event.getSeatIds().stream().map(seatId -> {
            if (bookedSeats.contains(seatId)) {
                return new SeatStatusDto(seatId, SeatStatus.BOOKED, false);
            }
            String holder = seatHoldService.currentHolder(eventId, seatId);
            if (holder != null) {
                boolean heldByMe = requestingUsername != null && Objects.equals(holder, requestingUsername);
                return new SeatStatusDto(seatId, SeatStatus.HELD, heldByMe);
            }
            return new SeatStatusDto(seatId, SeatStatus.AVAILABLE, false);
        }).toList();
    }

    private EventDto toDto(Event event) {
        return new EventDto(event.getId(), event.getName(), event.getVenue(), event.getEventDate(), event.getSeatIds());
    }
}
