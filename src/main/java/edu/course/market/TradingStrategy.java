package edu.course.market;

import java.util.Optional;
import static edu.course.market.Market.*;

/** 策略只读取快照，返回限价意图或 HOLD。以后可在后台替换为 LLM 实现。 */
public interface TradingStrategy {
    Optional<Request> decide(Snapshot market, String account, long round, long seed);
}
