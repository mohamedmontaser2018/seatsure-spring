import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { BookingDto, HoldResponse } from './models';

@Injectable({ providedIn: 'root' })
export class BookingService {
  constructor(private http: HttpClient) {}

  holdSeat(eventId: number, seatId: string): Observable<HoldResponse> {
    return this.http.post<HoldResponse>(`${environment.apiUrl}/events/${eventId}/seats/${seatId}/hold`, {});
  }

  confirmHold(eventId: number, seatId: string): Observable<BookingDto> {
    return this.http.post<BookingDto>(`${environment.apiUrl}/events/${eventId}/seats/${seatId}/confirm`, {});
  }

  releaseHold(eventId: number, seatId: string): Observable<void> {
    return this.http.post<void>(`${environment.apiUrl}/events/${eventId}/seats/${seatId}/release`, {});
  }

  myBookings(): Observable<BookingDto[]> {
    return this.http.get<BookingDto[]>(`${environment.apiUrl}/bookings/me`);
  }
}
