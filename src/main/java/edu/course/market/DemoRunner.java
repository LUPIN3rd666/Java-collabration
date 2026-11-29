package edu.course.market;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;

/** 无界面的完整演示回放，使用相同引擎、策略与导出器，便于独立核对 CSV。 */
public final class DemoRunner {
    private DemoRunner() {}
    public static void main(String[] args) throws Exception {
        SimulationConfig config=SimulationConfig.load(Path.of(args.length>0?args[0]:"config/demo.properties"));
        int rounds=args.length>1?Integer.parseInt(args[1]):config.duration()*1000/config.intervalMs();
        try(Simulation simulation=new Simulation(config,false)) {
            simulation.start();
            for(int i=0;i<rounds;i++) simulation.runRound();
            simulation.verify(); simulation.end();
            Path result=simulation.export().get(30,TimeUnit.SECONDS);
            System.out.println("ROUNDS="+rounds+" TRADES="+simulation.snapshot().trades().size());
            System.out.println("EXPORT="+result);
        }
    }
}
