package edu.course.market;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** 对外只提供不可变记录；界面与策略不能修改引擎内部资产。 */
public final class Market {
    private Market() {}
    public enum Side { BUY, SELL; public String toString() { return this == BUY ? "买入" : "卖出"; } }
    public enum State { READY, RUNNING, PAUSED, ENDED }
    public enum Kind { HUMAN, LOCAL, DEEPSEEK, RESERVE, LIQUIDITY }
    public enum OrderType { LIMIT, MARKET; public String toString() { return this == LIMIT ? "限价单" : "市价单"; } }
    public enum Status { OPEN, PARTIAL, FILLED, CANCELLED }
    public record Seed(String id, String name, Kind kind, BigDecimal cash, Map<String,Integer> holdings) {}
    public record Request(String account, String symbol, Side side, BigDecimal price, int quantity, OrderType type) {
        public Request(String account,String symbol,Side side,BigDecimal price,int quantity) { this(account,symbol,side,price,quantity,OrderType.LIMIT); }
    }
    public record OrderView(long id, String account, String symbol, Side side, BigDecimal price,
                            int quantity, int remaining, Status status, long sequence, Instant time, OrderType type, String reason) {}
    public record Trade(long id, String symbol, String buyer, String seller, long buyOrder, long sellOrder,
                        BigDecimal price, int quantity, Instant time) {
        public BigDecimal amount() { return price.multiply(BigDecimal.valueOf(quantity)); }
    }
    public record Position(int total, int frozen) { public int available() { return total - frozen; } }
    public record AccountView(String id, String name, Kind kind, BigDecimal initialCash, BigDecimal cash,
                              BigDecimal frozenCash, Map<String,Position> positions, BigDecimal equity,
                              BigDecimal pnl, BigDecimal returnRate) {
        public BigDecimal availableCash() { return cash.subtract(frozenCash); }
    }
    public record Level(BigDecimal price, long quantity) {}
    public record Depth(List<Level> bids, List<Level> asks) {}
    public record Snapshot(State state, Map<String,BigDecimal> prices, List<AccountView> accounts,
                           List<OrderView> orders, List<Trade> trades, Map<String,Depth> depths) {
        public AccountView account(String id) { return accounts.stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow(); }
        public List<AccountView> ranking() {
            return accounts.stream().filter(a -> a.kind() != Kind.LIQUIDITY && a.kind() != Kind.RESERVE)
                    .sorted(Comparator.comparing(AccountView::returnRate).reversed().thenComparing(AccountView::id)).toList();
        }
    }
}
