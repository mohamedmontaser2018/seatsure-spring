import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { EventDto, SeatStatusDto } from './models';

@Injectable({ providedIn: 'root' })
export class EventService {
  constructor(private http: HttpClient) {}

  listEvents(): Observable<EventDto[]> {
    return this.http.get<EventDto[]>(`${environment.apiUrl}/events`);
  }

  getEvent(eventId: number): Observable<EventDto> {
    return this.http.get<EventDto>(`${environment.apiUrl}/events/${eventId}`);
  }

  getSeats(eventId: number): Observable<SeatStatusDto[]> {
    return this.http.get<SeatStatusDto[]>(`${environment.apiUrl}/events/${eventId}/seats`);
  }
}
