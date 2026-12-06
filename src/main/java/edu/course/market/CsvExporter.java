package edu.course.market;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static edu.course.market.Market.*;

/** 从同一结束快照导出全套结果；只有所有文件成功后才发布完整结果目录。 */
public final class CsvExporter {
    public Path export(Path base,Snapshot initial,Snapshot end,SimulationConfig config,Map<String,Performance.Score> scores,int calls) throws IOException {
        if(end.state()!=State.ENDED) throw new IllegalArgumentException("仅导出已结束模拟");
        Files.createDirectories(base);
        String name="run-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))+"-"+UUID.randomUUID().toString().substring(0,8);
        Path temporary=Files.createDirectory(base.resolve(".pending-"+name));
        try {
            write(temporary.resolve("trades.csv"),"trade_id,symbol,buyer,seller,buy_order,sell_order,price,quantity,amount,time",
                    end.trades().stream().map(t->row(t.id(),t.symbol(),t.buyer(),t.seller(),t.buyOrder(),t.sellOrder(),t.price(),t.quantity(),t.amount(),t.time())).toList());
            write(temporary.resolve("orders.csv"),"order_id,account,symbol,side,limit_price,quantity,remaining,filled,status,sequence,time,order_type,cancel_reason",
                    end.orders().stream().map(o->row(o.id(),o.account(),o.symbol(),o.side().name(),o.price()==null?"":o.price(),o.quantity(),o.remaining(),o.quantity()-o.remaining(),o.status(),o.sequence(),o.time(),o.type().name(),o.reason())).toList());
            write(temporary.resolve("accounts.csv"),"account,name,type,initial_cash,cash,available_cash,frozen_cash,equity,pnl,return_rate",
                    end.accounts().stream().map(a->row(a.id(),a.name(),a.kind(),a.initialCash(),a.cash(),a.availableCash(),a.frozenCash(),a.equity(),a.kind()==Kind.LIQUIDITY?"":a.pnl(),a.kind()==Kind.LIQUIDITY?"":a.returnRate())).toList());
            List<String> positions=new ArrayList<>();
            for(AccountView a:end.accounts()) for(var p:a.positions().entrySet()) positions.add(row(a.id(),p.getKey(),initial.account(a.id()).positions().get(p.getKey()).total(),p.getValue().total(),p.getValue().available(),p.getValue().frozen(),end.prices().get(p.getKey()),end.prices().get(p.getKey()).multiply(BigDecimal.valueOf(p.getValue().total()))));
            write(temporary.resolve("positions.csv"),"account,symbol,initial_quantity,quantity,available,frozen,last_price,market_value",positions);
            List<String> ranking=new ArrayList<>(); int rank=0;
            for(AccountView a:end.ranking()) ranking.add(row(++rank,a.id(),a.name(),a.kind(),a.equity(),a.pnl(),a.returnRate()));
            write(temporary.resolve("ranking.csv"),"rank,account,name,type,equity,pnl,return_rate",ranking);
            List<String> metrics=new ArrayList<>();
            for(var a:end.ranking()) {
                var m=scores.get(a.id());
                metrics.add(row(a.id(),a.kind(),m.drawdown(),m.winRate(),m.sharpe(),m.closedTrades(),m.returns()));
            }
            write(temporary.resolve("performance.csv"),"account,type,max_drawdown,win_rate,sharpe_5s,closed_trades,sampled_returns",metrics);
            write(temporary.resolve("comparison.csv"),"type,accounts,mean_return",Performance.groups(end).stream()
                    .map(g->row(g.kind(),g.count(),g.meanReturn())).toList());
            write(temporary.resolve("prices.csv"),"symbol,initial_price,last_price",end.prices().entrySet().stream().map(e->row(e.getKey(),initial.prices().get(e.getKey()),e.getValue())).toList());
            Files.writeString(temporary.resolve("run.properties"),"seed="+config.seed()+"\nduration="+config.duration()+"\nspeed="+config.speed()+"\nliquidity.enabled="+config.liquidity()+"\ndeepseek.requests="+calls+"\nperformance.interval.seconds=5\nstate=ENDED\nreturn.rate.unit=ratio\nassumption=Finite liquidity account; pending teacher approval\n",StandardCharsets.UTF_8);
            Files.writeString(temporary.resolve("COMPLETE.txt"),"全部 CSV 来源于同一结束快照；系统流动性账户纳入守恒，不参与排名。\n",StandardCharsets.UTF_8);
            Path destination=base.resolve(name);
            try { return Files.move(temporary,destination,StandardCopyOption.ATOMIC_MOVE); }
            catch(AtomicMoveNotSupportedException e) { return Files.move(temporary,destination); }
        } catch(IOException e) {
            // 失败目录保留诊断材料，但不返回成功路径；用户可以重试导出。
            throw new IOException("CSV 写入失败："+base+"。请检查目录权限或磁盘空间。原因："+e.getMessage(),e);
        }
    }
    private static String row(Object... cells) {
        return Arrays.stream(cells).map(c->{ String s=c instanceof BigDecimal b ? b.toPlainString() : c==null?"":String.valueOf(c); return "\""+s.replace("\"","\"\"")+"\""; }).reduce((a,b)->a+","+b).orElse("");
    }
    private static void write(Path path,String header,List<String> rows) throws IOException {
        try(BufferedWriter w=Files.newBufferedWriter(path,StandardCharsets.UTF_8)) {
            w.write('\ufeff'); w.write(header); w.newLine();
            for(String row:rows) { w.write(row); w.newLine(); }
        }
    }
}
