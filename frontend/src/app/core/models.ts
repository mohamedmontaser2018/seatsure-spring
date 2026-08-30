export interface AuthResponse {
  token: string;
  username: string;
}

export interface EventDto {
  id: number;
  name: string;
  venue: string;
  eventDate: string;
  seatIds: string[];
}

export type SeatStatusValue = 'AVAILABLE' | 'HELD' | 'BOOKED';

export interface SeatStatusDto {
  seatId: string;
  status: SeatStatusValue;
  heldByMe: boolean;
}

export interface HoldResponse {
  eventId: number;
  seatId: string;
  heldBy: string;
  expiresInSeconds: number;
}

export interface BookingDto {
  id: number;
  eventId: number;
  eventName: string;
  seatId: string;
  username: string;
  bookedAt: string;
}

export interface ApiError {
  timestamp: string;
  status: number;
  error: string;
  message: string;
}
