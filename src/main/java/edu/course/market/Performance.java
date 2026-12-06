package edu.course.market;

import java.math.*;
import java.util.*;
import static edu.course.market.Market.*;

/** 每五个模拟秒取样一次。现金和成本始终用十进制，只有标准差使用浮点数。 */
final class Performance {
    static final int PERIOD=5;
    private static final MathContext MC=MathContext.DECIMAL64;
    record Score(BigDecimal drawdown,BigDecimal winRate,Double sharpe,int closedTrades,int returns) {}
    record Group(Kind kind,int count,BigDecimal meanReturn) {}
    private final Map<String,List<BigDecimal>> samples=new LinkedHashMap<>();
    private final Map<String,BigDecimal> initialPrices;
    private int next=PERIOD;
    Performance(Snapshot start) { initialPrices=start.prices(); for(var a:start.accounts()) samples.put(a.id(),new ArrayList<>(List.of(a.equity()))); }
    boolean due(double seconds) { return seconds>=next; }
    void sample(double seconds,List<AccountView> accounts) {
        // 调度延迟跨过多个边界时，账本在上次变更后一直保持当前值。
        while(due(seconds)) { for(var a:accounts) samples.get(a.id()).add(a.equity()); next+=PERIOD; }
    }
    private record Lot(BigDecimal price,int quantity) {}
    Map<String,Score> scores(Snapshot end) {
        Map<String,Score> result=new LinkedHashMap<>();
        for(var a:end.ranking()) {
            int closed=0,wins=0;
            Map<String,Deque<Lot>> lots=new HashMap<>();
            // 玩家开场仅有现金。以每笔成交重新估值，成交本身按同一价格换手，
            // 所以资产变动恰为成交前持股数 × 本次价格变化，能捕捉两个采样点之间的回撤。
            Map<String,Integer> held=new HashMap<>(); Map<String,BigDecimal> prices=new HashMap<>(initialPrices);
            BigDecimal equity=a.initialCash(),peak=equity,drawdown=BigDecimal.ZERO;
            for(var t:end.trades()) {
                BigDecimal previous=prices.put(t.symbol(),t.price());
                equity=equity.add(t.price().subtract(previous).multiply(BigDecimal.valueOf(held.getOrDefault(t.symbol(),0))));
                peak=peak.max(equity); drawdown=drawdown.max(peak.subtract(equity).divide(peak,MC));
                if(!t.buyer().equals(a.id()) && !t.seller().equals(a.id())) continue;
                held.merge(t.symbol(),t.buyer().equals(a.id())?t.quantity():-t.quantity(),Integer::sum);
                var queue=lots.computeIfAbsent(t.symbol(),unused->new ArrayDeque<>());
                if(t.buyer().equals(a.id())) { queue.addLast(new Lot(t.price(),t.quantity())); continue; }
                int left=t.quantity(); BigDecimal cost=BigDecimal.ZERO;
                while(left>0) {
                    Lot lot=queue.removeFirst(); int count=Math.min(left,lot.quantity());
                    cost=cost.add(lot.price().multiply(BigDecimal.valueOf(count))); left-=count;
                    if(lot.quantity()>count) queue.addFirst(new Lot(lot.price(),lot.quantity()-count));
                }
                closed++; if(t.amount().compareTo(cost)>0) wins++;
            }
            result.put(a.id(),score(samples.get(a.id()),end.trades().isEmpty()?null:drawdown,wins,closed));
        }
        return Map.copyOf(result);
    }
    static Score score(List<BigDecimal> grid,BigDecimal drawdown,int wins,int closed) {
        double mean=0,squares=0; int n=0;
        for(int i=1;i<grid.size();i++) {
            BigDecimal previous=grid.get(i-1);
            double r=grid.get(i).subtract(previous).divide(previous,MC).doubleValue();
            n++; double delta=r-mean; mean+=delta/n; squares+=delta*(r-mean);
        }
        Double sharpe=n>=2 && squares>0 ? mean/Math.sqrt(squares/(n-1)) : null;
        return new Score(drawdown,
                closed==0?null:BigDecimal.valueOf(wins).divide(BigDecimal.valueOf(closed),MC),sharpe,closed,n);
    }
    static List<Group> groups(Snapshot snapshot) {
        List<Group> result=new ArrayList<>();
        for(Kind kind:List.of(Kind.HUMAN,Kind.LOCAL,Kind.DEEPSEEK)) {
            var members=snapshot.ranking().stream().filter(a->a.kind()==kind).toList();
            BigDecimal total=members.stream().map(AccountView::returnRate).reduce(BigDecimal.ZERO,BigDecimal::add);
            result.add(new Group(kind,members.size(),members.isEmpty()?null:total.divide(BigDecimal.valueOf(members.size()),MC)));
        }
        return List.copyOf(result);
    }
}
