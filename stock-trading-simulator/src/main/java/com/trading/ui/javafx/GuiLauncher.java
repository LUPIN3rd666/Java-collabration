package com.trading.ui.javafx;

import javafx.application.Application;

/**
 * Launcher kept separate from {@link GuiApp} on purpose.
 *
 * <p>Running a class that does not extend {@code Application} avoids the
 * "JavaFX runtime components are missing" error when the IDE launches the app
 * from a plain classpath. {@code mvn javafx:run} uses this class too.</p>
 */
public final class GuiLauncher {

    private GuiLauncher() {
    }

    public static void main(String[] args) {
        Application.launch(GuiApp.class, args);
    }
}
