package com.shale.ui.controller;

import com.shale.contracts.*;

import com.shale.contracts.DirectoryConflict;
import java.util.function.Consumer;
import javafx.scene.control.*;
import javafx.stage.Window;

final class DirectoryDeletionDialog {
    static void show(Window owner, DirectoryConflict.Linked failure, Integer tenant, Integer actor,
                     Consumer<Integer> openCase) {
        var dialog = new Alert(Alert.AlertType.INFORMATION);
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("Case association");
        dialog.setHeaderText("This entry cannot be deleted");
        dialog.setContentText(failure.getMessage() + " No associations were changed.");
        var ids = failure.visibleCases(tenant, actor);
        if (ids.isEmpty() || openCase == null) {
            dialog.showAndWait();
            return;
        }
        var choices = new ComboBox<String>();
        choices.setAccessibleText("Associated case");
        ids.forEach(id -> choices.getItems().add("Case #" + id));
        choices.getSelectionModel().selectFirst();
        var open = new ButtonType("Open Case", ButtonBar.ButtonData.OK_DONE);
        dialog.getButtonTypes().setAll(open, ButtonType.CANCEL);
        dialog.getDialogPane().setContent(new javafx.scene.layout.VBox(12,
                new Label("Review active associations in Parties before deleting this entry."),
                new Label("No associations were changed."), choices));
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) == open)
            openCase.accept(ids.get(choices.getSelectionModel().getSelectedIndex()));
    }
}
