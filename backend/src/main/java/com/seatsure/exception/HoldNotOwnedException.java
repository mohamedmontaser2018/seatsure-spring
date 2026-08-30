package com.seatsure.exception;

public class HoldNotOwnedException extends RuntimeException {
    public HoldNotOwnedException(String message) {
        super(message);
    }
}
