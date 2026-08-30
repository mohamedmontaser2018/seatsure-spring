package com.seatsure.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "booking", uniqueConstraints = {
        // Defense in depth: even if two confirms somehow both got past the
        // Redis compare-and-delete (they can't, since that's atomic and only
        // one caller ever observes a matching hold owner), the DB itself
        // will never allow the same seat to be booked twice for one event.
        @UniqueConstraint(name = "uk_booking_event_seat", columnNames = {"event_id", "seat_id"})
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @Column(name = "seat_id", nullable = false)
    private String seatId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private Instant bookedAt;
}
