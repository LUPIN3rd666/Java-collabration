package edu.course.market;

import java.math.BigDecimal;
import java.util.*;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import static edu.course.market.Market.*;
import static org.junit.jupiter.api.Assertions.*;

class DeepSeekStrategyTest {
    private static BigDecimal b(String value) { return new BigDecimal(value); }
    private MatchingEngine engine() {
        var e=new MatchingEngine(Map.of("X",b("10")),List.of(
                new Seed("D1","AI",Kind.DEEPSEEK,b("1000"),Map.of()),
                new Seed("SYS","系统",Kind.LIQUIDITY,b("10000"),Map.of("X",100))));
        e.start();return e;
    }
    private void order(MatchingEngine e,String id,Side side,String price,int quantity) {
        e.submitOrder(new Request(id,"X",side,b(price),quantity));
    }
    private JsonObject quote(MatchingEngine e) {
        return new Gson().toJsonTree(DeepSeekStrategy.context(e.snapshot())).getAsJsonObject()
                .getAsJsonArray("stocks").get(0).getAsJsonObject();
    }
    @Test void contextUsesRemainingFifoCostActualTradesAndExecutableBid() {
        var e=engine();
        order(e,"SYS",Side.SELL,"10",10);order(e,"D1",Side.BUY,"10",10);
        order(e,"SYS",Side.SELL,"12",10);order(e,"D1",Side.BUY,"12",10);
        order(e,"SYS",Side.BUY,"13",5);order(e,"D1",Side.SELL,"13",5);
        order(e,"SYS",Side.BUY,"11",10);order(e,"SYS",Side.SELL,"12",10);
        var q=quote(e);
        assertEquals(15,q.get("availableShares").getAsInt());
        assertEquals(11.3333,q.get("averageCost").getAsDouble(),0.00001);
        assertEquals(-2.9412,q.get("sellProfitPercent").getAsDouble(),0.00001);
        assertEquals(30,q.get("recentChangePercent").getAsInt());
        assertEquals(3,q.get("recentTradeCount").getAsInt());
        assertEquals(14,q.get("maxBuyQuantity").getAsInt()); // 可用845元的20%=169元，卖一12元。
        e.verifyConservation();
    }
    @Test void pendingBuysCountTowardExposureAndNoDataDoesNotInventSignals() {
        var e=engine();var initial=quote(e);
        assertEquals(0,initial.get("maxBuyQuantity").getAsInt());
        assertFalse(initial.has("averageCost"));assertFalse(initial.has("recentChangePercent"));
        order(e,"D1",Side.BUY,"10",40); // 400元等待成交，已到单只股票40%上限。
        order(e,"SYS",Side.SELL,"11",10);
        var q=quote(e);assertTrue(q.get("hasPendingOrder").getAsBoolean());
        assertEquals(0,q.get("maxBuyQuantity").getAsInt());
        assertThrows(IllegalArgumentException.class,()->DeepSeekStrategy.validateBuy(
                new Request("D1","X",Side.BUY,b("11"),1),e.snapshot()));
        assertDoesNotThrow(()->DeepSeekStrategy.validateBuy(new Request("D1","X",Side.SELL,b("11"),1),e.snapshot()));
        e.verifyConservation(); // 卖出仍由统一引擎检查持仓，策略不代替引擎。
    }
    @Test void trendWindowIsBoundedToTwentyTrades() {
        var e=engine();
        for(int i=1;i<=25;i++) {
            order(e,"SYS",Side.SELL,Integer.toString(i),1);
            order(e,"D1",Side.BUY,Integer.toString(i),1);
        }
        var q=quote(e);assertEquals(20,q.get("recentTradeCount").getAsInt());
        assertEquals(316.6667,q.get("recentChangePercent").getAsDouble(),0.00001); // (25-6)/6。
    }
    @Test void explanationIsOptionalButMalformedOrDuplicateFieldsAreRejected() {
        var wait=DeepSeekClient.parseDecision("{\"action\":\"WAIT\",\"reason\":\"暂无机会\"}",Set.of("X"));
        assertTrue(wait.order().isEmpty());assertEquals("暂无机会",wait.reason());
        assertTrue(DeepSeekClient.decision("{\"action\":\"WAIT\"}",Set.of("X")).isEmpty());
        for(String invalid:List.of("{\"action\":\"WAIT\",\"reason\":123}",
                "{\"action\":\"WAIT\",\"reason\":\"a\",\"reason\":\"b\"}",
                "{\"action\":\"WAIT\",\"reason\":\"a\",\"extra\":1}"))
            assertThrows(DeepSeekClient.ApiFailure.class,()->DeepSeekClient.parseDecision(invalid,Set.of("X")));
    }
}
