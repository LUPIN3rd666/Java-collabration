package com.example.trading.agent;

import com.example.trading.engine.MatchingEngine;
import com.example.trading.model.Account;

/**
 * 智能体基类。
 */
public abstract class Agent implements Runnable {
    protected final String id;
    protected final Account account;
    protected final MatchingEngine engine;
    protected volatile boolean running = true;

    protected Agent(String id, Account account, MatchingEngine engine) {
        this.id = id;
        this.account = account;
        this.engine = engine;
    }

    public void stop() { running = false; }
    public String getId() { return id; }
    public Account getAccount() { return account; }
}
