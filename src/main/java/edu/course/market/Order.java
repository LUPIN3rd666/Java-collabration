package edu.course.market;

import java.time.Instant;
import static edu.course.market.Market.*;

final class Order {
    final long id;
    final Request request;
    final Instant time = Instant.now();
    int remaining;
    boolean cancelled;
    String reason="";
    Order(long id, Request request) { this.id=id; this.request=request; remaining=request.quantity(); }
    OrderView view() {
        Status status = cancelled ? Status.CANCELLED : remaining == 0 ? Status.FILLED :
                remaining == request.quantity() ? Status.OPEN : Status.PARTIAL;
        return new OrderView(id, request.account(), request.symbol(), request.side(), request.price(),
                request.quantity(), remaining, status, id, time, request.type(), reason);
    }
}
