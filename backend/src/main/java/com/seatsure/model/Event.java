package com.seatsure.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "event")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String venue;

    @Column(nullable = false)
    private LocalDateTime eventDate;

    /**
     * Simple seat map: an ordered list of seat identifiers (e.g. "A1", "A2", ...).
     * No need for a fancy visual grid for this project - the frontend renders
     * these ids in a grid based on a naming convention.
     */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "event_seats", joinColumns = @JoinColumn(name = "event_id"))
    @Column(name = "seat_id")
    @OrderColumn(name = "seat_order")
    @Builder.Default
    private List<String> seatIds = new ArrayList<>();
}
