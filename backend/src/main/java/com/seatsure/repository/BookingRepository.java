package com.seatsure.repository;

import com.seatsure.model.Booking;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByUserUsernameOrderByBookedAtDesc(String username);
    List<Booking> findByEventId(Long eventId);
    Optional<Booking> findByEventIdAndSeatId(Long eventId, String seatId);
    boolean existsByEventIdAndSeatId(Long eventId, String seatId);
}
