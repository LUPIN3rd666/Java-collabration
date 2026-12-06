package edu.course.market;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.math.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static edu.course.market.Market.*;

class SimulationTest {
    @TempDir Path temp;
    SimulationConfig config(int duration,boolean liquidity) throws Exception {
        SimulationConfig base=SimulationConfig.load(Path.of("config/demo.properties"));
        return new SimulationConfig(base.stocks(),2,6,base.humanCash(),base.agentCash(),duration,1,100,base.seed(),liquidity,base.liquidityCash(),base.liquidityShares(),base.quoteQuantity(),temp.resolve("exports"));
    }
    void awaitExport(Simulation s) throws Exception { s.export().get(10,TimeUnit.SECONDS); for(int i=0;i<100&&s.exporting();i++) Thread.sleep(10); assertFalse(s.exporting()); }
    @Test void fixedSeedTradesAllSymbolsConservesAndExportsThenResets() throws Exception {
        try(Simulation s=new Simulation(config(300,true),false)) {
            assertEquals(State.READY,s.snapshot().state()); s.start();
            assertTrue(s.snapshot().accounts().stream().filter(a->a.kind()!=Kind.LIQUIDITY).allMatch(a->a.positions().values().stream().allMatch(p->p.total()==0)));
            for(int i=0;i<30;i++) s.runRound();
            assertTrue(s.snapshot().trades().size()>50); assertEquals(3,s.snapshot().trades().stream().map(Trade::symbol).distinct().count());
            s.pause(); int count=s.snapshot().trades().size(); s.runRound(); assertEquals(count,s.snapshot().trades().size());
            assertThrows(IllegalStateException.class,()->s.submit(new Request("H1","AAPL",Side.BUY,new BigDecimal("200"),1)));
            s.resume(); s.runRound(); s.end(); awaitExport(s); s.verify();
            assertEquals(8,s.snapshot().ranking().size());
            assertTrue(Files.exists(s.exportPath().resolve("COMPLETE.txt")));
            s.snapshot().accounts().forEach(a->{ assertEquals(0,a.frozenCash().signum()); a.positions().values().forEach(p->assertEquals(0,p.frozen())); });
            s.reset(); assertEquals(State.READY,s.snapshot().state()); assertTrue(s.snapshot().orders().isEmpty());
            s.start(); s.runRound(); assertFalse(s.snapshot().trades().isEmpty()); s.end(); awaitExport(s);
        }
    }
    @Test void fixedSeedReproducesEconomicResults() throws Exception {
        try(Simulation first=new Simulation(config(300,true),false);Simulation second=new Simulation(config(300,true),false)) {
            first.start();second.start(); for(int i=0;i<15;i++){first.runRound();second.runRound();}
            assertEquals(first.snapshot().accounts(),second.snapshot().accounts());
            assertEquals(first.snapshot().trades().stream().map(t->List.of(t.symbol(),t.buyer(),t.seller(),t.price(),t.quantity())).toList(),second.snapshot().trades().stream().map(t->List.of(t.symbol(),t.buyer(),t.seller(),t.price(),t.quantity())).toList());
        }
    }
    @Test void disabledLiquidityCannotCreateShares() throws Exception {
        try(Simulation s=new Simulation(config(300,false),false)) { s.start();for(int i=0;i<10;i++)s.runRound(); assertTrue(s.snapshot().trades().isEmpty()); s.verify(); }
    }
    @Test void pausedRoundCannotSubmitAfterImmediateResume() throws Exception {
        CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1);
        TradingStrategy slow=(market,id,round,seed)-> {
            entered.countDown();
            try { if(!release.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("test timeout"); }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); return Optional.empty(); }
            return Optional.of(new Request(id,"AAPL",Side.BUY,new BigDecimal("200"),1));
        };
        try(Simulation s=new Simulation(config(300,true),false,slow);ExecutorService pool=Executors.newSingleThreadExecutor()) {
            s.start();
            Future<?> round=pool.submit(()-> { try { s.runRound(); } catch(Exception e) { throw new RuntimeException(e); } });
            try {
                assertTrue(entered.await(5,TimeUnit.SECONDS)); s.pause(); int count=s.snapshot().orders().size();
                s.resume(); release.countDown(); round.get(5,TimeUnit.SECONDS);
                assertEquals(count,s.snapshot().orders().size()); assertTrue(s.snapshot().trades().isEmpty());
            } finally { release.countDown(); }
        }
    }
    @Test void scheduledPauseResumeAndAutomaticEnd() throws Exception {
        try(Simulation s=new Simulation(config(2,true))) {
            s.start(); Thread.sleep(350); s.pause(); Snapshot paused=s.snapshot(); int remaining=s.remainingSeconds();
            Thread.sleep(400); assertEquals(paused,s.snapshot()); assertEquals(remaining,s.remainingSeconds()); s.resume();
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
            while(s.snapshot().state()!=State.ENDED && System.nanoTime()<deadline) Thread.sleep(50);
            assertEquals(State.ENDED,s.snapshot().state()); awaitExport(s); int count=s.snapshot().orders().size(); Thread.sleep(150); assertEquals(count,s.snapshot().orders().size());
        }
    }
    @Test void csvMatchesSnapshotAndWriteFailureIsVisible() throws Exception {
        try(Simulation s=new Simulation(config(300,true),false)) {
            s.start();for(int i=0;i<5;i++)s.runRound();s.end();awaitExport(s);
            List<String> rows=Files.readAllLines(s.exportPath().resolve("trades.csv")); assertEquals(s.snapshot().trades().size()+1,rows.size());
            Trade t=s.snapshot().trades().getFirst(); assertTrue(rows.get(1).contains("\""+t.amount().toPlainString()+"\""));
            assertEquals(s.snapshot().accounts().size()+1,Files.readAllLines(s.exportPath().resolve("accounts.csv")).size());
            assertEquals(s.snapshot().ranking().size()+1,Files.readAllLines(s.exportPath().resolve("ranking.csv")).size());
        }
        Path file=Files.writeString(temp.resolve("not-a-folder"),"occupied");
        SimulationConfig c=config(300,true);
        c=new SimulationConfig(c.stocks(),c.humans(),c.agents(),c.humanCash(),c.agentCash(),c.duration(),c.speed(),c.intervalMs(),c.seed(),c.liquidity(),c.liquidityCash(),c.liquidityShares(),c.quoteQuantity(),file);
        try(Simulation s=new Simulation(c,false)) {
            s.start();s.end(); assertThrows(ExecutionException.class,()->s.export().get(10,TimeUnit.SECONDS));
            for(int i=0;i<100&&s.exporting();i++)Thread.sleep(10);
            assertNull(s.exportPath());assertTrue(s.message().contains("导出失败")); assertThrows(IllegalStateException.class,s::reset);
            Files.delete(file); Files.createDirectory(file);
            awaitExport(s); assertNotNull(s.exportPath()); s.reset(); assertEquals(State.READY,s.snapshot().state());
        }
    }
    @Test void badConfigurationFailsClearly() throws Exception {
        Path file=temp.resolve("bad.properties");
        Files.writeString(file,"stocks=AAA,BBB,CCC\nAAA=1\nBBB=2\nCCC=3\nsimulation.speed=NaN\n");
        assertThrows(IllegalArgumentException.class,()->SimulationConfig.load(file));
    }
}
