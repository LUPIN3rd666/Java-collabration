package com.trading.ui.javafx;

import com.trading.ui.javafx.view.MainController;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.util.Objects;

/**
 * JavaFX application entry point.
 */
public final class GuiApp extends Application {

    private AppContext context;
    private MainController mainController;

    @Override
    public void start(Stage stage) throws IOException {
        context = new AppContext();

        FXMLLoader loader = new FXMLLoader(
                GuiApp.class.getResource("/fxml/MainView.fxml"));
        Parent root = loader.load();
        mainController = loader.getController();
        mainController.setContext(context);

        javafx.geometry.Rectangle2D visual =
                javafx.stage.Screen.getPrimary().getVisualBounds();
        double sceneWidth = Math.max(1080,
                Math.min(1500, visual.getWidth() * 0.94));
        double sceneHeight = Math.max(700,
                Math.min(940, visual.getHeight() * 0.94));
        Scene scene = new Scene(root, sceneWidth, sceneHeight);
        scene.getStylesheets().add(Objects.requireNonNull(
                GuiApp.class.getResource("/css/dark.css")).toExternalForm());

        stage.setTitle("多智能体连续竞价交易模拟器 · Iteration 8");
        stage.setScene(scene);
        stage.setMinWidth(1080);
        stage.setMinHeight(700);
        stage.setX(visual.getMinX() + (visual.getWidth() - sceneWidth) / 2);
        stage.setY(visual.getMinY() + (visual.getHeight() - sceneHeight) / 2);
        stage.show();

        mainController.startRefreshLoop();
    }

    @Override
    public void stop() {
        if (mainController != null) {
            mainController.stopRefreshLoop();
        }
        if (context != null) {
            context.shutdown();
        }
    }
}
