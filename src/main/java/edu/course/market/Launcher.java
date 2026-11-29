package edu.course.market;

/** 独立启动类避免以 classpath 启动 JavaFX Application 子类时的运行时识别问题。 */
public final class Launcher {
    private Launcher() {}
    public static void main(String[] args) { javafx.application.Application.launch(MarketApp.class,args); }
}
