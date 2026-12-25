package com.shale.desktop;

import com.shale.desktop.session.ApiSession;
import com.shale.ui.controller.LoginController;
import com.shale.ui.theme.Theme;
import com.shale.ui.theme.ThemeManager;
import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ControlStyles;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.*;

/** API-only composition root. No business router, database configuration or SQL-backed preferences. */
final class ApiDesktop {
    private final Stage stage;
    private final URI origin;
    private final UUID installation;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private ApiSession active;
    private ScheduledFuture<?> subscription;
    private LoginController login;
    private boolean closed;
    private com.shale.ui.controller.MainController shell;
    private ApiSession.Workspace data;
    private final java.util.Deque<String> history = new java.util.ArrayDeque<>();
    private String page = "My Shale";
    private final boolean packaged = !System.getProperty("jpackage.app-path", "").isBlank();
    private final com.shale.desktop.update.DesktopUiUpdateLauncher updater =
            new com.shale.desktop.update.DesktopUiUpdateLauncher();
    private long revision;
    private volatile ApiSession manifestOwner;
    private com.shale.ui.services.UiUpdateLauncher.UpdateCheckResult manifest;
    private long nextManifest;

    ApiDesktop(Stage stage, URI origin, UUID installation) {
        this.stage = stage;
        this.origin = origin;
        this.installation = installation;
    }

    void showLogin() {
        if (closed) return;
        try {
            var loader = new FXMLLoader(getClass().getResource("/fxml/login.fxml"));
            ThemeManager.application().setActiveTheme(Theme.LIGHT);
            var scene = new Scene(loader.load(), 1040, 700);
            ThemeManager.application().register(scene);
            stage.setTitle("Shale");
            stage.setScene(scene);
            login = loader.getController();
            ApiSession session = active = new ApiSession(origin, installation);
            login.initApiOnly(session, result -> {
                if (active == session) subscribe(session);
            });
            stage.show();
        } catch (IOException e) {
            throw new IllegalStateException("Unable to load sign-in.", e);
        }
    }

    private void subscribe(ApiSession session) {
        login.dispose();
        login = null;
        history.clear();
        page = "My Shale";
        gate(session, "Checking workspace access and updates...");
        schedule(session, 0);
    }

    private javafx.scene.control.Button button(String text, String id, Runnable action) {
        var b = ActionButtonFactory.semantic(text, e -> action.run(),
                ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
        b.setId(id);
        return b;
    }

    private void gate(ApiSession session, String message) {
        shell = null;
        data = null;
        var status = new Label(message);
        status.setId("connectionStatus");
        var box = new VBox(16, status);
        box.setAlignment(Pos.CENTER);
        if (packaged) box.getChildren().add(button("Update now", "updateNow", this::update));
        box.getChildren().add(button("Sign out", "logoutButton", () -> end(session)));
        stage.getScene().setRoot(box);
    }

    private void update() {
        if (!packaged) return;
        try { updater.launchUpdater(); }
        catch (RuntimeException failure) {
            new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.ERROR,
                    "Unable to start the updater. Please retry.").show();
        }
    }

    private void schedule(ApiSession session, int delay) {
        long ticket = ++revision;
        subscription = worker.schedule(() -> {
            try {
                var next = session.workspace();
                if (packaged && (manifestOwner != session || System.nanoTime() >= nextManifest)) {
                    manifest = updater.checkForUpdate();
                    manifestOwner = session;
                    nextManifest = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
                }
                boolean mandatory = packaged && manifest.mandatory();
                boolean optional = packaged && manifest.updateAvailable();
                Platform.runLater(() -> {
                    if (active != session || ticket != revision) return;
                    int interval = 10;
                    if (mandatory || next.policy().blocked()) {
                        gate(session, mandatory ? "Update required to continue." : next.policy().message());
                    } else {
                        try {
                            present(session, next, optional);
                            interval = next.session().pollSeconds();
                        } catch (IOException | RuntimeException failure) {
                            gate(session, "Workspace unavailable. Retrying...");
                        }
                    }
                    schedule(session, interval);
                });
            } catch (ApiSession.Ended ended) {
                Platform.runLater(() -> end(session));
            } catch (Exception failure) {
                Platform.runLater(() -> {
                    if (active != session || ticket != revision) return;
                    gate(session, failure instanceof ApiSession.Denied
                            ? "Workspace access denied. Retrying..." : "Workspace unavailable. Reconnecting...");
                    schedule(session, 10);
                });
            }
        }, delay, TimeUnit.SECONDS);
    }

    private void present(ApiSession session, ApiSession.Workspace next, boolean optional) throws IOException {
        ThemeManager.application().setActiveTheme(Theme.fromStoredValue(next.context().preferences().get("appearance.theme")));
        if (shell == null) {
            var loader = new FXMLLoader(getClass().getResource("/fxml/main.fxml"));
            javafx.scene.Parent root = loader.load();
            shell = loader.getController();
            shell.initWorkspace(this::navigate, () -> end(session), this::update);
            stage.getScene().setRoot(root);
            shell.focusInitialPage();
        }
        var prior = data;
        data = next;
        String message = optional && !next.policy().optional() ? "Update available" : next.policy().message();
        shell.workspaceStatus(next.session().profile().email(), next.session().unread(), message, optional);
        if (!next.equals(prior)) render();
    }

    private void navigate(String destination) {
        if (data == null) return;
        if ("Back".equals(destination)) {
            if (history.isEmpty()) return;
            page = history.pop();
        } else if (!page.equals(destination)) {
            history.push(page);
            page = destination;
        }
        render();
    }

    @FunctionalInterface private interface Change { void apply(ApiSession session) throws Exception; }

    private void change(Change operation) {
        var session = active;
        if (session == null || data == null) return;
        subscription.cancel(false);
        long ticket = ++revision;
        gate(session, "Saving changes...");
        worker.execute(() -> {
            try {
                operation.apply(session);
                Platform.runLater(() -> {
                    if (active == session && ticket == revision) schedule(session, 0);
                });
            } catch (ApiSession.Ended ended) {
                Platform.runLater(() -> end(session));
            } catch (Exception failure) {
                Platform.runLater(() -> {
                    if (active != session || ticket != revision) return;
                    gate(session, "Change could not be confirmed. Reloading...");
                    schedule(session, 3);
                });
            }
        });
    }

    private void render() {
        var context = data.context();
        var identity = context.identity();
        var settings = context.preferences();
        var box = new VBox(14);
        box.setPadding(new javafx.geometry.Insets(20));
        String role = identity.admin() ? "Administrator" : "Employee";
        if (identity.attorney()) role += " / Attorney";
        var roleLabel = new Label(role);
        roleLabel.setId("employeeRole");
        String subtitle = data.session().profile().email();
        switch (page) {
            case "My Shale", "Profile" -> {
                box.getChildren().add(roleLabel);
                if (identity.organizationId() != null)
                    box.getChildren().add(new Label("Organization " + identity.organizationId()));
                box.getChildren().add(button("Unread notifications: " + data.session().unread(),
                        "unreadCount", () -> navigate("Notifications")));
                box.getChildren().add(new Label("Case, task and calendar dashboards are unavailable in this API preview."));
            }
            case "Settings" -> {
                if (!context.features().contains("preferences")) break;
                boolean dark = ThemeManager.application().getActiveTheme() == Theme.DARK;
                boolean latest = "Due Date (Latest)".equals(settings.get("my_shale_tasks.task_sort"));
                box.getChildren().addAll(new Label("Appearance"),
                        button(dark ? "Use Light theme" : "Use Dark theme", "changeTheme",
                                () -> change(s -> s.save("appearance.theme", dark ? "LIGHT" : "DARK"))),
                        new Label("My tasks sort order"),
                        button(latest ? "Use soonest first" : "Use latest first", "changeSort",
                                () -> change(s -> s.save("my_shale_tasks.task_sort",
                                        latest ? "Due Date (Soonest)" : "Due Date (Latest)"))));
            }
            case "Notifications" -> {
                if (!context.features().contains("notifications")) break;
                subtitle = "Up to 25 notifications";
                if (data.notices().isEmpty()) box.getChildren().add(new Label("No notifications"));
                for (var notice : data.notices()) {
                    var row = new javafx.scene.layout.HBox(10, new Label(notice.title()));
                    if (!notice.read()) row.getChildren().add(button("Mark read", "read" + notice.id(),
                            () -> change(s -> s.notification(notice.id(), false))));
                    row.getChildren().add(button("Dismiss", "dismiss" + notice.id(),
                            () -> change(s -> s.notification(notice.id(), true))));
                    box.getChildren().add(row);
                }
            }
            default -> box.getChildren().add(new Label(page + " requires a business service unavailable in this API preview."));
        }
        if (box.getChildren().isEmpty()) box.getChildren().add(new Label("Access unavailable."));
        var scroll = new javafx.scene.control.ScrollPane(box);
        scroll.setFitToWidth(true);
        shell.workspacePage(page, subtitle, scroll, !history.isEmpty());
    }

    private void end(ApiSession session) {
        if (active != session) return;
        active = null;
        data = null;
        shell = null;
        subscription.cancel(false);
        stage.getScene().setRoot(new VBox(new Label("Signing out…")));
        worker.execute(() -> {
            session.logout();
            Platform.runLater(this::showLogin);
        });
    }

    void close() {
        closed = true;
        if (login != null) login.dispose();
        if (subscription != null) subscription.cancel(false);
        var session = active;
        active = null;
        if (session != null) worker.execute(session::close);
        worker.shutdown();
    }
}
