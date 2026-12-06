package edu.course.market;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static edu.course.market.Market.*;

/** UTF-8 properties 配置；无密钥、无网络行情也能完整运行。 */
public record SimulationConfig(Map<String,BigDecimal> stocks, int humans, int agents, BigDecimal humanCash,
        BigDecimal agentCash, int duration, double speed, int intervalMs, long seed, boolean liquidity,
        BigDecimal liquidityCash, int liquidityShares, int quoteQuantity, Path output, String model, int aiInterval, int aiLimit) {
    public SimulationConfig(Map<String,BigDecimal> stocks,int humans,int agents,BigDecimal humanCash,BigDecimal agentCash,
            int duration,double speed,int intervalMs,long seed,boolean liquidity,BigDecimal liquidityCash,int liquidityShares,int quoteQuantity,Path output) {
        this(stocks,humans,agents,humanCash,agentCash,duration,speed,intervalMs,seed,liquidity,liquidityCash,liquidityShares,quoteQuantity,output,"deepseek-flash",30,0);
    }
    public static SimulationConfig load(Path path) throws IOException {
        Properties p=new Properties();
        try(Reader reader=Files.newBufferedReader(path,StandardCharsets.UTF_8)) { p.load(reader); }
        try {
            Map<String,BigDecimal> stocks=new LinkedHashMap<>();
            for(String symbol:p.getProperty("stocks","AAPL,GOOGL,TSLA").split(",")) {
                String s=symbol.trim();
                if(!s.matches("[A-Z][A-Z0-9.]{0,11}") || stocks.containsKey(s)) throw new IllegalArgumentException("股票代码无效或重复");
                stocks.put(s,MatchingEngine.money(new BigDecimal(p.getProperty(s))));
            }
            if(stocks.size()<3 || stocks.size()>20) throw new IllegalArgumentException("配置须包含 3 至 20 只股票");
            double speed=Double.parseDouble(p.getProperty("simulation.speed","1"));
            if(!Double.isFinite(speed) || speed<=0 || speed>20) throw new IllegalArgumentException("速度须大于 0 且不超过 20");
            String enabled=p.getProperty("liquidity.enabled","true");
            if(!enabled.equals("true")&&!enabled.equals("false")) throw new IllegalArgumentException("liquidity.enabled 必须为 true 或 false");
            return new SimulationConfig(Collections.unmodifiableMap(stocks),integer(p,"agent.human.count",2,1,20),integer(p,"agent.local.count",4,1,30),
                    decimal(p,"agent.human.initial.balance","100000"),decimal(p,"agent.local.initial.balance","50000"),
                    integer(p,"simulation.duration",300,1,86400),speed,integer(p,"agent.local.interval.ms",1000,100,60000),
                    Long.parseLong(p.getProperty("simulation.seed","20261129")),Boolean.parseBoolean(enabled),
                    decimal(p,"liquidity.initial.balance","5000000"),integer(p,"liquidity.shares.per.stock",20000,1,100000000),
                    integer(p,"liquidity.quote.quantity",80,1,1000000),Path.of(p.getProperty("output.directory","exports")).toAbsolutePath().normalize(),
                    p.getProperty("deepseek.model","deepseek-flash"), integer(p,"deepseek.interval.seconds",30,1,86400),integer(p,"deepseek.max.requests",0,0,1000));
        } catch(RuntimeException e) { throw new IllegalArgumentException("配置错误："+e.getMessage(),e); }
    }
    private static BigDecimal decimal(Properties p,String key,String fallback) { return MatchingEngine.money(new BigDecimal(p.getProperty(key,fallback))); }
    private static int integer(Properties p,String key,int fallback,int min,int max) {
        int n=Integer.parseInt(p.getProperty(key,Integer.toString(fallback)));
        if(n<min || n>max) throw new IllegalArgumentException(key+" 应在 "+min+" 至 "+max+" 之间"); return n;
    }
    public List<Seed> accountSeeds() {
        List<Seed> result=new ArrayList<>();
        for(int i=1;i<=humans;i++) result.add(new Seed("H"+i,"人工账户 "+i,Kind.HUMAN,humanCash,Map.of()));
        for(int i=1;i<=agents;i++) result.add(new Seed("A"+i,"本地策略 "+i,Kind.LOCAL,agentCash,Map.of()));
        result.add(new Seed("D1","DeepSeek 预留账户",Kind.RESERVE,agentCash,Map.of()));
        if(liquidity) {
            Map<String,Integer> shares=new LinkedHashMap<>(); stocks.keySet().forEach(s->shares.put(s,liquidityShares));
            result.add(new Seed("SYS","系统流动性（不参赛）",Kind.LIQUIDITY,liquidityCash,shares));
        }
        return List.copyOf(result);
    }
}
