package com.trading.ui.javafx.service;

import javafx.concurrent.Task;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * Small wrapper around {@link Task} so controllers never call blocking backend
 * work on the FX Application Thread.
 */
public final class FxTasks {

    private final ExecutorService executor;

    public FxTasks(ExecutorService executor) {
        this.executor = executor;
    }

    public <T> Task<T> submit(String name, Callable<T> work,
                              Consumer<T> onSuccess, Consumer<Throwable> onFailure) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(event -> onSuccess.accept(task.getValue()));
        task.setOnFailed(event -> onFailure.accept(task.getException()));
        executor.execute(task);
        return task;
    }

    public Task<Void> submitVoid(String name, Runnable work,
                                 Runnable onSuccess, Consumer<Throwable> onFailure) {
        return submit(name, () -> {
            work.run();
            return null;
        }, ignored -> onSuccess.run(), onFailure);
    }
}
