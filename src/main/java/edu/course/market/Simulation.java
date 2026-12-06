package edu.course.market;

import java.math.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static edu.course.market.Market.*;

/** 生命周期入口。锁顺序固定为 Simulation -> MatchingEngine，策略与文件 IO 在锁外。 */
public final class Simulation implements AutoCloseable {
    private final SimulationConfig config;
    private final boolean automatic;
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(daemon("market-clock"));
    private final ExecutorService agents, io=Executors.newSingleThreadExecutor(daemon("csv-export"));
    private final TradingStrategy strategy;
    private MatchingEngine engine;
    private Snapshot initial;
    private final AiSession ai;
    private Performance performance;
    private Map<String,Performance.Score> finalScores=Map.of();
    private ScheduledFuture<?> task;
    private long generation, round, lastNanos, nextDecisionNanos;
    private double elapsed;
    private boolean closed;
    private CompletableFuture<Path> exportFuture;
    private volatile String message="准备就绪。点击开始后，本地策略自动交易。";
    private volatile Path exportPath;
    private volatile boolean exporting;
    public Simulation(SimulationConfig config) { this(config,true); }
    Simulation(SimulationConfig config,boolean automatic) {
        this(config,automatic,new LocalStrategy());
    }
    Simulation(SimulationConfig config,boolean automatic,TradingStrategy strategy) {
        this(config,automatic,strategy,new DeepSeekClient(),System::nanoTime);
    }
    Simulation(SimulationConfig config,boolean automatic,TradingStrategy strategy,DeepSeekClient client,java.util.function.LongSupplier nanos) {
        ai=new AiSession(this,config,client,nanos);
        this.config=config; this.automatic=automatic; this.strategy=Objects.requireNonNull(strategy);
        agents=Executors.newFixedThreadPool(Math.min(4,config.agents()),daemon("local-strategy"));
        rebuild();
    }
    private static ThreadFactory daemon(String name) { return r->{ Thread t=new Thread(r,name); t.setDaemon(true); return t; }; }
    private void rebuild() { engine=new MatchingEngine(config.stocks(),config.accountSeeds()); initial=engine.snapshot(); performance=new Performance(initial); finalScores=Map.of(); ai.reset(); round=0; elapsed=0; generation++; }
    public synchronized void start() {
        if(closed) throw new IllegalStateException("模拟已关闭");
        engine.start(); lastNanos=System.nanoTime(); nextDecisionNanos=0;
        quoteLiquidity(); message="运行中 · 交易已开始";
        if(automatic) task=clock.scheduleWithFixedDelay(this::safePulse,0,100,TimeUnit.MILLISECONDS);
    }
    public synchronized void pause() { updateElapsed(); engine.pause(); ai.invalidate("已暂停，等待"); generation++; message="已暂停：停止新下单及撮合，允许撤单释放资产。"; }
    public synchronized void resume() { engine.resume(); lastNanos=System.nanoTime(); message="已继续 · 本地策略运行中"; }
    private void updateElapsed() {
        long now=System.nanoTime();
        if(engine.state()==State.RUNNING) elapsed+=(now-lastNanos)/1_000_000_000.0*config.speed();
        lastNanos=now;
        sampleEquity();
    }
    private void sampleEquity() {
        double time=Math.min(elapsed,config.duration());
        if(performance.due(time)) performance.sample(time,engine.accountViews());
    }
    private void beforeTrade() { if(automatic) updateElapsed(); }
    private void safePulse() {
        try { pulse(); }
        catch(Exception e) { synchronized(this) { if(engine.state()==State.RUNNING) { engine.pause(); generation++; ai.invalidate("已暂停，等待"); message="后台异常，已暂停："+e.getMessage(); } } }
    }
    private void pulse() throws Exception {
        synchronized(this) {
            if(engine.state()!=State.RUNNING) return;
            updateElapsed();
            if(elapsed>=config.duration()) { end(); return; }
            long now=System.nanoTime();
            if(now<nextDecisionNanos) return;
            nextDecisionNanos=now+(long)(config.intervalMs()*1_000_000/config.speed());
        }
        runRound();
    }
    /** 同一轮并发计算策略，按账户编号顺序提交，使固定种子演示可复现。 */
    void runRound() throws Exception {
        Snapshot snapshot; long gen, tick;
        synchronized(this) {
            if(engine.state()!=State.RUNNING) return;
            if(automatic) updateElapsed(); else { elapsed=round*config.intervalMs()/1000.0; sampleEquity(); }
            gen=generation; tick=++round;
            for(OrderView o:engine.snapshot().orders()) if((o.status()==Status.OPEN || o.status()==Status.PARTIAL) && (o.account().startsWith("A") || o.account().equals("SYS"))) engine.cancelOrder(o.account(),o.id());
            quoteLiquidity(); snapshot=engine.snapshot();
        }
        List<Callable<Optional<Request>>> jobs=new ArrayList<>();
        for(AccountView a:snapshot.accounts()) if(a.kind()==Kind.LOCAL) jobs.add(()->strategy.decide(snapshot,a.id(),tick,config.seed()));
        List<Future<Optional<Request>>> decisions=agents.invokeAll(jobs);
        synchronized(this) {
            if(gen!=generation || engine.state()!=State.RUNNING) return;
            beforeTrade();
            for(Future<Optional<Request>> f:decisions) {
                Optional<Request> decision=f.get();
                if(decision.isPresent()) {
                    try { engine.submitOrder(decision.get()); }
                    catch(IllegalArgumentException e) { message="本地策略订单被拒绝："+e.getMessage(); }
                }
            }
            if(ai.view().enabled()) ai.trade(engine.snapshot());
            engine.verifyConservation();
        }
    }
    private void quoteLiquidity() {
        if(!config.liquidity()) return;
        for(String symbol:config.stocks().keySet()) {
            BigDecimal last=engine.lastPrice(symbol);
            for(int level=1;level<=5;level++) {
                BigDecimal delta=last.multiply(BigDecimal.valueOf(level,3)).setScale(2,RoundingMode.HALF_UP).max(new BigDecimal("0.01"));
                for(Side side:Side.values()) {
                    BigDecimal price=side==Side.BUY?last.subtract(delta).max(new BigDecimal("0.01")):last.add(delta);
                    AccountView system=engine.accountSnapshot("SYS");
                    int q=side==Side.SELL ? Math.min(config.quoteQuantity(),system.positions().get(symbol).available()) :
                            Math.min(config.quoteQuantity(),system.availableCash().divideToIntegralValue(price).min(BigDecimal.valueOf(1000000)).intValue());
                    if(q>0) engine.submitOrder(new Request("SYS",symbol,side,price,q));
                }
            }
        }
    }
    synchronized AiSession.View aiView() { return ai.view(); }
    synchronized void configureAi(String key,String model) { ai.configure(key,model); }
    synchronized void testAi() {
        ai.probe(engine.state()==State.RUNNING || engine.state()==State.PAUSED);
    }
    synchronized void enableAi(boolean on) {
        if(on && engine.state()==State.ENDED) throw new IllegalStateException("请先重新开始");
        ai.mode(on); if(on) engine.activateDeepSeek();
    }
    synchronized OrderView acceptDecision(Request request) { beforeTrade(); return engine.submitOrder(request); }
    synchronized Map<String,Performance.Score> finalScores() { return finalScores; }
    public synchronized OrderView submit(Request request) {
        if(engine.snapshot().account(request.account()).kind()!=Kind.HUMAN) throw new IllegalArgumentException("人工入口只能选择人工账户");
        OrderView o=acceptDecision(request);
        message="订单 #"+o.id()+" 已成交 "+(o.quantity()-o.remaining())+" 股，"+(o.status()==Status.CANCELLED?"余量已取消（"+o.reason()+"）":"剩余 "+o.remaining()+" 股"); return o;
    }
    public synchronized void cancel(String owner,long id) { engine.cancelOrder(owner,id); message="订单 #"+id+" 的未成交部分已撤销。"; }
    public synchronized void end() {
        if(engine.state()==State.ENDED) return;
        if(automatic) updateElapsed(); else { elapsed=round*config.intervalMs()/1000.0; sampleEquity(); }
        engine.end(); generation++; ai.invalidate("模拟已结束");
        finalScores=performance.scores(engine.snapshot());
        if(task!=null) { task.cancel(false); task=null; }
        message="模拟已结束；挂单已撤销，冻结资产已释放。"; export();
    }
    public synchronized CompletableFuture<Path> export() {
        if(engine.state()!=State.ENDED) throw new IllegalStateException("请结束模拟后导出");
        if(exporting) return exportFuture;
        Snapshot end=engine.snapshot(), start=initial; long gen=generation;
        var scores=finalScores; int calls=ai.view().used();
        exporting=true; exportPath=null;
        exportFuture=CompletableFuture.supplyAsync(()-> {
            try { return new CsvExporter().export(config.output(),start,end,config,scores,calls); }
            catch(Exception e) { throw new CompletionException(e); }
        },io).whenComplete((path,error)-> { synchronized(this) {
            if(gen==generation) {
                exportPath=path;
                message=error==null ? "结果已导出："+path : "导出失败："+error.getCause().getMessage()+"；修复目录后点击重新导出。";
                exporting=false; // 最后发布完成标志，等待者可同时读到路径和明确的结果提示。
            }
        }});
        return exportFuture;
    }
    public synchronized void reset() {
        if(engine.state()!=State.ENDED) throw new IllegalStateException("请先结束当前模拟再重新开始");
        if(exporting) throw new IllegalStateException("结果正在保存，请稍候再重新开始");
        if(exportPath==null) throw new IllegalStateException("请先成功导出本场结果，再重新开始");
        rebuild(); exportPath=null; message="新一场已准备，账户与随机种子已重置。";
    }
    public synchronized Snapshot snapshot() { return engine.snapshot(); }
    public synchronized int remainingSeconds() { return Math.max(0,(int)Math.ceil(config.duration()-elapsed)); }
    public String message() { return message; }
    public Path exportPath() { return exportPath; }
    public boolean exporting() { return exporting; }
    public synchronized void verify() { engine.verifyConservation(); }
    public void close() {
        CompletableFuture<Path> saving;
        synchronized(this) { if(closed) return; if(engine.state()!=State.ENDED) end(); closed=true; ai.close(); saving=exportFuture; }
        clock.shutdownNow(); agents.shutdownNow();
        if(saving!=null) try { saving.get(10,TimeUnit.SECONDS); } catch(Exception e) { System.err.println("退出保存失败："+e.getMessage()); }
        io.shutdown();
    }
}
