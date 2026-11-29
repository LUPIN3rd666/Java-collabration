package edu.course.market;

import java.math.BigDecimal;
import java.util.*;
import static edu.course.market.Market.*;

/** 所有可变字段只允许在 MatchingEngine 的同一把锁内访问。cash/holdings 包含冻结部分。 */
final class Account {
    final Seed seed;
    BigDecimal cash, frozen = BigDecimal.ZERO;
    final Map<String,Integer> holdings = new LinkedHashMap<>(), reserved = new HashMap<>();
    Account(Seed seed, Set<String> symbols) {
        this.seed = seed; cash = seed.cash();
        symbols.forEach(s -> { holdings.put(s, seed.holdings().getOrDefault(s, 0)); reserved.put(s, 0); });
    }
    int available(String symbol) { return holdings.get(symbol) - reserved.get(symbol); }
}
