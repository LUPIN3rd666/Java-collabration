package edu.course.market;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static edu.course.market.Market.*;

class MatchingEngineTest {
    static BigDecimal b(String s) { return new BigDecimal(s); }
    static void money(String expected,BigDecimal actual) { assertEquals(0,b(expected).compareTo(actual),actual.toPlainString()); }
    MatchingEngine engine;
    @BeforeEach void setup() {
        engine=new MatchingEngine(new LinkedHashMap<>(Map.of("AAA",b("150"),"BBB",b("90"),"CCC",b("70"))),List.of(
                new Seed("B","Buyer",Kind.HUMAN,b("1000000"),Map.of()),
                new Seed("S1","Seller1",Kind.LOCAL,b("1000000"),Map.of("AAA",10000,"BBB",10000)),
                new Seed("S2","Seller2",Kind.LOCAL,b("1000000"),Map.of("AAA",10000,"BBB",10000))));
        engine.start();
    }
    OrderView order(String id,String symbol,Side side,String price,int q) { return engine.submitOrder(new Request(id,symbol,side,b(price),q)); }
    @AfterEach void invariants() { engine.verifyConservation(); }
    @Test void required149Example() {
        order("S1","AAA",Side.SELL,"149",50);
        OrderView buy=order("B","AAA",Side.BUY,"150",100);
        Snapshot s=engine.snapshot(); Trade t=s.trades().getFirst();
        money("149",t.price()); assertEquals(50,t.quantity()); money("7450",t.amount());
        money("992550",s.account("B").cash()); money("7500",s.account("B").frozenCash());
        assertEquals(50,buy.remaining()); money("150",s.depths().get("AAA").bids().getFirst().price());
        assertEquals(50,s.account("B").positions().get("AAA").total());
        money("149",s.prices().get("AAA"));
    }
    @Test void priceBeforeTimeAndContinuousPartialFills() {
        order("S1","AAA",Side.SELL,"151",20);
        order("S1","AAA",Side.SELL,"149",20);
        order("S2","AAA",Side.SELL,"150",20);
        OrderView buy=order("B","AAA",Side.BUY,"151",50);
        assertEquals(List.of(b("149.00"),b("150.00"),b("151.00")),engine.snapshot().trades().stream().map(Trade::price).toList());
        assertEquals(List.of(20,20,10),engine.snapshot().trades().stream().map(Trade::quantity).toList());
        assertEquals(Status.FILLED,buy.status()); assertEquals(10,engine.snapshot().depths().get("AAA").asks().getFirst().quantity());
    }
    @Test void samePriceUsesIncreasingSequence() {
        OrderView first=order("S2","AAA",Side.SELL,"150",20), second=order("S1","AAA",Side.SELL,"150",20);
        assertTrue(first.sequence()<second.sequence()); order("B","AAA",Side.BUY,"150",30);
        assertEquals(List.of("S2","S1"),engine.snapshot().trades().stream().map(Trade::seller).toList());
    }
    @Test void incomingSellUsesRestingBuyPriceAndHighestFirst() {
        order("B","AAA",Side.BUY,"152",10); order("S2","AAA",Side.BUY,"153",10);
        order("S1","AAA",Side.SELL,"149",15);
        assertEquals(List.of(b("153.00"),b("152.00")),engine.snapshot().trades().stream().map(Trade::price).toList());
    }
    @Test void samePriceBuyTimePriority() {
        order("B","AAA",Side.BUY,"150",10); order("S2","AAA",Side.BUY,"150",10);
        order("S1","AAA",Side.SELL,"149",15);
        assertEquals(List.of("B","S2"),engine.snapshot().trades().stream().map(Trade::buyer).toList());
    }
    @Test void independentBooksAndNoTradeNoPriceChange() {
        order("S1","BBB",Side.SELL,"1",10); order("B","AAA",Side.BUY,"200",10);
        assertTrue(engine.snapshot().trades().isEmpty()); money("150",engine.snapshot().prices().get("AAA")); money("90",engine.snapshot().prices().get("BBB"));
    }
    @Test void rejectInsufficientCashWithoutMutation() {
        order("B","AAA",Side.BUY,"100",9000);
        assertThrows(IllegalArgumentException.class,()->order("B","AAA",Side.BUY,"100",2000));
        assertEquals(1,engine.snapshot().orders().size()); money("900000",engine.snapshot().account("B").frozenCash());
    }
    @Test void rejectInsufficientSharesAndFrozenReuse() {
        assertThrows(IllegalArgumentException.class,()->order("B","AAA",Side.SELL,"150",1));
        order("S1","AAA",Side.SELL,"150",10000);
        assertThrows(IllegalArgumentException.class,()->order("S1","AAA",Side.SELL,"150",1));
    }
    @ParameterizedTest @ValueSource(strings={"0","-1","0.001","1000000000001"}) void invalidPrices(String p) {
        assertThrows(IllegalArgumentException.class,()->order("B","AAA",Side.BUY,p,1)); assertTrue(engine.snapshot().orders().isEmpty());
    }
    @ParameterizedTest @ValueSource(ints={0,-1,1000001,Integer.MAX_VALUE}) void invalidQuantities(int n) {
        assertThrows(IllegalArgumentException.class,()->order("B","AAA",Side.BUY,"100",n));
    }
    @Test void invalidFields() {
        assertThrows(IllegalArgumentException.class,()->engine.submitOrder(null));
        assertThrows(IllegalArgumentException.class,()->engine.submitOrder(new Request("B","AAA",null,b("1"),1)));
        assertThrows(IllegalArgumentException.class,()->engine.submitOrder(new Request("B","AAA",Side.BUY,null,1)));
        assertThrows(IllegalArgumentException.class,()->order("B","INVALID",Side.BUY,"100",1));
        assertThrows(IllegalArgumentException.class,()->order("unknown","AAA",Side.BUY,"100",1));
    }
    @Test void cancelOnlyRemainingBuyAndReleaseDifference() {
        order("S1","AAA",Side.SELL,"149",50); OrderView buy=order("B","AAA",Side.BUY,"150",100);
        assertThrows(IllegalArgumentException.class,()->engine.cancelOrder("S1",buy.id()));
        engine.cancelOrder("B",buy.id()); AccountView a=engine.snapshot().account("B");
        money("0",a.frozenCash()); money("992550",a.availableCash()); assertEquals(50,a.positions().get("AAA").total());
        assertThrows(IllegalArgumentException.class,()->engine.cancelOrder("B",buy.id()));
    }
    @Test void cancelOnlyRemainingSell() {
        OrderView sell=order("S1","AAA",Side.SELL,"149",100); order("B","AAA",Side.BUY,"150",30);
        assertEquals(70,engine.snapshot().account("S1").positions().get("AAA").frozen());
        engine.cancelOrder("S1",sell.id()); Position p=engine.snapshot().account("S1").positions().get("AAA"); assertEquals(9970,p.total()); assertEquals(0,p.frozen());
    }
    @Test void filledCannotBeCancelled() {
        OrderView sell=order("S1","AAA",Side.SELL,"100",1); order("B","AAA",Side.BUY,"100",1);
        assertThrows(IllegalArgumentException.class,()->engine.cancelOrder("S1",sell.id()));
    }
    @Test void selfCrossCancelsRestingOrderAndContinues() {
        OrderView self=order("S1","AAA",Side.SELL,"149",10); order("S2","AAA",Side.SELL,"150",10);
        order("S1","AAA",Side.BUY,"150",20);
        assertEquals(Status.CANCELLED,engine.snapshot().orders().stream().filter(o->o.id()==self.id()).findFirst().orElseThrow().status());
        assertEquals(1,engine.snapshot().trades().size()); assertEquals("S2",engine.snapshot().trades().getFirst().seller());
    }
    @Test void aggregatesTopFiveInCorrectOrder() {
        for(int i=0;i<7;i++) order("S1","AAA",Side.SELL,""+(150+i),10);
        order("S2","AAA",Side.SELL,"150.00",20);
        for(int i=0;i<7;i++) order("B","AAA",Side.BUY,""+(140+i),10);
        Depth depth=engine.snapshot().depths().get("AAA"); assertEquals(5,depth.asks().size()); assertEquals(30,depth.asks().getFirst().quantity());
        money("150",depth.asks().getFirst().price()); money("146",depth.bids().getFirst().price());
    }
    @Test void immutableSnapshotCannotChangeAssets() {
        Snapshot s=engine.snapshot();
        assertThrows(UnsupportedOperationException.class,()->s.prices().put("AAA",b("1")));
        assertThrows(UnsupportedOperationException.class,()->s.account("B").positions().clear());
        assertThrows(UnsupportedOperationException.class,()->s.orders().clear());
    }
    @Test void lifecycleStopsTradingAndReleasesAll() {
        OrderView buy=order("B","AAA",Side.BUY,"100",10); engine.pause();
        assertThrows(IllegalStateException.class,()->order("B","AAA",Side.BUY,"100",1));
        engine.cancelOrder("B",buy.id()); engine.resume(); order("S1","AAA",Side.SELL,"149",100); engine.end();
        assertThrows(IllegalStateException.class,()->order("B","AAA",Side.BUY,"150",1));
        engine.snapshot().accounts().forEach(a->{ money("0",a.frozenCash()); a.positions().values().forEach(p->assertEquals(0,p.frozen())); });
    }
    @Test void concurrentSubmissionsAreAtomicAndConserveAssets() throws Exception {
        order("S1","AAA",Side.SELL,"100",1000);
        try(ExecutorService pool=Executors.newFixedThreadPool(12)) {
            List<Callable<Void>> jobs=new ArrayList<>();
            for(int i=0;i<1000;i++) jobs.add(()->{ order("B","AAA",Side.BUY,"100",1); engine.verifyConservation(); return null; });
            for(Future<Void> result:pool.invokeAll(jobs)) result.get();
        }
        Snapshot s=engine.snapshot(); assertEquals(1000,s.trades().size()); assertEquals(1000,s.account("B").positions().get("AAA").total()); money("900000",s.account("B").cash());
        assertEquals(1000,s.trades().stream().map(Trade::id).distinct().count()); assertEquals(1000,s.trades().stream().map(Trade::buyOrder).distinct().count());
    }
    @Test void concurrentCancelAndTradeCannotDoubleRelease() throws Exception {
        OrderView sell=order("S1","AAA",Side.SELL,"100",100);
        try(ExecutorService pool=Executors.newFixedThreadPool(2)) {
            CountDownLatch ready=new CountDownLatch(1);
            Future<?> a=pool.submit(()->{ try { ready.await(); engine.cancelOrder("S1",sell.id()); } catch(IllegalArgumentException ignored) {} catch(InterruptedException e) { Thread.currentThread().interrupt(); } });
            Future<?> b=pool.submit(()->{ try { ready.await(); order("B","AAA",Side.BUY,"100",100); } catch(InterruptedException e) { Thread.currentThread().interrupt(); } });
            ready.countDown(); a.get(); b.get();
        }
        assertTrue(engine.snapshot().trades().size()<=1); engine.end();
    }
}
