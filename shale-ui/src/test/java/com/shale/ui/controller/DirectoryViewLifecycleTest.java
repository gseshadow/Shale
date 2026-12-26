package com.shale.ui.controller;

import com.shale.ui.testutil.JavaFxTestSupport;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.*;

class DirectoryViewLifecycleTest {
    @Test void temporaryDetachmentDoesNotDisposeAnApiEditor() {
        JavaFxTestSupport.ensureToolkitStarted();
        JavaFxTestSupport.runAndWait(() -> {
            for (boolean managed:new boolean[]{true,false}) {
                try {
                    var loader=new FXMLLoader(getClass().getResource("/fxml/contact.fxml"));
                    Parent view=loader.load();
                    ContactViewController controller=loader.getController();
                    if(managed) controller.manageWorkspaceLifecycle();
                    var field=ContactViewController.class.getDeclaredField("dbExec");
                    field.setAccessible(true);
                    var executor=(ExecutorService)field.get(controller);
                    try {
                        var scene=new Scene(view);
                        for(int cycle=0;cycle<3;cycle++) {
                            scene.setRoot(new Pane());
                            assertEquals(!managed,executor.isShutdown());
                            scene.setRoot(view);
                        }
                    } finally {
                        controller.dispose();
                        controller.dispose();
                        assertTrue(executor.isShutdown());
                    }
                } catch(Exception e) {
                    throw new AssertionError(e);
                }
            }
        });
    }
}
