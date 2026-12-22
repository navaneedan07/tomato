package com.tomato.common.exception;

import org.springframework.http.HttpStatus;

public class InvalidTransitionException extends DomainException {
    public InvalidTransitionException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "UNPROCESSABLE_ENTITY", message);
    }
}
