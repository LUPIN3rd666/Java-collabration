package edu.course.market;

import java.math.*;
import java.time.Instant;
import java.util.*;
import static edu.course.market.Market.*;

/** 撮合、冻结、结算、撤单与快照共享此对象监视器，禁止暴露可变账户。 */
public final class MatchingEngine {
    private final Map<String,BigDecimal> prices = new LinkedHashMap<>();
    private final Map<String,OrderBook> books = new LinkedHashMap<>();
    private final Map<String,Account> accounts = new LinkedHashMap<>();
    private final Map<Long,Order> orders = new LinkedHashMap<>();
    private final List<Trade> trades = new ArrayList<>();
    private final BigDecimal initialCash;
    private final Map<String,Long> initialShares = new LinkedHashMap<>();
    private long sequence;
    private State state = State.READY;

    public MatchingEngine(Map<String,BigDecimal> initialPrices, List<Seed> seeds) {
        if (initialPrices.isEmpty() || seeds.isEmpty()) throw new IllegalArgumentException("股票和账户不能为空");
        initialPrices.forEach((s,p) -> { prices.put(s, money(p)); books.put(s, new OrderBook()); });
        for (Seed s : seeds) {
            if (s.id() == null || s.kind() == null || s.name() == null || accounts.containsKey(s.id())) throw new IllegalArgumentException("账户编号重复或信息缺失");
            BigDecimal cash = money(s.cash());
            if (s.holdings().entrySet().stream().anyMatch(e -> !books.containsKey(e.getKey()) || e.getValue() < 0)) throw new IllegalArgumentException("初始持仓无效");
            accounts.put(s.id(), new Account(new Seed(s.id(),s.name(),s.kind(),cash,Map.copyOf(s.holdings())), books.keySet()));
        }
        initialCash = accounts.values().stream().map(a -> a.cash).reduce(BigDecimal.ZERO, BigDecimal::add);
        books.keySet().forEach(s -> initialShares.put(s, accounts.values().stream().mapToLong(a -> a.holdings.get(s)).sum()));
    }
    public static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() <= 0 || value.compareTo(new BigDecimal("1000000000000")) > 0)
            throw new IllegalArgumentException("金额必须大于 0 且不超过 1000000000000");
        try { return value.setScale(2, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException ex) { throw new IllegalArgumentException("价格或金额最多两位小数"); }
    }
    synchronized void start() { if (state != State.READY) throw new IllegalStateException("只能开始尚未运行的模拟"); state=State.RUNNING; }
    synchronized void pause() { requireRunning(); state=State.PAUSED; }
    synchronized void resume() { if(state!=State.PAUSED) throw new IllegalStateException("当前未暂停"); state=State.RUNNING; }
    public synchronized State state() { return state; }
    synchronized AccountView accountSnapshot(String id) { return view(account(id)); }
    synchronized BigDecimal lastPrice(String symbol) { return prices.get(symbol); }
    public synchronized void end() {
        state=State.ENDED;
        for(Order o:orders.values()) if(active(o)) release(o);
        verifyConservation();
    }
    private void requireRunning() { if(state!=State.RUNNING) throw new IllegalStateException("模拟未运行：请开始或继续后再交易"); }
    private Account account(String id) {
        Account a = accounts.get(id); if(a==null) throw new IllegalArgumentException("账户不存在"); return a;
    }
    synchronized void activateDeepSeek() {
        Account a=account("D1");
        a.seed=new Seed("D1","DeepSeek 交易者",Kind.DEEPSEEK,a.seed.cash(),a.seed.holdings());
    }
    private boolean active(Order o) { return !o.cancelled && o.remaining > 0; }

    /** 严格按对手方挂单价格成交；一次提交的全部结算构成原子操作。 */
    public synchronized OrderView submitOrder(Request raw) {
        requireRunning();
        if(raw==null || raw.side()==null || !books.containsKey(raw.symbol())) throw new IllegalArgumentException("股票或买卖方向无效");
        if(raw.quantity()<=0 || raw.quantity()>1_000_000) throw new IllegalArgumentException("数量须为 1 至 1000000 的整数");
        if(raw.type()==null) throw new IllegalArgumentException("请选择订单类型");
        boolean market=raw.type()==OrderType.MARKET;
        if(market && raw.price()!=null) throw new IllegalArgumentException("市价单不填写限价");
        Request r = market ? raw : new Request(raw.account(),raw.symbol(),raw.side(),money(raw.price()),raw.quantity());
        Account a=account(r.account());
        BigDecimal reservation=market ? BigDecimal.ZERO : r.price().multiply(BigDecimal.valueOf(r.quantity()));
        if(r.side()==Side.BUY && a.cash.subtract(a.frozen).compareTo(reservation)<0) throw new IllegalArgumentException("可用资金不足（其他挂单已冻结资金）");
        if(!market && r.side()==Side.SELL && a.available(r.symbol())<r.quantity()) throw new IllegalArgumentException("可用股票不足（不能卖空或重复使用冻结股票）");
        // 提前检查整数容量，确保结算阶段不发生溢出而留下半笔交易。
        if(r.side()==Side.BUY) {
            long pending = orders.values().stream().filter(o -> active(o) && o.request.account().equals(r.account()) && o.request.symbol().equals(r.symbol()) && o.request.side()==Side.BUY).mapToLong(o -> o.remaining).sum();
            if((long)a.holdings.get(r.symbol())+pending+r.quantity()>Integer.MAX_VALUE) throw new IllegalArgumentException("持仓数量超出整数上限");
            a.frozen=a.frozen.add(reservation);
        } else if(!market) a.reserved.merge(r.symbol(),r.quantity(),Integer::sum);
        Order incoming=new Order(++sequence,r); orders.put(incoming.id,incoming);
        OrderBook book=books.get(r.symbol());
        PriorityQueue<Order> opposite=book.queue(r.side()==Side.BUY ? Side.SELL : Side.BUY);
        while(incoming.remaining>0 && !opposite.isEmpty()) {
            Order resting=opposite.peek();
            int cmp=market ? 0 : r.price().compareTo(resting.request.price());
            if(r.side()==Side.BUY ? cmp<0 : cmp>0) break;
            // 演示约定：遇到自己的可成交挂单，撤销旧单后继续，绝不自成交。
            if(resting.request.account().equals(r.account())) { release(resting); continue; }
            int quantity=Math.min(incoming.remaining,resting.remaining);
            // 市价单从未冻结，仅可动用此刻可用的资产。逐档按实际价格计算可成交股数。
            if(market) {
                int available=r.side()==Side.SELL ? a.available(r.symbol()) : a.cash.subtract(a.frozen)
                        .divideToIntegralValue(resting.request.price()).min(BigDecimal.valueOf(quantity)).intValueExact();
                quantity=Math.min(quantity,available);
                if(quantity==0) { incoming.reason=r.side()==Side.BUY ? "可用资金不足" : "可用股票不足"; break; }
            }
            Order buy=r.side()==Side.BUY ? incoming : resting;
            Order sell=r.side()==Side.SELL ? incoming : resting;
            settle(buy,sell,resting.request.price(),quantity);
            incoming.remaining-=quantity; resting.remaining-=quantity;
            if(resting.remaining==0) opposite.remove();
        }
        if(incoming.remaining>0) {
            if(market) {
                incoming.cancelled=true;
                if(incoming.reason.isEmpty()) incoming.reason="对手盘不足";
            } else book.queue(r.side()).add(incoming);
        }
        return incoming.view();
    }
    private void settle(Order buy, Order sell, BigDecimal price, int quantity) {
        Account buyer=account(buy.request.account()), seller=account(sell.request.account());
        String symbol=buy.request.symbol();
        BigDecimal amount=price.multiply(BigDecimal.valueOf(quantity));
        // 解冻的是买方限价金额；扣除的是实际成交额，差额自然回到可用现金。
        if(buy.request.type()==OrderType.LIMIT) buyer.frozen=buyer.frozen.subtract(buy.request.price().multiply(BigDecimal.valueOf(quantity)));
        buyer.cash=buyer.cash.subtract(amount); seller.cash=seller.cash.add(amount);
        buyer.holdings.merge(symbol,quantity,Integer::sum);
        seller.holdings.merge(symbol,-quantity,Integer::sum); if(sell.request.type()==OrderType.LIMIT) seller.reserved.merge(symbol,-quantity,Integer::sum);
        prices.put(symbol,price);
        trades.add(new Trade(trades.size()+1L,symbol,buy.request.account(),sell.request.account(),buy.id,sell.id,price,quantity,Instant.now()));
    }
    public synchronized void cancelOrder(String owner,long id) {
        if(state!=State.RUNNING && state!=State.PAUSED) throw new IllegalStateException("只能撤销运行或暂停中的订单");
        Order o=orders.get(id);
        if(o==null || !o.request.account().equals(owner)) throw new IllegalArgumentException("只能撤销自己的订单");
        if(!active(o)) throw new IllegalArgumentException("该订单已成交或已撤销");
        release(o);
    }
    private void release(Order o) {
        Account a=account(o.request.account());
        if(o.request.side()==Side.BUY) a.frozen=a.frozen.subtract(o.request.price().multiply(BigDecimal.valueOf(o.remaining)));
        else a.reserved.merge(o.request.symbol(),-o.remaining,Integer::sum);
        books.get(o.request.symbol()).queue(o.request.side()).remove(o); o.cancelled=true;
    }
    synchronized List<AccountView> accountViews() { return accounts.values().stream().map(this::view).toList(); }
    public synchronized Snapshot snapshot() {
        List<AccountView> views=new ArrayList<>();
        for(Account a:accounts.values()) views.add(view(a));
        Map<String,Depth> depths=new LinkedHashMap<>(); books.forEach((s,b)->depths.put(s,b.depth()));
        return new Snapshot(state,Collections.unmodifiableMap(new LinkedHashMap<>(prices)),List.copyOf(views),orders.values().stream().map(Order::view).toList(),List.copyOf(trades),Collections.unmodifiableMap(depths));
    }
    private AccountView view(Account a) {
            Map<String,Position> positions=new LinkedHashMap<>(); BigDecimal equity=a.cash;
            for(String s:books.keySet()) {
                positions.put(s,new Position(a.holdings.get(s),a.reserved.get(s)));
                equity=equity.add(prices.get(s).multiply(BigDecimal.valueOf(a.holdings.get(s))));
            }
            BigDecimal pnl=equity.subtract(a.seed.cash());
            return new AccountView(a.seed.id(),a.seed.name(),a.seed.kind(),a.seed.cash(),a.cash,a.frozen,
                    Collections.unmodifiableMap(positions),equity,pnl,pnl.divide(a.seed.cash(),10,RoundingMode.HALF_UP));
    }
    /** 守恒检查覆盖系统流动性账户；市值随价格变动，不应误认为市值恒定。 */
    public synchronized void verifyConservation() {
        BigDecimal total=BigDecimal.ZERO;
        for(Account a:accounts.values()) {
            total=total.add(a.cash);
            if(a.cash.signum()<0 || a.frozen.signum()<0 || a.cash.compareTo(a.frozen)<0) throw new IllegalStateException("现金不变量失效");
            BigDecimal expected=BigDecimal.ZERO;
            for(Order o:orders.values()) if(active(o) && o.request.account().equals(a.seed.id()) && o.request.side()==Side.BUY)
                expected=expected.add(o.request.price().multiply(BigDecimal.valueOf(o.remaining)));
            if(expected.compareTo(a.frozen)!=0) throw new IllegalStateException("冻结现金与挂单不一致");
            for(String s:books.keySet()) {
                long reserved=orders.values().stream().filter(o->active(o)&&o.request.account().equals(a.seed.id())&&o.request.symbol().equals(s)&&o.request.side()==Side.SELL).mapToLong(o->o.remaining).sum();
                if(a.available(s)<0 || a.reserved.get(s)<0 || reserved!=a.reserved.get(s)) throw new IllegalStateException("股票冻结不变量失效");
            }
        }
        if(total.compareTo(initialCash)!=0) throw new IllegalStateException("全市场现金不守恒");
        for(String s:books.keySet()) if(accounts.values().stream().mapToLong(a->a.holdings.get(s)).sum()!=initialShares.get(s)) throw new IllegalStateException("股票总量不守恒："+s);
    }
}
