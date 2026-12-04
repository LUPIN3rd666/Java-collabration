package com.trading.engine;

import com.trading.model.DepthLevel;
import com.trading.model.Order;
import com.trading.model.Side;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;

/**
 * Limit order book of a single stock.
 *
 * <p>The book holds two priority queues, exactly as described in the course
 * specification:</p>
 * <ul>
 *   <li><strong>bids</strong> (buy orders): highest price first, and for equal
 *       prices the earliest order first;</li>
 *   <li><strong>asks</strong> (sell orders): lowest price first, and for equal
 *       prices the earliest order first.</li>
 * </ul>
 *
 * <p>{@code PriorityQueue} only exposes the best element efficiently, so an
 * auxiliary {@code HashMap} keeps a reference by order id. That makes
 * cancellation and self-trade protection possible without scanning the heap.</p>
 *
 * <p><strong>Thread safety:</strong> this class is <em>not</em> synchronized. It
 * is only accessed while the owning {@link MatchingEngine} holds its lock.
 * Published state is shared through {@link com.trading.model.MarketDepth}
 * snapshots instead.</p>
 */
public final class OrderBook {

    private final String symbol;

    /** Buy orders: price descending, then sequence ascending. */
    private final PriorityQueue<Order> bids;

    /** Sell orders: price ascending, then sequence ascending. */
    private final PriorityQueue<Order> asks;

    /** Active orders by id, for O(1) lookup. */
    private final Map<Long, Order> ordersById = new HashMap<>();

    public OrderBook(String symbol) {
        this.symbol = symbol;

        Comparator<Order> bidOrder = Comparator
                .comparingDouble(Order::getPrice)
                .reversed()
                .thenComparingLong(Order::getSequence);

        Comparator<Order> askOrder = Comparator
                .comparingDouble(Order::getPrice)
                .thenComparingLong(Order::getSequence);

        this.bids = new PriorityQueue<>(bidOrder);
        this.asks = new PriorityQueue<>(askOrder);
    }

    /**
     * Adds a resting order to the correct side.
     */
    public void add(Order order) {
        if (!order.isActive() || order.getRemainingQuantity() <= 0) {
            throw new IllegalArgumentException("Only active, non-empty orders can rest in the book: " + order);
        }
        if (!symbol.equals(order.getSymbol())) {
            throw new IllegalArgumentException("Order " + order.getId() + " belongs to " + order.getSymbol());
        }
        if (ordersById.putIfAbsent(order.getId(), order) != null) {
            throw new IllegalArgumentException("Order " + order.getId() + " is already in the book");
        }
        queue(order.getSide()).add(order);
    }

    /**
     * Removes an order from the book.
     *
     * @return {@code true} when the order was present
     */
    public boolean remove(Order order) {
        Order removed = ordersById.remove(order.getId());
        return removed != null && queue(order.getSide()).remove(removed);
    }

    /**
     * @return the order with this id, or {@code null}
     */
    public Order get(long orderId) {
        return ordersById.get(orderId);
    }

    /**
     * @return best price on the given side, or {@link Double#NaN} when empty
     */
    public double getBestPrice(Side side) {
        Order best = queue(side).peek();
        return best == null ? Double.NaN : best.getPrice();
    }

    public Order peekBest(Side side) {
        return queue(side).peek();
    }

    public Order pollBest(Side side) {
        Order best = queue(side).poll();
        if (best != null) {
            ordersById.remove(best.getId());
        }
        return best;
    }

    public boolean isEmpty(Side side) {
        return queue(side).isEmpty();
    }

    public int getOrderCount() {
        return ordersById.size();
    }

    public String getSymbol() {
        return symbol;
    }

    /**
     * @return aggregated depth levels, best price first, at most
     *         {@code maxLevels} entries
     */
    public List<DepthLevel> getDepth(Side side, int maxLevels) {
        Comparator<Double> priceOrder = side == Side.BUY
                ? Comparator.reverseOrder()
                : Comparator.naturalOrder();

        Map<Double, int[]> aggregate = new TreeMap<>(priceOrder);
        for (Order order : queue(side)) {
            int[] cell = aggregate.computeIfAbsent(order.getPrice(), price -> new int[2]);
            cell[0] += order.getRemainingQuantity();
            cell[1] += 1;
        }

        List<DepthLevel> levels = new ArrayList<>(Math.min(maxLevels, aggregate.size()));
        for (Map.Entry<Double, int[]> entry : aggregate.entrySet()) {
            if (levels.size() >= maxLevels) {
                break;
            }
            levels.add(new DepthLevel(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
        }
        return levels;
    }

    /**
     * @return individual orders on one side, best first, at most
     *         {@code limit} entries
     */
    public List<Order> getOrders(Side side, int limit) {
        List<Order> copy = new ArrayList<>(queue(side));
        copy.sort(queue(side).comparator());
        return copy.size() <= limit ? copy : new ArrayList<>(copy.subList(0, limit));
    }

    /**
     * @return total quantity resting on one side
     */
    public int getTotalQuantity(Side side) {
        int total = 0;
        for (Order order : queue(side)) {
            total += order.getRemainingQuantity();
        }
        return total;
    }

    private PriorityQueue<Order> queue(Side side) {
        return side == Side.BUY ? bids : asks;
    }
}
