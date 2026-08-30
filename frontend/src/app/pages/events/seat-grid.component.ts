import { Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription, interval, switchMap } from 'rxjs';
import { EventService } from '../../core/event.service';
import { BookingService } from '../../core/booking.service';
import { EventDto, SeatStatusDto } from '../../core/models';

@Component({
  selector: 'app-seat-grid',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './seat-grid.component.html',
  styleUrl: './seat-grid.component.scss'
})
export class SeatGridComponent implements OnInit, OnDestroy {
  event: EventDto | null = null;
  seats: SeatStatusDto[] = [];
  loading = true;
  error: string | null = null;
  info: string | null = null;

  /** seatId of the seat this browser is currently attempting/holding, and its countdown */
  myHeldSeat: string | null = null;
  secondsLeft = 0;

  private eventId!: number;
  private pollSub?: Subscription;
  private countdownSub?: Subscription;

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private eventService: EventService,
    private bookingService: BookingService
  ) {}

  ngOnInit(): void {
    this.eventId = Number(this.route.snapshot.paramMap.get('id'));

    this.eventService.getEvent(this.eventId).subscribe({
      next: (event) => (this.event = event),
      error: () => (this.error = 'Event not found.')
    });

    this.refreshSeats();
    this.pollSub = interval(4000)
      .pipe(switchMap(() => this.eventService.getSeats(this.eventId)))
      .subscribe({
        next: (seats) => this.applySeats(seats),
        error: () => {}
      });
  }

  ngOnDestroy(): void {
    this.pollSub?.unsubscribe();
    this.countdownSub?.unsubscribe();
  }

  private refreshSeats(): void {
    this.eventService.getSeats(this.eventId).subscribe({
      next: (seats) => {
        this.applySeats(seats);
        this.loading = false;
      },
      error: () => {
        this.error = 'Could not load seat availability.';
        this.loading = false;
      }
    });
  }

  private applySeats(seats: SeatStatusDto[]): void {
    this.seats = seats;
    const mine = seats.find((s) => s.heldByMe);
    if (!mine) {
      this.myHeldSeat = null;
      this.countdownSub?.unsubscribe();
    }
  }

  selectSeat(seat: SeatStatusDto): void {
    this.error = null;
    this.info = null;

    if (seat.status === 'BOOKED') {
      return;
    }

    if (seat.status === 'HELD' && !seat.heldByMe) {
      this.error = `Seat ${seat.seatId} is currently held by someone else.`;
      return;
    }

    if (seat.status === 'AVAILABLE') {
      this.holdSeat(seat.seatId);
    }
  }

  private holdSeat(seatId: string): void {
    this.bookingService.holdSeat(this.eventId, seatId).subscribe({
      next: (hold) => {
        this.myHeldSeat = seatId;
        this.startCountdown(hold.expiresInSeconds);
        this.refreshSeats();
      },
      error: (err) => {
        this.error = err?.error?.message ?? 'That seat just became unavailable.';
        this.refreshSeats();
      }
    });
  }

  private startCountdown(seconds: number): void {
    this.secondsLeft = seconds;
    this.countdownSub?.unsubscribe();
    this.countdownSub = interval(1000).subscribe(() => {
      this.secondsLeft = Math.max(0, this.secondsLeft - 1);
      if (this.secondsLeft === 0) {
        this.myHeldSeat = null;
        this.countdownSub?.unsubscribe();
        this.refreshSeats();
      }
    });
  }

  confirm(): void {
    if (!this.myHeldSeat) {
      return;
    }
    this.bookingService.confirmHold(this.eventId, this.myHeldSeat).subscribe({
      next: () => {
        this.info = `Seat ${this.myHeldSeat} booked! Redirecting to your bookings...`;
        this.myHeldSeat = null;
        this.countdownSub?.unsubscribe();
        setTimeout(() => this.router.navigate(['/my-bookings']), 1200);
      },
      error: (err) => {
        this.error = err?.error?.message ?? 'Could not confirm the hold - it may have expired.';
        this.refreshSeats();
      }
    });
  }

  release(): void {
    if (!this.myHeldSeat) {
      return;
    }
    this.bookingService.releaseHold(this.eventId, this.myHeldSeat).subscribe({
      next: () => {
        this.myHeldSeat = null;
        this.countdownSub?.unsubscribe();
        this.refreshSeats();
      },
      error: () => this.refreshSeats()
    });
  }

  seatClass(seat: SeatStatusDto): string {
    if (seat.status === 'BOOKED') return 'seat booked';
    if (seat.status === 'HELD' && seat.heldByMe) return 'seat held-by-me';
    if (seat.status === 'HELD') return 'seat held';
    return 'seat available';
  }
}
