package com.trading.llm;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe event bus for LLM diagnostics.
 *
 * <p>The LLM strategy runs on the simulation thread for scheduling but receives
 * HTTP results on a client thread. Traces are published to any number of
 * listeners (GUI log, console, tests) without coupling the strategy to a UI.</p>
 */
public final class LlmTelemetry {

    /** Kind of diagnostic event. */
    public enum Type {
        /** Prompt sent to the model. */
        REQUEST,
        /** Raw model content before parsing. */
        RAW_RESPONSE,
        /** Parsed decision summary. */
        PARSED,
        /** Parse/API/validation failure. */
        ERROR,
        /** Agent moved to HALTED. */
        HALT,
        /** Informational note (disabled client, in-flight skip, ...). */
        NOTE
    }

    /** One immutable trace row. */
    public static final class Trace {

        private static final DateTimeFormatter TIME =
                DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

        private final LocalTime time = LocalTime.now();
        private final int tick;
        private final String agentId;
        private final Type type;
        private final String message;

        public Trace(int tick, String agentId, Type type, String message) {
            this.tick = tick;
            this.agentId = agentId;
            this.type = type;
            this.message = message == null ? "" : message;
        }

        public LocalTime getTime() {
            return time;
        }

        public int getTick() {
            return tick;
        }

        public String getAgentId() {
            return agentId;
        }

        public Type getType() {
            return type;
        }

        public String getMessage() {
            return message;
        }

        public String format() {
            return String.format("%s [LLM %s] tick=%d %s", time.format(TIME), agentId, tick, type);
        }
    }

    @FunctionalInterface
    public interface Listener {
        void onTrace(Trace trace);
    }

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean listenerFailureReported = new AtomicBoolean();

    public void addListener(Listener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public void publish(int tick, String agentId, Type type, String message) {
        Trace trace = new Trace(tick, agentId, type, message);
        for (Listener listener : listeners) {
            try {
                listener.onTrace(trace);
            } catch (RuntimeException ex) {
                if (listenerFailureReported.compareAndSet(false, true)) {
                    System.err.println("WARNING: LLM telemetry listener failed: " + ex);
                }
            }
        }
    }
}
