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
    private String lastCursor;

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
        lastCursor = null;
        login.dispose();
        login = null;
        var title = new Label("Shale");
        title.getStyleClass().add("title");
        var account = new Label();
        var unread = new Label();
        unread.setId("unreadCount");
        var status = new Label("Connecting to notifications…");
        status.setId("connectionStatus");
        var logout = ActionButtonFactory.semantic("Sign out", e -> end(session),
                ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
        logout.setId("logout");
        var panel = new VBox(18, title, account, unread, status, logout);
        panel.setAlignment(Pos.CENTER);
        stage.getScene().setRoot(panel);
        schedule(session, account, unread, status, 0);
    }

    private void schedule(ApiSession session, Label account, Label unread, Label status, int delay) {
        subscription = worker.schedule(() -> {
            try {
                var snapshot = session.poll();
                Platform.runLater(() -> {
                    if (active != session) return;
                    account.setText(snapshot.profile().email());
                    unread.setText("Unread notifications: " + snapshot.unread());
                    boolean changed = lastCursor != null && !lastCursor.equals(snapshot.cursor());
                    lastCursor = snapshot.cursor();
                    status.setText(changed ? "New notification" : "Connected");
                    schedule(session, account, unread, status, snapshot.pollSeconds());
                });
            } catch (ApiSession.Ended denied) {
                Platform.runLater(() -> end(session));
            } catch (Exception interrupted) {
                Platform.runLater(() -> {
                    if (active != session) return;
                    account.setText("");
                    unread.setText("");
                    status.setText("Offline. Reconnecting...");
                    schedule(session, account, unread, status, 10);
                });
            }
        }, delay, TimeUnit.SECONDS);
    }

    private void end(ApiSession session) {
        if (active != session) return;
        active = null;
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
