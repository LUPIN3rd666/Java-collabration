package edu.course.market;

import com.google.gson.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.*;
import java.nio.file.*;
import java.net.http.HttpTimeoutException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static edu.course.market.Market.*;
import static org.junit.jupiter.api.Assertions.*;

class AdvancedTest {
    @TempDir Path temp;
    private static BigDecimal b(String s) { return new BigDecimal(s); }
    private static void amount(String expected, BigDecimal actual) { assertEquals(0,b(expected).compareTo(actual)); }
    MatchingEngine book() {
        var engine=new MatchingEngine(Map.of("X",b("10")),List.of(new Seed("H","H",Kind.HUMAN,b("100"),Map.of()),
            new Seed("L","L",Kind.LOCAL,b("100"),Map.of()),new Seed("S","S",Kind.LIQUIDITY,b("100"),Map.of("X",50))));
        engine.start();return engine;
    }
    private OrderView limit(MatchingEngine e,String id,Side side,String price,int q) {
        return e.submitOrder(new Request(id,"X",side,b(price),q));
    }
    private OrderView market(MatchingEngine e,String id,Side side,int q) {
        return e.submitOrder(new Request(id,"X",side,null,q,OrderType.MARKET));
    }
    @Test void sweepUsesActualPricesWithoutSpendingFrozenCash() {
        var e=book(); limit(e,"H",Side.BUY,"2",10); limit(e,"S",Side.SELL,"12",12); limit(e,"S",Side.SELL,"10",2);
        var r=market(e,"H",Side.BUY,10);
        assertEquals(3,r.remaining()); assertEquals("可用资金不足",r.reason());assertEquals(Status.CANCELLED,r.status());
        var s=e.snapshot();assertEquals(List.of(2,5),s.trades().stream().map(Trade::quantity).toList());
        amount("0",s.account("H").availableCash());amount("20",s.account("H").frozenCash());
        assertEquals(1,s.depths().get("X").bids().size()); amount("2",s.depths().get("X").bids().getFirst().price());e.verifyConservation();
    }
    @Test void sellMarketHonoursFrozenStockAndCannotRest() {
        var e=book(); limit(e,"S",Side.SELL,"20",46);limit(e,"H",Side.BUY,"10",8);
        var r=market(e,"S",Side.SELL,7);assertEquals(3,r.remaining());assertEquals("可用股票不足",r.reason());
        assertEquals(46,e.snapshot().account("S").positions().get("X").frozen());e.verifyConservation();
    }
    @Test void emptyBookAndExhaustedLiquidity() {
        var e=book();assertEquals(5,market(e,"H",Side.BUY,5).remaining());assertTrue(e.snapshot().trades().isEmpty());
        limit(e,"S",Side.SELL,"8",2); var r=market(e,"H",Side.BUY,5);assertEquals(3,r.remaining());
        assertEquals("对手盘不足",r.reason());assertTrue(e.snapshot().depths().get("X").bids().isEmpty());e.verifyConservation();
    }
    @Test void fifoWinsAndIntraperiodDrawdown() {
        var e=book();var perf=new Performance(e.snapshot());
        limit(e,"S",Side.SELL,"10",2);market(e,"H",Side.BUY,2);limit(e,"S",Side.SELL,"20",1);market(e,"H",Side.BUY,1);
        limit(e,"L",Side.BUY,"15",1);market(e,"H",Side.SELL,1); // FIFO成本10，盈利5
        limit(e,"L",Side.BUY,"5",1);market(e,"H",Side.SELL,1); // 成本10，亏损5；20元买入的一股仍未平仓
        perf.sample(5,e.accountViews());var m=perf.scores(e.snapshot()).get("H");
        assertEquals(2,m.closedTrades());amount("0.5",m.winRate()); // 资产 100 → 120 → 105 → 85
        assertEquals(35.0/120,m.drawdown().doubleValue(),1e-12);assertNull(m.sharpe());
        assertNull(perf.scores(e.snapshot()).get("L").winRate()); e.verifyConservation();
    }
    @Test void sharpeUsesOnlyCompleteFiveSecondReturnsAndSampleDeviation() {
        var m=Performance.score(List.of(b("100"),b("110"),b("110")),b("0"),0,0);
        assertEquals(1/Math.sqrt(2),m.sharpe(),1e-12);assertEquals(2,m.returns());assertNull(m.winRate());
        assertNull(Performance.score(List.of(b("100"),b("100"),b("100")),b("0"),0,0).sharpe());
    }
    private final List<CompletableFuture<String>> calls=new ArrayList<>();
    private final List<JsonObject> bodies=new ArrayList<>();
    private final AtomicLong nanos=new AtomicLong();
    Simulation simulation(int cap) throws Exception {
        var c=SimulationConfig.load(Path.of("config/demo.properties"));
        var cfg=new SimulationConfig(c.stocks(),1,1,c.humanCash(),b("1000"),300,1,1000,5,true,c.liquidityCash(),30,2,temp,"deepseek-flash",30,cap);
        var mock=new DeepSeekClient((key,body)->{assertEquals("test-only",key);bodies.add(JsonParser.parseString(body).getAsJsonObject());var f=new CompletableFuture<String>();calls.add(f);return f;});
        var s=new Simulation(cfg,false,(a,id,r,seed)->Optional.empty(),mock,nanos::get);
        s.configureAi("test-only","deepseek-flash");return s;
    }
    String envelope(String content) {return new Gson().toJson(Map.of("choices",List.of(Map.of("finish_reason","stop","message",Map.of("content",content)))));}
    String buy(String price) {return "{\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":"+price+",\"quantity\":1}";}
    @ParameterizedTest @ValueSource(strings={"{}","{action:'WAIT'}","{\"action\":\"WAIT\"}{}","[]","{\"action\":\"BUY\",\"symbol\":\"UNKNOWN\",\"price\":1,\"quantity\":1}","{\"action\":\"SELL\",\"symbol\":\"AAPL\",\"price\":1,\"quantity\":1.5}"})
    void rejectsInvalidDecision(String invalid) {assertThrows(DeepSeekClient.ApiFailure.class,()->DeepSeekClient.decision(invalid,Set.of("AAPL")));}
    @Test void priceRangeAndWait() {
        for(String p:List.of("0","1.001","1000000000001","\"10\"")) assertThrows(DeepSeekClient.ApiFailure.class,()->DeepSeekClient.decision(buy(p),Set.of("AAPL")));
        assertTrue(DeepSeekClient.decision("{\"action\":\"WAIT\"}",Set.of("AAPL")).isEmpty());
    }
    @Test void singleProbeThenGlobalSpacingAndOriginalLimit() throws Exception {
        try(var s=simulation(2)) {
            s.testAi(); assertEquals(State.READY,s.snapshot().state()); assertThrows(IllegalStateException.class,s::testAi);
            calls.getFirst().complete(envelope("{\"ok\":true}"));assertEquals("连接成功",s.aiView().connection());
            s.enableAi(true);s.start(); nanos.set(999_999_999);s.runRound();assertEquals(1,calls.size());
            nanos.incrementAndGet();s.runRound();assertEquals(2,calls.size());var body=bodies.getLast();
            assertEquals("disabled",body.getAsJsonObject("thinking").get("type").getAsString());assertEquals(192,body.get("max_tokens").getAsInt());
            assertTrue(body.toString().contains("availableShares"));assertFalse(body.toString().contains("test-only"));
            calls.getLast().complete(envelope(buy("100.12")));var o=s.snapshot().orders().stream().filter(x->x.account().equals("D1")).findFirst().orElseThrow();
            amount("100.12",o.price());assertEquals(Status.OPEN,o.status());assertTrue(s.aiView().recent().contains("成交 0 股"));
            nanos.addAndGet(29_999_999_999L);s.runRound();assertEquals(2,calls.size());nanos.incrementAndGet();s.runRound();
            calls.getLast().complete(envelope(buy("2000")));assertTrue(s.aiView().recent().contains("订单被拒"));assertEquals(0,s.aiView().left());
            nanos.addAndGet(60_000_000_000L);s.runRound();assertEquals(3,calls.size());
            assertTrue(assertThrows(IllegalStateException.class,s::testAi).getMessage().contains("不代表 DeepSeek 账户余额不足"));s.verify();
        }
    }
    @Test void unlimitedRequestsContinuePastTenButRespectIntervalAndDisable() throws Exception {
        try(var s=simulation(0)) {
            s.enableAi(true);s.start();
            for(int i=0;i<12;i++) {
                s.runRound();assertEquals(i+1,calls.size());
                s.runRound();assertEquals(i+1,calls.size()); // 在途请求不能重复发起。
                calls.getLast().complete(envelope("{\"action\":\"WAIT\"}"));
                nanos.addAndGet(29_999_999_999L);s.runRound();assertEquals(i+1,calls.size());
                nanos.incrementAndGet();
            }
            assertEquals(12,s.aiView().used());assertEquals(-1,s.aiView().left());
            s.testAi();assertEquals(13,calls.size());calls.getLast().complete(envelope("{\"ok\":true}"));
            assertEquals("连接成功",s.aiView().connection());
            s.pause();nanos.addAndGet(30_000_000_000L);s.runRound();assertEquals(13,calls.size());
            s.resume();s.runRound();assertEquals(14,calls.size());calls.getLast().complete(envelope("{\"action\":\"WAIT\"}"));
            s.enableAi(false);nanos.addAndGet(30_000_000_000L);s.runRound();assertEquals(14,calls.size());
            s.verify();
        }
    }
    @Test void configsDefaultToUnlimitedAndStillAcceptExplicitLimits() throws Exception {
        for(String file:List.of("config/demo.properties","config/default.properties")) {
            assertEquals(0,SimulationConfig.load(Path.of(file)).aiLimit());
        }
        String source=Files.readString(Path.of("config/demo.properties"));
        Path cfg=temp.resolve("ai.properties");
        Files.writeString(cfg,source.replaceAll("(?m)^deepseek\\.max\\.requests=.*$",""));
        assertEquals(0,SimulationConfig.load(cfg).aiLimit());
        Files.writeString(cfg,source.replace("deepseek.max.requests=0","deepseek.max.requests=3"));
        assertEquals(3,SimulationConfig.load(cfg).aiLimit());
        Files.writeString(cfg,source.replace("deepseek.max.requests=0","deepseek.max.requests=-1"));
        assertThrows(IllegalArgumentException.class,()->SimulationConfig.load(cfg));
    }
    @ParameterizedTest @ValueSource(strings={"暂停后继续","切换模式","结束","重置"})
    void staleDecisionsNeverSubmit(String action) throws Exception {
        try(var s=simulation(2)) {
            s.enableAi(true);s.start();s.runRound();assertEquals(1,calls.size());
            switch(action){case "暂停后继续"->{s.pause();s.resume();}case "切换模式"->{s.enableAi(false);s.enableAi(true);} default->{s.end();if(action.equals("重置")){s.export().join();while(s.exporting()) Thread.onSpinWait();s.reset();s.start();}}}
            calls.getFirst().complete(envelope(buy("200")));assertTrue(s.snapshot().orders().stream().noneMatch(o->o.account().equals("D1")));s.verify();
        }
    }
    @Test void timeoutAndMalformedReplyConsumeBudgetWithoutRetryOrSensitiveMessages() throws Exception {
        try(var s=simulation(2)) {
            s.start();s.runRound();assertTrue(calls.isEmpty());s.enableAi(true);s.runRound();
            calls.getFirst().completeExceptionally(new HttpTimeoutException("test-only"));assertTrue(s.aiView().recent().contains("超时"));assertFalse(s.aiView().recent().contains("test-only"));
            nanos.addAndGet(30_000_000_000L);s.runRound();calls.getLast().complete(envelope("not JSON")); assertTrue(s.aiView().recent().contains("决策 JSON"));
            s.enableAi(false);s.enableAi(true);nanos.addAndGet(60_000_000_000L);s.runRound();assertEquals(2,calls.size());assertEquals(0,s.aiView().left());
        }
    }
    @Test void actualHttpPostToLoopbackWithTimeoutAndRedactedErrors() throws Exception {
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var observed=new CompletableFuture<List<String>>();
        var requests=new java.util.concurrent.atomic.AtomicInteger();
        var release=new CountDownLatch(1);
        server.createContext("/chat/completions",exchange->{
            try(exchange) {
                int n=requests.incrementAndGet();
                if(n==3) { try {release.await(3,TimeUnit.SECONDS);} catch(InterruptedException ex){Thread.currentThread().interrupt();} return; }
                var text=new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                observed.complete(List.of(exchange.getRequestMethod(),exchange.getRequestHeaders().getFirst("Authorization"),text));
                byte[] body=(n==1?envelope("{\"ok\":true}"):"do not echo test-only").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(n==1?200:401,body.length);exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            int port=server.getAddress().getPort(); var client=DeepSeekClient.loopback(port,java.time.Duration.ofSeconds(3));
            assertTrue(DeepSeekClient.probeOk(client.request("test-only","deepseek-flash",null).get(4,TimeUnit.SECONDS)));
            var sent=observed.get();assertEquals("POST",sent.get(0));assertEquals("Bearer test-only",sent.get(1));
            var body=JsonParser.parseString(sent.get(2)).getAsJsonObject();assertEquals("deepseek-flash",body.get("model").getAsString());
            assertEquals("json_object",body.getAsJsonObject("response_format").get("type").getAsString());
            assertEquals("接口返回 HTTP 401",DeepSeekClient.failure(assertThrows(CompletionException.class,()->client.request("test-only","deepseek-flash",null).join())));
            var slow=DeepSeekClient.loopback(port,java.time.Duration.ofMillis(250));
            assertEquals("请求超时",DeepSeekClient.failure(assertThrows(CompletionException.class,()->slow.request("test-only","deepseek-flash",null).join())));
            assertEquals(3,requests.get());
        } finally { release.countDown();server.stop(0); }
    }
    @Test void duplicateActionIsInvalid() {
        assertThrows(DeepSeekClient.ApiFailure.class,()->DeepSeekClient.decision("{\"action\":\"BUY\",\"action\":\"WAIT\"}",Set.of("AAPL")));
    }
    @Test void marketAndAiTradesAppearInExportsAndGroups() throws Exception {
        try(var s=simulation(2)) {
            s.enableAi(true);s.start();s.runRound();calls.getFirst().complete(envelope(buy("200")));
            s.submit(new Request("H1","AAPL",Side.BUY,null,100,OrderType.MARKET));s.end();s.verify();Path path=s.export().join();
            String orders=Files.readString(path.resolve("orders.csv"));assertTrue(orders.contains("\"MARKET\",\"对手盘不足\""));
            assertTrue(Files.readString(path.resolve("comparison.csv")).contains("\"DEEPSEEK\",\"1\""));
            assertTrue(Files.readString(path.resolve("performance.csv")).contains("\"D1\",\"DEEPSEEK\""));
            assertTrue(s.snapshot().trades().stream().anyMatch(t->t.buyer().equals("D1")));
        }
    }
    @Test void activeStrategyAcceptsReasonsAndDisplaysRealModelDecision() throws Exception {
        try(var s=simulation(0)) {
            s.enableAi(true);s.start();s.runRound();
            assertTrue(bodies.getLast().getAsJsonArray("messages").get(0).getAsJsonObject()
                    .get("content").getAsString().contains("ACTIVE strategy"));
            calls.getLast().complete(envelope(buy("100.12").replace("}",",\"reason\":\"近期上涨，分批买入\"}")));
            assertTrue(s.aiView().recent().contains("近期上涨，分批买入"));
            assertTrue(s.aiView().recent().contains("买入 AAPL 1 股"));
            nanos.addAndGet(30_000_000_000L);s.runRound();
            calls.getLast().complete(envelope("{\"action\":\"WAIT\",\"reason\":\"等待更合适的报价\"}"));
            assertTrue(s.aiView().recent().contains("决定等待；理由：等待更合适的报价"));
            assertEquals(1,s.snapshot().orders().stream().filter(o->o.account().equals("D1")).count());
        }
    }
    @Test void modelOrderExceedingStrategyBudgetIsRejectedWithoutRewritingIt() throws Exception {
        try(var s=simulation(0)) {
            s.enableAi(true);s.start();s.runRound();
            calls.getLast().complete(envelope(buy("200").replace("\"quantity\":1","\"quantity\":2")));
            assertTrue(s.aiView().recent().contains("策略"));
            assertTrue(s.snapshot().orders().stream().noneMatch(o->o.account().equals("D1")));
            amount("1000",s.snapshot().account("D1").cash());s.verify();
        }
    }
}
