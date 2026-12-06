package com.trading.ui.javafx.service;

/**
 * Life cycle of one GUI experiment.
 */
public enum RunState {

    /** No simulation is running; the preview market is shown. */
    IDLE,

    /** A background run task is executing. */
    RUNNING,

    /** The run task is alive but the tick clock is held. */
    PAUSED,

    /** A stop was requested; waiting for the background task to settle. */
    STOPPING,

    /** The last run finished normally. */
    FINISHED,

    /** The last run failed before finishing. */
    ERROR
}
