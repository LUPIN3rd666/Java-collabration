package edu.course.market;

import java.math.*;
import java.util.*;
import static edu.course.market.Market.*;

/** 本地随机报价规则：有仓时可卖出，无仓时买入；绝非 LLM。 */
public final class LocalStrategy implements TradingStrategy {
    public Optional<Request> decide(Snapshot market,String id,long round,long seed) {
        Random random=new Random(seed+round*104729L+id.hashCode()*31L);
        List<String> symbols=new ArrayList<>(market.prices().keySet());
        String symbol=symbols.get(random.nextInt(symbols.size()));
        AccountView account=market.account(id);
        Side side=account.positions().get(symbol).available()>0 && random.nextBoolean() ? Side.SELL : Side.BUY;
        // 价格在最新成交价附近上下浮动；价格显示只有真实成交后才会更新。
        BigDecimal factor=BigDecimal.valueOf(980+random.nextInt(41),3);
        BigDecimal price=market.prices().get(symbol).multiply(factor).setScale(2,RoundingMode.HALF_UP).max(new BigDecimal("0.01"));
        int quantity=10+random.nextInt(41);
        if(side==Side.SELL) quantity=Math.min(quantity,account.positions().get(symbol).available());
        else quantity=Math.min(quantity,account.availableCash().divideToIntegralValue(price).min(BigDecimal.valueOf(1000000)).intValue());
        return quantity>0 ? Optional.of(new Request(id,symbol,side,price,quantity)) : Optional.empty();
    }
}
