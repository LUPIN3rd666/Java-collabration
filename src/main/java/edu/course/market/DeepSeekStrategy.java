package edu.course.market;

import java.math.*;
import java.util.*;
import static edu.course.market.Market.*;

/** 课程模拟策略：模型选择订单，Java 只提供事实和检查资金边界，不替模型买卖。 */
final class DeepSeekStrategy {
    static final String NAME="积极交易：观察短期涨跌，分批买入，考虑止盈止损";
    static final String SUMMARY="每次计划买入约可用现金的20%；股票和待买订单合计不超过总资产60%，单只不超过40%。"
            +"浮盈达到0.5%考虑卖出一半，浮亏达到0.5%优先考虑卖出；没有合理机会可以等待。阈值仅用于课程模拟。";
    static final String INSTRUCTION="""
            You are D1 in a short classroom stock simulation, using an ACTIVE strategy.
            Choose ONE BUY, SELL or WAIT yourself; never invent market data. These are simulation rules, not real investment advice.
            PRIORITIES:
            1. For owned shares, if sellProfitPercent <= -0.5, prioritize selling available shares to limit loss.
               If sellProfitPercent >= 0.5, consider selling half of available shares (at least one) to realize a gain.
               If recentChangePercent <= -0.1, consider reducing an existing position even before those thresholds.
            2. Otherwise prefer buying a stock with recentChangePercent >= 0.1 and at least two recent trades.
               If you own no shares, you may make one exploratory buy in a non-falling stock with at least two trades.
               Plan around 20% of available cash, within maxBuyQuantity. Do not automatically choose one share when a larger order fits.
            3. Avoid duplicate orders when hasPendingOrder is true. If quotes/liquidity/budget are missing or no rule fits, WAIT.
            Recent changes use the last up to 20 actual trades, NOT a fixed time period. Small samples are uncertain.
            Prefer a BUY limit at best ask and a SELL limit at best bid to seek execution; execution is never guaranteed.
            Cash, positions and pending orders constrain all decisions. Never sell more than availableShares.
            maxBuyQuantity includes a per-order cash budget and 60% total / 40% per-stock exposure limits.
            Return only JSON with one brief Chinese reason (at most 40 Chinese characters):
            {"action":"BUY","symbol":"AAPL","price":10.25,"quantity":1,"reason":"近期上涨，分批买入"}
            SELL uses the same fields. WAIT uses {"action":"WAIT","reason":"没有符合条件的机会"}.
            Price must be positive with at most two decimals; quantity must be a positive integer.
            """;
    private static final MathContext MC=MathContext.DECIMAL64;
    private record Lot(BigDecimal price,int quantity) {}

    /** 统计当前剩余持仓成本；卖出按 FIFO 扣除，与表现统计使用同一口径。 */
    private static Map<String,Deque<Lot>> remainingLots(Snapshot snapshot) {
        Map<String,Deque<Lot>> lots=new HashMap<>();
        for(Trade t:snapshot.trades()) {
            if(!t.buyer().equals("D1") && !t.seller().equals("D1")) continue;
            Deque<Lot> queue=lots.computeIfAbsent(t.symbol(),s->new ArrayDeque<>());
            if(t.buyer().equals("D1")) { queue.addLast(new Lot(t.price(),t.quantity())); continue; }
            int left=t.quantity();
            while(left>0) {
                Lot lot=queue.removeFirst(); int consumed=Math.min(left,lot.quantity());
                left-=consumed;
                if(consumed<lot.quantity()) queue.addFirst(new Lot(lot.price(),lot.quantity()-consumed));
            }
        }
        return lots;
    }
    private static boolean pending(OrderView order) {
        return order.account().equals("D1") && (order.status()==Status.OPEN || order.status()==Status.PARTIAL);
    }
    static BigDecimal buyBudget(Snapshot snapshot,String symbol) {
        AccountView a=snapshot.account("D1");
        BigDecimal invested=a.equity().subtract(a.cash());
        BigDecimal pendingSymbol=snapshot.orders().stream()
                .filter(o->pending(o) && o.symbol().equals(symbol) && o.side()==Side.BUY)
                .map(o->o.price().multiply(BigDecimal.valueOf(o.remaining()))).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal held=snapshot.prices().get(symbol).multiply(BigDecimal.valueOf(a.positions().get(symbol).total()));
        return a.availableCash().multiply(new BigDecimal("0.20"))
                .min(a.equity().multiply(new BigDecimal("0.60")).subtract(invested).subtract(a.frozenCash()))
                .min(a.equity().multiply(new BigDecimal("0.40")).subtract(held).subtract(pendingSymbol))
                .max(BigDecimal.ZERO);
    }
    /** 价格变动后重新检查，不修改模型的价格或数量，不把超限订单偷偷缩小。 */
    static void validateBuy(Request order,Snapshot current) {
        if(order.side()==Side.BUY && order.price().multiply(BigDecimal.valueOf(order.quantity()))
                .compareTo(buyBudget(current,order.symbol()))>0)
            throw new IllegalArgumentException("超过积极策略的单次买入或持仓上限");
    }
    static Map<String,Object> context(Snapshot snapshot) {
        AccountView a=snapshot.account("D1");
        Map<String,Deque<Lot>> lots=remainingLots(snapshot);
        List<Object> stocks=new ArrayList<>();
        snapshot.depths().forEach((symbol,depth)-> {
            List<Trade> all=snapshot.trades().stream().filter(t->t.symbol().equals(symbol)).toList();
            List<Trade> recent=all.subList(Math.max(0,all.size()-20),all.size());
            Deque<Lot> held=lots.getOrDefault(symbol,new ArrayDeque<>());
            int shares=held.stream().mapToInt(Lot::quantity).sum();
            BigDecimal cost=held.stream().map(l->l.price().multiply(BigDecimal.valueOf(l.quantity())))
                    .reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal average=shares==0?null:cost.divide(BigDecimal.valueOf(shares),MC);
            Map<String,Object> quote=new LinkedHashMap<>();
            quote.put("symbol",symbol);quote.put("last",snapshot.prices().get(symbol));
            quote.put("bid",depth.bids().stream().limit(1).toList());quote.put("ask",depth.asks().stream().limit(1).toList());
            quote.put("availableShares",a.positions().get(symbol).available());quote.put("totalShares",a.positions().get(symbol).total());
            quote.put("hasPendingOrder",snapshot.orders().stream().anyMatch(o->pending(o)&&o.symbol().equals(symbol)));
            quote.put("recentTradeCount",recent.size());
            if(recent.size()>=2) quote.put("recentChangePercent",percent(recent.getLast().price(),recent.getFirst().price()));
            if(average!=null) {
                quote.put("averageCost",average.setScale(4,RoundingMode.HALF_UP));
                if(!depth.bids().isEmpty()) quote.put("sellProfitPercent",percent(depth.bids().getFirst().price(),average));
            }
            quote.put("maxBuyQuantity",depth.asks().isEmpty()?0:buyBudget(snapshot,symbol)
                    .divideToIntegralValue(depth.asks().getFirst().price()).min(BigDecimal.valueOf(1_000_000)).intValue());
            stocks.add(quote);
        });
        return Map.of("availableCash",a.availableCash(),"totalEquity",a.equity(),"stocks",stocks);
    }
    private static BigDecimal percent(BigDecimal price,BigDecimal base) {
        return price.subtract(base).divide(base,MC).multiply(BigDecimal.valueOf(100)).setScale(4,RoundingMode.HALF_UP);
    }
}
