package com.shale.ui.component.dialog;

import javafx.stage.Stage;

/** Keep form contents intact until the asynchronous save is acknowledged. */
@FunctionalInterface
public interface TaskCommit<T> {
    void submit(Stage dialog, T value);
}
