package com.example.trading;

import com.example.trading.ui.MainController;
import com.example.trading.ui.MainView;
import javafx.application.Application;
import javafx.stage.Stage;

public class TradingApp extends Application {

    private MainController controller;

    @Override
    public void start(Stage stage) {
        controller = new MainController();
        stage.setTitle("多智能体交易仿真");
        stage.setScene(new MainView(controller).build());
        stage.setOnCloseRequest(e -> controller.shutdown());
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}