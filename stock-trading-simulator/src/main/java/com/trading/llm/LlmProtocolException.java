package com.trading.llm;

/**
 * Raised when the model response is not the strict JSON protocol.
 */
public class LlmProtocolException extends RuntimeException {

    public LlmProtocolException(String message) {
        super(message);
    }

    public LlmProtocolException(String message, Throwable cause) {
        super(message, cause);
    }
}
