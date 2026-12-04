package com.trading;

import com.trading.config.AppConfig;
import com.trading.config.ConfigException;
import com.trading.config.ConfigLoader;
import com.trading.engine.TradingException;
import com.trading.simulation.DemoScenario;
import com.trading.simulation.MarketBootstrap;
import com.trading.simulation.SimulationMarket;
import com.trading.ui.console.ConsoleApp;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Application entry point.
 *
 * <pre>
 * java -jar stock-trading-simulator.jar [options]
 *
 *   --config &lt;file&gt;  load an external config.properties
 *   --gui            launch the JavaFX desktop UI
 *   --demo           run the guided matching demo on a fresh market
 *   --simulate       run the configured number of ticks without prompting
 *   --steps &lt;n&gt;      override simulation.steps
 *   --delay &lt;ms&gt;     override simulation.delay.ms
 *   --help           print this help
 * </pre>
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            printUsage(System.err);
            System.exit(2);
            return;
        }

        if (options.help) {
            printUsage(System.out);
            return;
        }

        if (options.gui) {
            launchGui();
            return;
        }

        AppConfig config;
        try {
            config = options.configPath != null
                    ? ConfigLoader.load(options.configPath)
                    : ConfigLoader.loadDefault();
        } catch (ConfigException e) {
            System.err.println("Configuration error: " + e.getMessage());
            System.exit(1);
            return;
        }

        try {
            if (options.demo) {
                DemoScenario.run(config, System.out);
                return;
            }

            SimulationMarket market = MarketBootstrap.create(config);

            try (ConsoleApp app = new ConsoleApp(market, System.in, System.out)) {
                if (options.simulate) {
                    int steps = options.steps != null ? options.steps : config.getSimulationSteps();
                    long delay = options.delayMillis != null
                            ? options.delayMillis : config.getTickDelayMillis();
                    app.printBanner();
                    app.runSimulation(steps, delay);
                } else {
                    app.run();
                }
            }
        } catch (TradingException e) {
            System.err.println("Trading error: " + e.getMessage());
            System.exit(1);
        } catch (IOException e) {
            System.err.println("I/O error: " + e.getMessage());
            System.exit(1);
        }
    }

    /**
     * Loads the JavaFX launcher reflectively so the console jar remains
     * runnable on a plain JRE without the JavaFX modules on the classpath.
     */
    private static void launchGui() {
        try {
            Class<?> launcher = Class.forName("com.trading.ui.javafx.GuiLauncher");
            launcher.getMethod("main", String[].class)
                    .invoke(null, (Object) new String[0]);
        } catch (ReflectiveOperationException | LinkageError e) {
            System.err.println("JavaFX GUI is not available on this classpath.");
            System.err.println("Run it with: mvn javafx:run  (or launch GuiLauncher in IntelliJ IDEA)");
        }
    }

    private static void printUsage(PrintStream out) {        out.println("Multi-Agent Continuous Auction Stock Trading Simulator");
        out.println();
        out.println("Usage: java -jar stock-trading-simulator.jar [options]");
        out.println();
        out.println("  --config <file>  load an external config.properties");
        out.println("  --gui            launch the JavaFX desktop UI");
        out.println("  --demo           run the guided matching demo on a fresh market");
        out.println("  --simulate       run the configured number of ticks without prompting");
        out.println("  --steps <n>      override simulation.steps");
        out.println("  --delay <ms>     override simulation.delay.ms");
        out.println("  --help           print this help");
        out.println();
        out.println("Without options an interactive console starts.");
    }

    /**
     * Parsed command line options.
     */
    static final class Options {

        private Path configPath;
        private boolean gui;
        private boolean demo;
        private boolean simulate;
        private boolean help;
        private Integer steps;
        private Long delayMillis;

        private Options() {
        }

        static Options parse(String[] args) {
            Options options = new Options();
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "--config" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("--config requires a file path");
                        }
                        options.configPath = Path.of(args[++i]);
                    }
                    case "--demo" -> options.demo = true;
                    case "--gui" -> options.gui = true;
                    case "--simulate" -> options.simulate = true;
                    case "--steps" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("--steps requires a number");
                        }
                        options.steps = parsePositiveInt(args[++i], "--steps");
                    }
                    case "--delay" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("--delay requires a number");
                        }
                        options.delayMillis = parseNonNegativeLong(args[++i], "--delay");
                    }
                    case "--help", "-h" -> options.help = true;
                    default -> throw new IllegalArgumentException("unknown option: " + arg);
                }
            }
            if (options.demo && options.simulate) {
                throw new IllegalArgumentException("--demo and --simulate cannot be combined");
            }
            return options;
        }

        private static int parsePositiveInt(String raw, String option) {
            try {
                int value = Integer.parseInt(raw);
                if (value < 1) {
                    throw new NumberFormatException();
                }
                return value;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(option + " expects a positive integer: " + raw);
            }
        }

        private static long parseNonNegativeLong(String raw, String option) {
            try {
                long value = Long.parseLong(raw);
                if (value < 0) {
                    throw new NumberFormatException();
                }
                return value;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(option + " expects a non-negative integer: " + raw);
            }
        }
    }
}
