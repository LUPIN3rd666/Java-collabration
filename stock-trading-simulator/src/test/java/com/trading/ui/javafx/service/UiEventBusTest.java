package com.trading.ui.javafx.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Listener lifecycle: closing a subscription removes it from the bus.
 */
class UiEventBusTest {

    @Test
    @DisplayName("subscriptions are typed and closed explicitly")
    void typedSubscriptionsAndClose() {
        UiEventBus bus = new UiEventBus();
        AtomicInteger strings = new AtomicInteger();
        AtomicInteger ints = new AtomicInteger();

        UiEventBus.Subscription stringSub =
                bus.subscribe(String.class, value -> strings.incrementAndGet());
        bus.subscribe(Integer.class, value -> ints.incrementAndGet());

        bus.publish("a");
        bus.publish(1);
        bus.publish("b");

        assertEquals(2, strings.get());
        assertEquals(1, ints.get());
        assertEquals(2, bus.size());

        stringSub.close();
        bus.publish("c");

        assertEquals(2, strings.get());
        assertEquals(1, bus.size());
    }

    @Test
    @DisplayName("closing twice is safe")
    void closeIsIdempotent() {
        UiEventBus bus = new UiEventBus();
        UiEventBus.Subscription sub = bus.subscribe(String.class, value -> {
        });
        sub.close();
        sub.close();
        assertEquals(0, bus.size());
    }
}
