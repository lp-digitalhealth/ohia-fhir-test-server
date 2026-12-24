package org.ohia.facade.common;

/** The database that holds the medical practice's records is not configured or does not answer. */
public class EhrUnavailableException extends RuntimeException {
    public EhrUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
