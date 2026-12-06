package edu.course.market;

import java.util.concurrent.*;
import java.util.function.LongSupplier;
import static edu.course.market.Market.*;

/** 状态由所属 Simulation 的锁保护，和暂停、模式切换及下单使用同一个临界区。 */
final class AiSession {
    private final Simulation sim;
    private final SimulationConfig config;
    private final DeepSeekClient client;
    private final LongSupplier nanos;
    private String key="", model;
    private boolean enabled,inFlight;
    private long revision,credentials;
    private Long lastCall,lastTrade;
    private int used;
    private String connection="未配置", recent="等待";
    AiSession(Simulation sim,SimulationConfig config,DeepSeekClient client,LongSupplier nanos) {
        this.sim=sim;this.config=config;this.client=client;this.nanos=nanos;model=config.model();
    }
    record View(String model,boolean configured,boolean enabled,String connection,int used,int left,String recent) {}
    // 0 表示不限制本场调用次数；left=-1 供界面显示“不限次数”，并非账户余额。
    View view() { return new View(model,!key.isEmpty(),enabled,connection,used,config.aiLimit()==0?-1:Math.max(0,config.aiLimit()-used),recent); }
    private boolean limitReached() { return config.aiLimit()>0 && used>=config.aiLimit(); }
    void reset() { enabled=false; used=0; lastTrade=null; invalidate("等待"); }
    void invalidate(String status) { revision++; recent=status; }
    void configure(String input,String selectedModel) {
        String next=input.isBlank()?key:input.strip();
        if(next.isEmpty()) next=System.getenv().getOrDefault("DEEPSEEK_API_KEY","").strip();
        if(!next.matches("[!-~]{1,512}")) throw new IllegalArgumentException("请填写有效密钥，或设置 DEEPSEEK_API_KEY");
        if(!selectedModel.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,95}")) throw new IllegalArgumentException("模型名称格式无效");
        if(next.equals(key) && selectedModel.equals(model)) return;
        key=next; model=selectedModel; credentials++; enabled=false; connection="已配置，未测试"; invalidate("配置已更新");
    }
    void mode(boolean on) {
        if(on && key.isEmpty()) throw new IllegalArgumentException("请先配置 DeepSeek 密钥");
        if(enabled!=on) { enabled=on; invalidate(on?"等待交易请求":"本地模式，已关闭 AI 调用"); }
    }
    private boolean ready(long now) { return !inFlight && (lastCall==null || now-lastCall>=1_000_000_000L); }
    void probe(boolean withinRun) {
        if(key.isEmpty()) throw new IllegalStateException("未配置密钥");
        long now=nanos.getAsLong();
        if(!ready(now)) throw new IllegalStateException("已有请求或距上次不足一秒，请稍后测试");
        if(withinRun) {
            if(limitReached()) throw new IllegalStateException("已达到本程序设置的本场调用次数上限，不代表 DeepSeek 账户余额不足");
            if(lastTrade!=null && now-lastTrade<TimeUnit.SECONDS.toNanos(config.aiInterval())) throw new IllegalStateException("尚未达到本场请求间隔");
            used++; lastTrade=now;
        }
        lastCall=now; inFlight=true; connection="正在测试…"; long version=credentials;
        client.request(key,model,null).whenComplete((content,error)->{ synchronized(sim) {
            inFlight=false; if(version!=credentials) return;
            connection=error!=null?"连接失败 · "+DeepSeekClient.failure(error):DeepSeekClient.probeOk(content)?"连接成功":"连接失败 · 测试回复无效";
        }});
    }
    void trade(Snapshot snapshot) {
        long now=nanos.getAsLong();
        if(!enabled || limitReached() || !ready(now) ||
                (lastTrade!=null && now-lastTrade<TimeUnit.SECONDS.toNanos(config.aiInterval()))) return;
        long version=revision; used++; lastCall=lastTrade=now; inFlight=true; recent="请求中";
        client.request(key,model,snapshot).whenComplete((content,error)->{ synchronized(sim) {
            inFlight=false;
            if(version!=revision || !enabled) return;
            if(error!=null) { recent="请求失败，等待 · "+DeepSeekClient.failure(error); return; }
            try {
                var decision=DeepSeekClient.parseDecision(content,snapshot.prices().keySet());
                String reason=decision.reason().replace(key,"[密钥已隐藏]");
                if(decision.order().isEmpty()) { recent="请求成功 · 决定等待；理由："+reason; return; }
                var request=decision.order().get();
                DeepSeekStrategy.validateBuy(request,sim.snapshot());
                var order=sim.acceptDecision(request);
                recent="请求成功 · "+order.side()+" "+order.symbol()+" "+order.quantity()+" 股，限价 "+order.price()
                        +"；成交 "+(order.quantity()-order.remaining())+" 股，挂单 "+order.remaining()+" 股；理由："+reason;
            } catch(DeepSeekClient.ApiFailure ex) { recent="请求成功 · "+ex.getMessage()+"，等待"; }
            catch(IllegalArgumentException ex) { recent="请求成功 · 订单被拒，"+ex.getMessage(); }
        }});
    }
    void close() { invalidate("已退出"); credentials++; key=""; enabled=false; }
}
