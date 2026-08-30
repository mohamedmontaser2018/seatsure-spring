package com.seatsure.config;

import com.seatsure.model.Event;
import com.seatsure.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds a couple of demo events with a small seat map on startup, so the
 * frontend and smoke tests have something real to hold/book against.
 * Skipped under the "test" profile - tests create their own fixtures.
 */
@Component
@Profile("!test")
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private final EventRepository eventRepository;

    @Override
    public void run(String... args) {
        if (eventRepository.count() > 0) {
            return;
        }

        eventRepository.save(Event.builder()
                .name("Coldplay: Music of the Spheres")
                .venue("Cairo International Stadium")
                .eventDate(LocalDateTime.now().plusDays(30))
                .seatIds(seatGrid("A", 5))
                .build());

        eventRepository.save(Event.builder()
                .name("Cairo Jazz Festival")
                .venue("Al Manara Arts Center")
                .eventDate(LocalDateTime.now().plusDays(14))
                .seatIds(seatGrid("B", 4))
                .build());
    }

    private List<String> seatGrid(String rowPrefix, int perRow) {
        List<String> seats = new ArrayList<>();
        for (char row = 'A'; row <= 'C'; row++) {
            for (int n = 1; n <= perRow; n++) {
                seats.add(rowPrefix + row + n);
            }
        }
        return seats;
    }
}
