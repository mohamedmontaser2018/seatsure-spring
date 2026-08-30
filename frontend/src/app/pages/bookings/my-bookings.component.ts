import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { BookingService } from '../../core/booking.service';
import { BookingDto } from '../../core/models';

@Component({
  selector: 'app-my-bookings',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './my-bookings.component.html',
  styleUrl: './my-bookings.component.scss'
})
export class MyBookingsComponent implements OnInit {
  bookings: BookingDto[] = [];
  loading = true;
  error: string | null = null;

  constructor(private bookingService: BookingService) {}

  ngOnInit(): void {
    this.bookingService.myBookings().subscribe({
      next: (bookings) => {
        this.bookings = bookings;
        this.loading = false;
      },
      error: () => {
        this.error = 'Could not load your bookings.';
        this.loading = false;
      }
    });
  }
}
