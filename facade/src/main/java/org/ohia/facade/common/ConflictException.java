package org.ohia.facade.common;

/** What was asked does not fit the state that the record is in now. Maps to HTTP 409. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
