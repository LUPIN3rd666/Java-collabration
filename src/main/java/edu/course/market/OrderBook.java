package edu.course.market;

import java.util.*;
import static edu.course.market.Market.*;

/** 每个股票各持有两条队列。序号严格递增，不依赖时钟精度。 */
final class OrderBook {
    private static final Comparator<Order> PRICE = Comparator.comparing(o -> o.request.price());
    final PriorityQueue<Order> bids = new PriorityQueue<>(PRICE.reversed().thenComparingLong(o -> o.id));
    final PriorityQueue<Order> asks = new PriorityQueue<>(PRICE.thenComparingLong(o -> o.id));
    PriorityQueue<Order> queue(Side side) { return side == Side.BUY ? bids : asks; }
    Depth depth() { return new Depth(levels(bids), levels(asks)); }
    private List<Level> levels(PriorityQueue<Order> queue) {
        Map<java.math.BigDecimal,Long> grouped = new LinkedHashMap<>();
        queue.stream().sorted(queue.comparator()).forEach(o -> grouped.merge(o.request.price(), (long)o.remaining, Long::sum));
        return grouped.entrySet().stream().limit(5).map(e -> new Level(e.getKey(), e.getValue())).toList();
    }
}
