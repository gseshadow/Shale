package com.shale.desktop;

import com.shale.contracts.*;

import com.shale.desktop.session.DirectoryClient;
import com.shale.contracts.RolePermission;
import com.shale.contracts.CaseProfile;
import com.shale.contracts.TaskEditor;
import com.shale.contracts.TaskEditor.*;
import com.shale.ui.component.dialog.NewTaskDialog;
import com.shale.ui.component.dialog.TaskDetailDialog;
import com.shale.ui.component.dialog.TaskDetailDialog.*;

import com.shale.desktop.session.ApiSession;
import com.shale.core.update.InSessionAutomaticUpdateScheduler;
import com.shale.core.update.UnattendedUpdateEligibility;
import com.shale.core.update.WorkstationUpdatePreference;
import com.shale.core.update.UpdateInvocationMode;
import com.shale.desktop.update.AutomaticUpdatePreferenceService;
import com.shale.ui.activity.ForegroundHumanActivityObserver;
import com.shale.ui.services.SafeWorkDrainCoordinator;
import com.shale.ui.services.CooperativeShutdownCoordinator;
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
    private volatile ApiSession active;
    private ScheduledFuture<?> subscription;
    private LoginController login;
    private volatile boolean closed;
    private volatile com.shale.ui.controller.MainController shell;
    private ApiSession.Workspace data;
    private final java.util.Deque<String> history = new java.util.ArrayDeque<>();
    private String page = "My Shale";
    private final boolean packaged = !System.getProperty("jpackage.app-path", "").isBlank();
    private final com.shale.desktop.update.DesktopUiUpdateLauncher updater =
            new com.shale.desktop.update.DesktopUiUpdateLauncher();
    private long revision;
    private ApiSession.BoardQuery query;
    private com.shale.ui.controller.MyShaleController dashboard;
    private javafx.scene.Parent dashboardRoot;
    private com.shale.ui.state.AppState state;
    private com.shale.ui.notification.NotificationCenterService center;
    private volatile boolean updating;
    private volatile boolean foreground;
    private final ForegroundHumanActivityObserver activity = new ForegroundHumanActivityObserver(java.time.Clock.systemUTC());
    private final SafeWorkDrainCoordinator drain = new SafeWorkDrainCoordinator(ignored -> {});
    private final CooperativeShutdownCoordinator shutdown = new CooperativeShutdownCoordinator(
            drain::cooperativeShutdownReadiness, Platform::runLater, Platform::exit);
    private InSessionAutomaticUpdateScheduler automatic;
    private volatile ApiSession manifestOwner;
    private com.shale.ui.services.UiUpdateLauncher.UpdateCheckResult manifest;
    private long nextManifest;

    ApiDesktop(Stage stage, URI origin, UUID installation) {
        this.stage = stage;
        stage.focusedProperty().addListener((obs, old, focused) -> foreground = focused && stage.isShowing());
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
        updating = false;
        foreground = stage.isFocused();
        activity.start(stage);
        if (packaged) {
            automatic = new InSessionAutomaticUpdateScheduler(AutomaticUpdatePreferenceService.resolvePlatformDefault(),
                    () -> eligibility(session), ignored -> Platform.runLater(() -> handoff(session, true)));
            automatic.start();
        }
        query = null;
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

    private javafx.scene.Parent suspendedDirectory;

    private void gate(ApiSession session, String message) {
        stopAnnouncements();
        suspendedDirectory=null;
        clearDirectory();
        disposeCases();
        shell = null;
        query = null;
        dashboard = null;
        dashboardRoot = null;
        center = null;
        state = null;
        data = null;
        showGate(session,message);
    }

    private void showGate(ApiSession session,String message) {
        var status = new Label(message);
        status.setId("connectionStatus");
        var box = new VBox(16, status);
        box.setAlignment(Pos.CENTER);
        if (packaged) box.getChildren().add(button("Update now", "updateNow", this::update));
        box.getChildren().add(button("Sign out", "logoutButton", () -> end(session)));
        stage.getScene().setRoot(box);
    }

    private UnattendedUpdateEligibility.Inputs eligibility(ApiSession session) {
        try {
            var policy = session.currentPolicy();
            boolean ready = drain.cooperativeShutdownReadiness().permitsUnattendedShutdown();
            return new UnattendedUpdateEligibility.Inputs(
                    new WorkstationUpdatePreference(WorkstationUpdatePreference.Status.UNAVAILABLE),
                    policy.state(), updater.automaticAvailability(policy.state(), policy.target()),
                    java.time.ZonedDateTime.now(), activity.lastHumanActivityAt(), foreground, !ready, ready,
                    updater.automaticExecutionLockAvailable(), updater.automaticWindowsCapabilityAvailable());
        } catch (Exception unavailable) {
            throw new IllegalStateException("Update evaluation unavailable.");
        }
    }

    private void update() { handoff(active, false); }

    private void handoff(ApiSession session, boolean unattended) {
        if (!packaged || updating || active != session || session == null || closed) return;
        updating = true;
        revision++;
        subscription.cancel(false);
        gate(session, "Preparing to update...");
        // Serialize behind saves and rotations. Never terminate the JVM or abandon a pending write.
        worker.execute(() -> Platform.runLater(() -> {
            if (active != session || closed) return;
            shutdown.requestIfReady(() -> {
                if (active != session || closed) return false;
                if (unattended && (foreground || !UnattendedUpdateEligibility.idle(java.time.Instant.now(),
                        activity.lastHumanActivityAt()) || !updater.automaticExecutionLockAvailable())) {
                    updating = false;
                    schedule(session, 0);
                    return false;
                }
                try {
                    updater.launchUpdater(unattended ? UpdateInvocationMode.UNATTENDED : UpdateInvocationMode.MANUAL);
                    return true;
                } catch (RuntimeException failure) {
                    updating = false;
                    schedule(session, 0);
                    if (!unattended) new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.ERROR,
                            "Unable to start the updater. Please retry.").show();
                    return false;
                }
            });
        }));
    }

    private com.shale.ui.whatsnew.WhatsNewCoordinator announcements;
    private javafx.stage.Stage announcementWindow;

    private void startAnnouncements(ApiSession session) {
        if (announcements != null) return;
        var releases = new com.shale.desktop.session.ReleaseAnnouncements(session);
        announcements = new com.shale.ui.whatsnew.WhatsNewCoordinator(releases, releases,
                com.shale.ui.services.AppVersionProvider::currentVersion, Platform::runLater,
                (presentation, dismissed) -> {
                    if (active == session && data != null && shell != null)
                        announcementWindow = com.shale.ui.whatsnew.WhatsNewDialog.show(stage, presentation, dismissed);
                });
        announcements.start(data.context().tenant(), data.context().employee());
    }

    private void stopAnnouncements() {
        if (announcements != null) announcements.close();
        announcements = null;
        if (announcementWindow != null) announcementWindow.hide();
        announcementWindow = null;
    }

    private void stopLifecycle() {
        stopAnnouncements();
        activity.stop();
        if (automatic != null) automatic.close();
        automatic = null;
    }

    private void schedule(ApiSession session, int delay) {
        long ticket = ++revision;
        var requested = query;
        subscription = worker.schedule(() -> {
            try {
                var next = session.workspace(requested, activity.lastHumanActivityAt());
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
                        dismissEditors();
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
                    // Do not destroy the editor's worker, draft or replay ID during a network outage.
                    // The disconnected scene cannot be restored until the same session passes bootstrap.
                    if(("Settings".equals(page) || teamRoot!=null || directoryRoot!=null || calendarRoot!=null || employeeCalendarRoot!=null || documents.containsKey(page)) && shell!=null && failure instanceof IOException
                            && !(failure instanceof ApiSession.BoardTooLarge) && !(failure instanceof ApiSession.Denied)) {
                        if(suspendedDirectory==null) {
                            suspendedDirectory=stage.getScene().getRoot();
                            var document=documents.get(page);
                            if(document!=null && document.controller!=null) document.controller.suspendActivity();
                        }
                        showGate(session,"Workspace unavailable. Reconnecting...");
                    } else gate(session, failure instanceof ApiSession.BoardTooLarge
                            ? "Dashboard exceeds the supported size. Contact your administrator."
                            : failure instanceof ApiSession.Denied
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
        if(suspendedDirectory!=null) {
            stage.getScene().setRoot(suspendedDirectory);
            suspendedDirectory=null;
        }
        var prior = data;
        data = next;
        if (audit != null && next.context().identity().admin()) audit.refreshActivity();
        if(calendar!=null && "Calendar".equals(page)) calendar.refreshCurrentRange();
        String message = optional && !next.policy().optional() ? "Update available" : next.policy().message();
        shell.workspaceStatus(next.session().profile().email(), next.session().unread(), message, optional);
        if (!next.equals(prior) || page.startsWith("Case ")) {
            if (dashboard != null) populateDashboard();
            if(employeeCalendar!=null && prior!=null && !prior.context().identity().equals(next.context().identity()))
                employeeCalendar.refreshWorkspaceAccess();
            render();
        }
        startAnnouncements(session);
        if (prior == null) worker.execute(WindowsUpgradeResidue::afterLogin);
    }

    private final java.util.Map<String, Document> documents = new java.util.LinkedHashMap<>();
    private long navigation;

    private com.shale.ui.controller.CalendarController calendar;
    private javafx.scene.Parent calendarRoot;
    private Long calendarEvent;

    private com.shale.ui.controller.UserController employeeCalendar;
    private javafx.scene.Parent employeeCalendarRoot;
    private Long openDate;

    private com.shale.ui.controller.TeamController team;
    private javafx.scene.Parent teamRoot;

    private javafx.scene.Parent employeeSchedule(int employee) throws IOException {
        if(employeeCalendar==null) {
            if(dashboard==null) loadDashboard();
            var session=active;
            var loader=new FXMLLoader(getClass().getResource("/fxml/user.fxml"));
            employeeCalendarRoot=loader.load();
            com.shale.ui.controller.UserController view=loader.getController();
            employeeCalendar=view;
            var bridge=new DirectoryClient(session,()->session==active && employeeCalendar==view,
                    ()->end(session),0,ignored->{});
            view.workspaceTasks(id->openTask(session,id,false,null),(id,done)->openTask(session,id,false,done));
            view.init(employee,new com.shale.ui.services.UserDetailService(bridge.employees()),state,null,
                    id->{if(employeeCalendar==view)navigate("Case "+id);},
                    (id,date)->{if(employeeCalendar==view){navigate("Case "+id);openDate=date;}},
                    id->{if(employeeCalendar==view)employee(id);},null,null,
                    new com.shale.ui.services.CalendarService(bridge.calendar()));
        }
        return employeeCalendarRoot;
    }

    private void closeCalendar() {
        if(team!=null)team.disposeWorkspace();
        team=null;
        teamRoot=null;
        if(employeeCalendar!=null) employeeCalendar.disposeSchedule();
        employeeCalendar=null;
        employeeCalendarRoot=null;
        if(calendar!=null) calendar.disposeWorkspace();
        calendar=null;
        calendarRoot=null;
    }

    private void openCalendarEvent(long id) {
        calendarEvent=id;
        navigate("Calendar");
    }

    private void disposeCases() {
        closeGrid();
        closeCalendar();
        calendarEvent=null;
        openDate=null;
        documents.values().forEach(Document::dispose);
        documents.clear();
    }

    private final class Document implements com.shale.ui.controller.CaseController.ProfileActions {
        final ApiSession session;
        final int id;
        final String key;
        com.shale.ui.controller.CaseController controller;
        javafx.scene.Parent root;
        long request;
        long displayed = -1;
        long stopped = -1;

        void dispose() {
            request++;
            if (controller!=null) controller.disposeApiParticipants();
        }

        Document(ApiSession session, int id) {
            this.session = session;
            this.id = id;
            key = "Case " + id;
        }

        boolean current() {
            return session == active && data != null && key.equals(page) && documents.get(key) == this;
        }

        public void task(long task, Boolean completed) {
            if (current()) openTask(session, task, false, completed);
        }

        public void create() {
            if (current()) openTask(session, id, true, null);
        }

        public void unavailable(String feature) {
            if (current()) taskError(stage, feature + " is unavailable in API-only mode.");
        }

        public void confirm(CaseProfile.Confirmation confirmation) {
            if (!current()) return;
            worker.execute(() -> {
                try {
                    session.confirmDate(id, confirmation);
                    Platform.runLater(() -> {
                        if(!current()) return;
                        if(controller!=null) controller.datesChanged();
                        refresh();
                    });
                } catch (ApiSession.Ended ended) {
                    Platform.runLater(() -> end(session));
                } catch (Exception error) {
                    Platform.runLater(() -> {
                        if (!current()) return;
                        refresh();
                        taskError(stage, "Date confirmation could not be verified. Check access and the latest date.");
                    });
                }
            });
        }

        public void browse(CaseProfile.Part part) {
            if (!current()) return;
            var dialog = new javafx.scene.control.Dialog<Void>();
            dialog.initOwner(stage);
            dialog.setTitle("Case " + id + " · " + part.name().toLowerCase(java.util.Locale.ROOT).replace('_',' '));
            dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
            var rows = new javafx.scene.control.ListView<String>();
            rows.setPrefSize(540, 440);
            var previous = button("Previous", "caseSectionPrevious", () -> {});
            var next = button("Next", "caseSectionNext", () -> {});
            var status = new Label();
            dialog.getDialogPane().setContent(new VBox(10,rows,new javafx.scene.layout.HBox(12,previous,status,next)));
            long route = navigation;
            class Pager {
                int offset;
                String revision;
                void load(int position) {
                    if (!current() || route != navigation) { dialog.close(); return; }
                    previous.setDisable(true);
                    next.setDisable(true);
                    status.setText("Loading…");
                    worker.execute(() -> {
                        try {
                            var page = session.caseSection(id, part, position);
                            Platform.runLater(() -> {
                                if (!dialog.isShowing() || !current() || navigation != route) { dialog.close(); return; }
                                if (page.revision() == null || (revision != null && !revision.equals(page.revision()))) {
                                    rows.getItems().clear();
                                    status.setText("List changed. Close and reopen to refresh.");
                                    return;
                                }
                                revision = page.revision();
                                offset = position;
                                rows.getItems().setAll(page.rows());
                                rows.scrollTo(0);
                                previous.setDisable(offset == 0);
                                next.setDisable(!page.more());
                                status.setText(page.rows().isEmpty() ? "No entries" :
                                        (offset + 1) + "–" + (offset + page.rows().size()));
                            });
                        } catch (Exception failure) {
                            Platform.runLater(dialog::close);
                            if (failure instanceof ApiSession.Ended) Platform.runLater(() -> end(session));
                            else Platform.runLater(() -> { if (current()) taskError(stage, "Section unavailable."); });
                        }
                    });
                }
            }
            Pager pager = new Pager();
            previous.setOnAction(e -> pager.load(pager.offset - 40));
            next.setOnAction(e -> pager.load(pager.offset + 40));
            dialog.setOnShown(e -> pager.load(0));
            dialog.show();
        }

        public void save(CaseProfile.Edit edit) {
            // An open dialog can outlive the shell during a connection interruption.
            // Keep its original version and require the same authenticated case.
            if (!current()) {
                if (active != session) return;
                Document restored = documents.get(key);
                if (restored != null && restored.current() && restored.displayed == navigation)
                    restored.save(edit);
                else taskError(stage, "Case unavailable. The edit was not saved.");
                return;
            }
            worker.execute(() -> {
                try {
                    if (active != session) return;
                    session.editCase(id, edit);
                    Platform.runLater(() -> { if (current()) refresh(); });
                } catch (ApiSession.Ended ended) {
                    Platform.runLater(() -> { if (active == session) end(session); });
                } catch (Exception failure) {
                    Platform.runLater(() -> {
                        if (!current()) return;
                        refresh();
                        taskError(stage, failure instanceof ApiSession.Denied
                                ? "You no longer have permission to edit this case."
                                : failure instanceof ApiSession.Conflict
                                ? "Case changed. Review the latest values before editing again."
                                : "Save could not be confirmed. Check the refreshed case.");
                    });
                }
            });
        }

        public void refresh() {
            if (!current() || stopped == navigation) return;
            long ticket = ++request;
            long route = navigation;
            boolean tasks = controller != null && controller.wantsTasks();
            int offset = tasks ? controller.taskOffset() : 0;
            boolean completed = tasks && controller.includeCompleted();
            String order = controller == null ? "DUE_DATE_ASC" : controller.taskOrder();
            if (displayed != route) shell.workspacePage(key, "", new Label("Loading case…"), true);
            worker.execute(() -> {
                try {
                    var value = tasks ? null : session.caseProfile(id);
                    var batch = tasks ? session.caseTasks(id, order, offset, completed) : null;
                    Platform.runLater(() -> {
                        if (!current() || ticket != request || route != navigation) return;
                        if ((tasks ? batch.tenant() : value.tenant()) != data.context().tenant()
                                || (tasks ? batch.employee() : value.employee()) != data.context().employee()) {
                            failed(ticket, route);
                            return;
                        }
                        try {
                            if (controller == null) {
                                var loader = new FXMLLoader(getClass().getResource("/fxml/case.fxml"));
                                root = loader.load();
                                controller = loader.getController();
                                var bridge = new DirectoryClient(session,this::current,() -> end(session),0,ignored -> {});
                                controller.attachParticipants(bridge);
                                controller.attachActivity(bridge);
                                controller.attachCalendar(bridge.calendar());
                                controller.attachLookupManagement(bridge.configuration());
                                controller.attachManagement(bridge.management(),()->{
                                    if(current()) { dispose(); documents.remove(key); navigate("Cases"); }
                                });
                                controller.initProfile(value, state, this);
                                controller.attachMaterials(new com.shale.desktop.session.MaterialInventoryClient(
                                    session,this::current,()->end(session)),bridge.materials(value.id()));
                                controller.setOnOpenUser(user -> { if(current()) employee(user); });
                                controller.setOnOpenContact(contact -> { if(current())navigate("Contact "+contact); });
                                controller.setOnOpenOrganization(org -> { if(current())navigate("Organization "+org); });
                            } else if (tasks) controller.acceptTasks(batch);
                            else controller.acceptProfile(value);
                            if (displayed != route) shell.workspacePage(key, "", root, true);
                            displayed = route;
                            if(openDate!=null) {
                                long date=openDate;
                                openDate=null;
                                controller.openAuthoritativeCaseDate(date);
                            }
                        } catch (IOException | RuntimeException invalid) {
                            failed(ticket, route);
                        }
                    });
                } catch (ApiSession.Ended ended) {
                    Platform.runLater(() -> end(session));
                } catch (ApiSession.CaseFailure permanent) {
                    Platform.runLater(() -> failed(ticket, route, permanent.getMessage()));
                } catch (ApiSession.Denied denied) {
                    Platform.runLater(() -> failed(ticket, route, "Access to this case was denied."));
                } catch (Exception transientFailure) {
                    Platform.runLater(() -> {
                        if (!current() || request != ticket || navigation != route) return;
                        displayed = -1;
                        shell.workspacePage(key, "", new Label("Case unavailable. Retrying…"), true);
                    });
                }
            });
        }

        void failed(long ticket, long route) {
            failed(ticket, route, "Case response could not be displayed.");
        }

        void failed(long ticket, long route, String message) {
            if (!current() || ticket != request || route != navigation) return;
            stopped = route;
            displayed = -1;
            controller = null;
            root = null;
            dismissEditors();
            shell.workspacePage(key, "", new Label(message), true);
        }
    }

    private volatile long directoryGeneration;
    private javafx.scene.Node directoryRoot;
    private String directoryPage;
    private int directoryOffset;
    private com.shale.contracts.Directory.Cursor documentCursor=new com.shale.contracts.Directory.Cursor();

    private Runnable releaseDirectory=() -> {};
    private javafx.animation.Timeline directoryWatch;
    private javafx.scene.control.Dialog<Void> relationshipDialog;

    private void disposeDirectoryView() {
        if(directoryWatch!=null) directoryWatch.stop();
        directoryWatch=null;
        if(relationshipDialog!=null) relationshipDialog.close();
        relationshipDialog=null;
        releaseDirectory.run();
        releaseDirectory=() -> {};
    }

    private boolean directoryEditorOpen() {
        return javafx.stage.Window.getWindows().stream().anyMatch(w ->
                w instanceof javafx.stage.Stage child && child.getOwner()==stage && child.isShowing());
    }

    private void watchProfile(DirectoryClient client,int id,boolean contact,java.util.function.BooleanSupplier current) {
        var checking=new java.util.concurrent.atomic.AtomicBoolean();
        directoryWatch=new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.seconds(8),e->{
            if(!current.getAsBoolean() || suspendedDirectory!=null || !stage.isShowing() || directoryEditorOpen()
                    || !checking.compareAndSet(false,true))return;
            worker.execute(()->{
                try {
                    if(client.changedSinceLoad(contact,id)) Platform.runLater(()->{
                        if(current.getAsBoolean() && !directoryEditorOpen()) {
                            directoryPage=null;
                            render();
                        }
                    });
                } catch(RuntimeException unavailable) {
                    // Keep the displayed snapshot during a temporary disconnect. Session failures
                    // are handled by the request bridge, and the next tick checks again.
                } finally { checking.set(false); }
            });
        }));
        directoryWatch.setCycleCount(javafx.animation.Animation.INDEFINITE);
        directoryWatch.play();
    }

    private volatile com.shale.ui.controller.SettingsController settingsView;
    private VBox configurationPanel;
    private boolean settingsAdmin;

    private void disposeConfiguration(){
        if(settingsView!=null)settingsView.disposeConfiguration();
        settingsView=null;
        configurationPanel=null;
    }

    private VBox configurationPanel() throws IOException {
        if(dashboard==null)loadDashboard();
        if(settingsView==null || settingsAdmin!=state.isAdmin()){
            disposeConfiguration();
            var loader=new FXMLLoader(getClass().getResource("/fxml/settings.fxml"));
            loader.load();
            com.shale.ui.controller.SettingsController view=loader.getController();
            var session=active;
            settingsView=view;
            settingsAdmin=state.isAdmin();
            var bridge=new DirectoryClient(session,()->active==session && settingsView==view,
                    ()->end(session),0,ignored->{});
            configurationPanel=view.workspaceConfiguration(state,bridge.configuration(),bridge.calendar().dates());
            view.attachSessions(configurationPanel, session.settingsBridge(
                    () -> active == session && settingsView == view,
                    () -> Platform.runLater(() -> end(session))), bridge.employees());
        }
        return configurationPanel;
    }

    private volatile javafx.scene.Parent reportingRoot;
    private com.shale.ui.controller.ReportsController reports;
    private com.shale.ui.controller.AuditLogViewerController audit;

    private void closeReporting() {
        reportingRoot = null;
        if (reports != null) reports.disposeWorkspace();
        if (audit != null) audit.disposeWorkspace();
        reports = null;
        audit = null;
    }

    private void clearDirectory() {
        closeReporting();
        disposeConfiguration();
        com.shale.ui.component.spellcheck.UserDictionarySession.clearWorkspace();
        suspendedDirectory=null;
        disposeDirectoryView();
        directoryGeneration++;
        directoryPage = null;
        directoryRoot = null;
        if (shell != null) shell.disposeSearchPopup();
    }

    private void bindDirectory() {
        var session = active;
        var owner = shell;
        var client = new DirectoryClient(session, () -> session == active && shell == owner,
                () -> end(session),0,ignored -> {});
        shell.bindDirectory(state,client,term -> {
            if (session == active && shell == owner) navigate("Search " + term);
        }, row -> {
            if (session != active || shell != owner) return;
            switch (row.type()) {
                case CASE -> navigate("Case "+row.id());
                case CONTACT -> navigate("Contact "+row.id());
                case ORGANIZATION -> navigate("Organization "+row.id());
                case TASK -> openTask(session,row.id(),false,null);
                case USER -> employee(row.id());
                default -> taskError(stage,"This destination is not available in the API workspace.");
            }
        });
    }

    private void employee(long id) {
        if (id == data.context().employee()) navigate("Profile");
        else navigate("Employee "+id);
    }

    private boolean directory(String subtitle) {
        String route=page;
        boolean search=route.startsWith("Search ");
        String view = search ? "search" : route.startsWith("Contact ") ? "contact" :
                route.startsWith("Organization ") ? "organization" :
                route.equals("Contacts") ? "contacts" : route.equals("Organizations") ? "organizations" : null;
        if (view==null) return false;
        subtitle = switch(view) {
            case "contacts" -> "Manage clients, experts, and other contacts.";
            case "organizations" -> "Browse, search, and manage organizations.";
            case "search" -> "Results for: \"" + route.substring(7) + "\"";
            default -> subtitle;
        };
        if (route.equals(directoryPage) && directoryRoot!=null) {
            shell.workspacePage(search ? "Search" : route,subtitle,directoryRoot,true);
            return true;
        }
        try {
            if (dashboard==null) loadDashboard();
            var session=active;
            disposeDirectoryView();
            long generation=++directoryGeneration;
            int index=directoryOffset;
            java.util.function.BooleanSupplier current=() -> session==active && generation==directoryGeneration;
            var previous=button("Previous","directoryPrevious",() -> directoryPage(index-1));
            previous.setDisable(index==0);
            var next=button("Next","directoryNext",() -> directoryPage(index+1));
            var controls=new javafx.scene.layout.HBox(12,previous,
                    new Label((search ? "Results" : "Related cases")+" · Page "+(index+1)),next);
            controls.setVisible(false);
            controls.setManaged(false);
            var client=new DirectoryClient(session,current,() -> end(session),index,more -> Platform.runLater(() -> {
                if (!current.getAsBoolean()) return;
                next.setDisable(!more);
                controls.setManaged(index>0 || more);
                controls.setVisible(controls.isManaged());
            }));
            if(index==0)documentCursor=new com.shale.contracts.Directory.Cursor();
            client.continueDocument(documentCursor,()->directoryPage(0));
            var loader=new FXMLLoader(getClass().getResource("/fxml/"+view+".fxml"));
            javafx.scene.Parent content=loader.load();
            java.util.function.Consumer<Integer> openCase=id -> { if(current.getAsBoolean())navigate("Case "+id); };
            java.util.function.Consumer<Integer> contact=id -> { if(current.getAsBoolean())navigate("Contact "+id); };
            java.util.function.Consumer<Integer> firm=id -> { if(current.getAsBoolean())navigate("Organization "+id); };
            switch(view) {
                case "contacts" -> {
                    com.shale.ui.controller.ContactsController c=loader.getController();
                    releaseDirectory=c::disposeDirectory;
                    c.setWorkGate(drain::tryStart);
                    c.init(state,client.contacts(),null,contact);
                }
                case "contact" -> {
                    com.shale.ui.controller.ContactViewController c=loader.getController();
                    releaseDirectory=c::dispose;
                    c.manageWorkspaceLifecycle();
                    c.setWorkGate(drain::tryStart);
                    c.setContactService(client.contacts());
                    c.bindSharedLinks(client::sharedLinks);
                    c.init(Integer.parseInt(route.substring(8)),new com.shale.ui.services.ContactDetailService(client),
                            state,openCase,client.cases(),() -> {if(current.getAsBoolean()) navigate("Contacts");},
                            null,contact,null);
                }
                case "organizations" -> {
                    com.shale.ui.controller.OrganizationsController c=loader.getController();
                    releaseDirectory=c::disposeDirectory;
                    c.init(state,null,client,firm,null);
                    c.setCreateRemote(() -> {
                        try {
                            var create=new FXMLLoader(getClass().getResource("/fxml/new-organization.fxml"));
                            var dialog=new javafx.stage.Stage();
                            dialog.initOwner(stage);
                            dialog.initModality(javafx.stage.Modality.WINDOW_MODAL);
                            dialog.setTitle("New Organization");
                            dialog.setScene(new javafx.scene.Scene(create.load()));
                            com.shale.ui.theme.ThemeManager.application().register(dialog.getScene());
                            dialog.setOnHidden(e->com.shale.ui.theme.ThemeManager.application().unregister(dialog.getScene()));
                            com.shale.ui.controller.NewOrganizationController editor=create.getController();
                            editor.init(state,client.organizations(),dialog,firm);
                            dialog.show();
                        } catch (IOException failed) { taskError(stage,"Organization editor unavailable."); }
                    });
                }
                case "organization" -> {
                    com.shale.ui.controller.OrganizationController c=loader.getController();
                    releaseDirectory=c::disposeDirectory;
                    c.bindRelated(client::related);
                    c.init(Integer.parseInt(route.substring(13)),client,client.organizations(),null,state,null,
                            openCase,() -> {if(current.getAsBoolean())navigate("Organizations");});
                }
                case "search" -> {
                    String term=route.substring(7);
                    com.shale.ui.controller.SearchController c=loader.getController();
                    releaseDirectory=c::disposeDirectory;
                    c.bindSearch(() -> client.search(term,index));
                    c.bindManagement(client.management());
                    c.init(state,null,null,null,term,openCase,contact,firm,this::employee,
                            id -> {if(current.getAsBoolean())openTask(session,id,false,null);},
                            id -> openCalendarEvent(id));
                }
            }
            var footer = new VBox(6,controls);
            if ("organization".equals(view) || "contact".equals(view)) {
                boolean isContact = "contact".equals(view);
                int id = Integer.parseInt(route.substring(route.indexOf(' ')+1));
                var linkBar = new javafx.scene.layout.HBox(10,button(isContact?"Organization affiliation":"Associated contacts",
                        "directoryLinks",()->directoryLinks(client,id,isContact,current)));
                footer.getChildren().add(linkBar);
                watchProfile(client,id,isContact,current);
                if (isContact) worker.execute(()->{
                    try {
                        var links=client.employer(id);
                        Platform.runLater(()->{
                            if(current.getAsBoolean()) for(var entry:links.entries())
                                linkBar.getChildren().add(button(entry.name(),"openAffiliation",()->firm.accept(entry.id())));
                        });
                    } catch(RuntimeException e) {
                        Platform.runLater(()->{if(current.getAsBoolean())linkBar.getChildren().add(new Label("Affiliation unavailable."));});
                    }
                });
            }
            directoryRoot=new javafx.scene.layout.BorderPane(content,null,null,footer,null);
            directoryPage=route;
            shell.workspacePage(search ? "Search" : route,subtitle,directoryRoot,true);
        } catch (Exception e) {
            disposeDirectoryView();
            shell.workspacePage("Directory",subtitle,new Label("Directory unavailable. Go back and try again."),true);
        }
        return true;
    }

    private void directoryLinks(DirectoryClient client, int id, boolean contact,
            java.util.function.BooleanSupplier current) {
        var dialog=new javafx.scene.control.Dialog<Void>();
        dialog.initOwner(stage);
        dialog.setTitle(contact ? "Organization affiliation" : "Associated contacts");
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        var search=new javafx.scene.control.TextField();
        search.setPromptText("Search organizations");
        search.setId("affiliationQuery");
        com.shale.ui.util.ControlStyles.formControl(search);
        var list=new javafx.scene.control.ListView<com.shale.contracts.Directory.Entry>();
        list.setPrefSize(460,360);
        list.setCellFactory(ignored -> new javafx.scene.control.ListCell<>() {
            protected void updateItem(com.shale.contracts.Directory.Entry value,boolean empty) {
                super.updateItem(value,empty);
                setGraphic(null);
                setText(null);
                if(empty || value==null)return;
                if(!contact){setText(value.name());return;}
                var card=new com.shale.ui.component.factory.OrganizationCardFactory(i->{}).create(
                    new com.shale.ui.component.factory.OrganizationCardFactory.OrganizationCardModel(
                        value.id(),value.name(),null,null,value.phone(),value.email(),null,null,null,null,null,null,null,null,null),
                    com.shale.ui.component.factory.OrganizationCardFactory.Variant.MINI);
                card.setMouseTransparent(true);
                setGraphic(card);
            }
        });
        var status=new Label();
        var previous=button("Previous","affiliationPrevious",()->{});
        var next=button("Next","affiliationNext",()->{});
        var open=button("Open","affiliationOpen",()->{
            var row=list.getSelectionModel().getSelectedItem();
            if(row==null || !current.getAsBoolean())return;
            dialog.close();
            navigate((contact ? "Organization " : "Contact ")+row.id());
        });
        var select=button("Set organization","affiliationSave",()->{});
        var remove=button("Remove affiliation","affiliationRemove",()->{});
        open.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        select.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        var actions=new javafx.scene.layout.HBox(10,previous,next,open);
        var box=new VBox(10,status);
        if(contact) { box.getChildren().add(search); actions.getChildren().addAll(select,remove); }
        box.getChildren().addAll(list,actions);
        dialog.getDialogPane().setContent(box);
        class Picker {
            int index;
            volatile int ticket;
            boolean saving;
            boolean refreshing;
            void refreshMembers(){
                if(refreshing)return;
                refreshing=true;
                int token=ticket;
                int requested=index;
                worker.execute(()->{
                    try {
                        var page=client.members(id,requested*20);
                        Platform.runLater(()->{
                            if(!current.getAsBoolean() || token!=ticket || !dialog.isShowing())return;
                            if(page.entries().isEmpty() && requested>0){load(0);return;}
                            var selected=list.getSelectionModel().getSelectedItem();
                            if(!list.getItems().equals(page.entries())){
                                list.getItems().setAll(page.entries());
                                if(selected!=null)page.entries().stream().filter(r->r.id()==selected.id())
                                        .findFirst().ifPresent(list.getSelectionModel()::select);
                            }
                            next.setDisable(!page.more());
                            status.setText(page.entries().isEmpty()?"No results":"Page "+(index+1));
                        });
                    } catch(RuntimeException failure) {
                        Platform.runLater(()->{if(token!=ticket || !current.getAsBoolean() || !dialog.isShowing())return;
                            if(failure instanceof com.shale.contracts.Directory.Changed && requested>0)load(0);
                            else status.setText("Refresh unavailable. Showing previous results.");});
                    } finally {Platform.runLater(()->refreshing=false);}
                });
            }
            void load(int number) {
                int token=++ticket;
                String term=search.getText();
                previous.setDisable(true); next.setDisable(true);
                list.getItems().clear();
                status.setText("Loading…");
                worker.execute(()->{
                    if(token!=ticket || !current.getAsBoolean())return;
                    try {
                        var page=contact ? client.choices(term,number,true) : client.members(id,number*20);
                        Platform.runLater(()->{
                            if(!current.getAsBoolean() || token!=ticket || !dialog.isShowing())return;
                            index=number;
                            previous.setDisable(number==0); next.setDisable(!page.more());
                            list.getItems().setAll(page.entries());
                            status.setText(page.entries().isEmpty()?"No results":"Page "+(index+1));
                        });
                    } catch(RuntimeException e) {
                        Platform.runLater(()->{if(token!=ticket || !current.getAsBoolean() || !dialog.isShowing())return;
                            if(e instanceof com.shale.contracts.Directory.Changed && number>0)load(0);
                            else status.setText("Could not load entries.");});
                    }
                });
            }
            void save(Integer value) {
                if (saving || !current.getAsBoolean())return;
                saving=true;
                box.setDisable(true);
                worker.execute(()->{
                    try(var ignored=drain.saveStarted()) {
                        client.affiliate(id,value);
                        Platform.runLater(()->{
                            if(!current.getAsBoolean())return;
                            dialog.close();
                            directoryPage=null;
                            render();
                        });
                    } catch(Exception e) {
                        Platform.runLater(()->{
                            saving=false;box.setDisable(false);
                            status.setText("Save not confirmed. Check the contact before retrying.");
                        });
                    }
                });
            }
        }
        var picker=new Picker();
        var delay=new javafx.animation.PauseTransition(javafx.util.Duration.millis(250));
        delay.setOnFinished(e->picker.load(0));
        search.textProperty().addListener((o,a,b)->{picker.ticket++;list.getItems().clear();delay.playFromStart();});
        previous.setOnAction(e->picker.load(picker.index-1));
        next.setOnAction(e->picker.load(picker.index+1));
        select.setOnAction(e->picker.save(list.getSelectionModel().getSelectedItem().id()));
        remove.setOnAction(e->picker.save(null));
        dialog.setOnShown(e->picker.load(0));
        var refresh=new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.seconds(8),e->{
            if(!contact && current.getAsBoolean() && dialog.isShowing())picker.refreshMembers();
        }));
        refresh.setCycleCount(javafx.animation.Animation.INDEFINITE);
        relationshipDialog=dialog;
        dialog.setOnHidden(e->{delay.stop();refresh.stop();picker.ticket++;relationshipDialog=null;});
        if(!contact) refresh.play();
        dialog.show();
    }

    private void directoryPage(int pageNumber) {
        if (pageNumber<0 || data==null) return;
        directoryOffset=pageNumber;
        directoryPage=null;
        render();
    }

    private com.shale.ui.controller.CasesController grid;
    private javafx.scene.Parent gridRoot;

    private void closeGrid() {
        if(grid!=null) grid.disposeWorkspace();
        grid=null;
        gridRoot=null;
    }

    private void intake() {
        var session=active;
        try {
            if(dashboard==null) loadDashboard();
            var loader=new FXMLLoader(getClass().getResource("/fxml/new-intake.fxml"));
            var dialog=new Stage();
            dialog.initOwner(stage);
            dialog.initModality(javafx.stage.Modality.WINDOW_MODAL);
            dialog.setTitle("New Intake");
            var scene=new javafx.scene.Scene(loader.load());
            scene.getStylesheets().setAll(stage.getScene().getStylesheets());
            dialog.setScene(scene);
            com.shale.ui.controller.NewIntakeController editor=loader.getController();
            var bridge=new DirectoryClient(session,()->active==session && !closed,()->end(session),0,ignored->{});
            editor.initWorkspace(state,bridge.management(),dialog,id->{
                if(active==session && data!=null) navigate("Case "+id);
            },bridge.calendar().dates());
            dialog.show();
        } catch(Exception failed) { taskError(stage,"Intake unavailable."); }
    }

    private void navigate(String destination) {
        if (data == null) return;
        if("New Intake".equals(destination)){ intake(); return; }
        closeReporting();
        disposeConfiguration();
        closeGrid();
        navigation++;
        openDate=null;
        closeCalendar();
        disposeDirectoryView();
        directoryGeneration++;
        directoryOffset=0;
        directoryPage=null;
        directoryRoot=null;
        shell.dismissSearchPopup();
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
                try (var save = drain.saveStarted()) { operation.apply(session); }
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

    private void loadDashboard() throws IOException {
        if (dashboard != null) return;
        var session = active;
        state = new com.shale.ui.state.AppState();
        state.setUserId(data.context().employee());
        var owner=active;
        var dictionary=new com.shale.ui.component.spellcheck.UserDictionarySession(
                new DirectoryClient(owner,()->active==owner,()->end(owner),0,ignored->{})
                        .configuration().dictionary(),state);
        com.shale.ui.component.spellcheck.UserDictionarySession.configure(dictionary);
        worker.execute(dictionary::load);
        state.setShaleClientId(data.context().tenant());
        state.setUserEmail(data.session().profile().email());
        center = com.shale.ui.notification.NotificationCenterService.empty();
        var loader = new FXMLLoader(getClass().getResource("/fxml/my-shale.fxml"));
        var controller = new com.shale.ui.controller.MyShaleController();
        var actions = new com.shale.ui.controller.MyShaleController.DashboardActions() {
            private boolean current() { return active == session && dashboard == controller && data != null; }
            public void openCase(Integer id) { if (current()) navigate("Case " + id); }
            public void request(boolean created, boolean descending, boolean completed) {
                if (!current()) return;
                query = new ApiSession.BoardQuery(created, descending, completed);
                subscription.cancel(false);
                schedule(session, 0);
            }
            public String getString(String key, String fallback) {
                return data.context().preferences().getOrDefault(key, fallback);
            }
            public boolean getBoolean(String key, boolean fallback) {
                return Boolean.parseBoolean(getString(key, Boolean.toString(fallback)));
            }
            public void putString(String key, String value) {
                if (current()) preference(session, s -> s.save(key, value));
            }
            public void putBoolean(String key, boolean value) { putString(key, Boolean.toString(value)); }
            public void lane(long id, boolean pinned, boolean collapsed) {
                if (current()) preference(session, s -> s.lane(id, pinned, collapsed));
            }
            public void task(long id, Boolean complete) {
                if (current()) openTask(session, id, false, complete);
            }
            public void createTask() {
                if (!current()) return;
                var choices = data.dashboard().cases().stream().map(c -> c.summary()).toList();
                if (choices.isEmpty()) { taskError(stage, "No assigned case available."); return; }
                var labels = choices.stream().map(c -> c.caseName() + " (#" + c.caseId() + ")").toList();
                var picker = new javafx.scene.control.ChoiceDialog<String>(labels.get(0), labels);
                picker.initOwner(stage);
                picker.setTitle("New Task");
                picker.setHeaderText("Choose an assigned case");
                picker.showAndWait().ifPresent(name -> openTask(session, choices.get(labels.indexOf(name)).caseId(), true, null));
            }
            public void unavailable(String feature) {
                if (current()) new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION,
                        feature + " requires a business service unavailable in this API preview.").show();
            }
        };
        controller.initDashboard(state, actions, center, () -> navigate("Notifications"), id -> {
            if (active == session && data != null && id == data.context().employee()) navigate("Profile");
            else if(active==session && data!=null) employee(id);
        });
        loader.setControllerFactory(type -> {
            if (type != controller.getClass()) throw new IllegalStateException();
            return controller;
        });
        dashboardRoot = loader.load();
        dashboard = controller;
        bindDirectory();
        populateDashboard();
    }

    private void preference(ApiSession session, Change change) {
        worker.execute(() -> {
            try (var save = drain.saveStarted()) { change.apply(session); }
            catch (ApiSession.Ended ended) { Platform.runLater(() -> end(session)); }
            catch (Exception failed) {
                Platform.runLater(() -> {
                    if (active != session) return;
                    new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING,
                            "Preference could not be saved. Reloading your settings.").show();
                    query = null;
                    subscription.cancel(false);
                    gate(session, "Reloading settings...");
                    schedule(session, 0);
                });
            }
        });
    }

    private void populateDashboard() {
        state.setAdmin(data.context().identity().admin());
        state.setAttorney(data.context().identity().attorney());
        center.clearAll();
        for (var n : data.notices()) {
            center.pushNotification(new com.shale.ui.notification.AppNotification(Long.toString(n.id()),
                    com.shale.ui.notification.NotificationCategory.SYSTEM,
                    com.shale.ui.notification.NotificationSeverity.INFO, n.title(), n.body(),
                    java.time.Instant.parse(n.createdAt()), !n.read(), false,
                    com.shale.ui.notification.NotificationTargetScope.USER_SCOPED));
        }
        center.applyServerUnreadCount(data.session().unread());
        dashboard.acceptDashboard(data.dashboard());
    }

    private void manageRolePermissions(VBox box, ApiSession session, RolePermission update) {
        if (active != session || data == null || !data.context().identity().admin()) return;
        box.setDisable(true);
        long route = navigation;
        worker.execute(() -> {
            try {
                String feedback = "";
                if (update != null) {
                    try {
                        session.setOverviewPermission(update);
                        feedback = "Permission saved.";
                    } catch (ApiSession.Conflict conflict) {
                        feedback = "This role changed. Review the latest permissions before trying again.";
                    }
                }
                var settings = session.rolePermissions();
                String message = feedback;
                Platform.runLater(() -> {
                    if (active != session || route != navigation || data == null || !data.context().identity().admin()) return;
                    box.setDisable(false);
                    box.getChildren().setAll(com.shale.ui.controller.FirmWideRoleAdminPane.permissions(
                            settings, role -> manageRolePermissions(box, session, role)), new Label(message));
                });
            } catch (ApiSession.Ended ended) {
                Platform.runLater(() -> end(session));
            } catch (Exception error) {
                Platform.runLater(() -> {
                    if (active != session || route != navigation || data == null) return;
                    box.setDisable(false);
                    box.getChildren().setAll(new Label("Cannot confirm permissions. Check access and refresh."));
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
        if ("Reports".equals(page) || "Audit Log".equals(page)) {
            boolean historyPage = "Audit Log".equals(page);
            if (historyPage && !identity.admin()) {
                closeReporting();
                shell.workspacePage(page, "", new Label("Access unavailable."), true);
                return;
            }
            try {
                if (reportingRoot == null) {
                    if (dashboard == null) loadDashboard();
                    var loader = new FXMLLoader(getClass().getResource(historyPage
                            ? "/fxml/audit-log-viewer.fxml" : "/fxml/reports.fxml"));
                    javafx.scene.Parent root = loader.load();
                    reportingRoot = root;
                    var session = active;
                    var client = new DirectoryClient(session, () -> active == session && root == reportingRoot,
                            () -> end(session), 0, ignored -> {});
                    if (historyPage) {
                        audit = loader.getController();
                        audit.initWorkspace(state, client);
                    } else {
                        reports = loader.getController();
                        reports.initWorkspace(state, client);
                    }
                }
                shell.workspacePage(page, historyPage ? "Review PHI audit and entity activity for the current tenant."
                        : "Analyze case activity and status trends.", reportingRoot, true);
            } catch (IOException ex) {
                closeReporting();
                shell.workspacePage(page, "", new Label("View unavailable. Reopen to retry."), true);
            }
            return;
        }
        if (directory(subtitle)) return;
        if(page.startsWith("Employee ") || page.equals("Team")) {
            try {
                if(page.equals("Team") && teamRoot==null) {
                    if(dashboard==null) loadDashboard();
                    var loader=new FXMLLoader(getClass().getResource("/fxml/team.fxml"));
                    teamRoot=loader.load();
                    com.shale.ui.controller.TeamController view=loader.getController();
                    team=view;
                    var session=active;
                    var bridge=new DirectoryClient(session,()->session==active && team==view,()->end(session),0,ignored->{});
                    view.initWorkspace(state,bridge.employees(),id->{if(team==view)employee(id);});
                }
                shell.workspacePage("Team",subtitle,page.equals("Team")?teamRoot:
                        employeeSchedule(Integer.parseInt(page.substring(9))),true);
            } catch(IOException | RuntimeException failure) {
                closeCalendar();
                shell.workspacePage("Team","",new Label("Employee information unavailable."),true);
            }
            return;
        }
        if (page.startsWith("Case ")) {
            int id = Integer.parseInt(page.substring(5));
            if (dashboard == null) {
                try { loadDashboard(); }
                catch (IOException failed) { throw new IllegalStateException("Dashboard unavailable"); }
            }
            if (documents.size() >= 6 && !documents.containsKey(page))
                documents.remove(documents.keySet().iterator().next()).dispose();
            documents.computeIfAbsent(page, key -> new Document(active, id)).refresh();
            return;
        }
        switch (page) {
            case "Cases" -> {
                try {
                    if(grid==null) {
                        if(dashboard==null) loadDashboard();
                        var session=active;
                        var loader=new FXMLLoader(getClass().getResource("/fxml/cases.fxml"));
                        gridRoot=loader.load();
                        com.shale.ui.controller.CasesController view=loader.getController();
                        grid=view;
                        var bridge=new DirectoryClient(session,()->active==session && grid==view,
                                ()->end(session),0,ignored->{});
                        view.initWorkspace(state,bridge.management(),id->{
                            if(active==session && grid==view) navigate("Case "+id);
                        },id->openTask(session,id,true,null));
                    }
                    shell.workspacePage("Cases","Browse, search, and manage cases.",gridRoot,true);
                } catch(Exception failed) {
                    closeGrid();
                    shell.workspacePage("Cases","",new Label("Cases unavailable."),true);
                }
                return;
            }
            case "Calendar" -> {
                if(calendar==null) {
                    try {
                        if(dashboard==null) loadDashboard();
                        var session=active;
                        var loader=new FXMLLoader(getClass().getResource("/fxml/calendar.fxml"));
                        calendarRoot=loader.load();
                        com.shale.ui.controller.CalendarController view=loader.getController();
                        calendar=view;
                        var bridge=new DirectoryClient(session,
                                () -> session==active && calendar==view && "Calendar".equals(page),
                                () -> end(session),0,ignored -> {});
                        String key="calendar.layer.case_dates.visible";
                        view.initWorkspace(state,bridge.calendar(),id -> navigate("Case "+id),
                                id -> openTask(session,id,false,null),
                                Boolean.parseBoolean(settings.getOrDefault(key,"true")),
                                visible -> preference(session,s -> s.save(key,visible.toString())));
                    } catch(IOException | RuntimeException error) {
                        closeCalendar();
                        shell.workspacePage(page,"",new Label("Calendar unavailable. Reopen to retry."),true);
                        return;
                    }
                }
                shell.workspacePage(page,subtitle,calendarRoot,!history.isEmpty());
                if(calendarEvent!=null) {
                    long id=calendarEvent;
                    calendarEvent=null;
                    calendar.openCalendarEventFromNotification(id);
                }
                return;
            }
            case "My Shale" -> {
                try { loadDashboard(); }
                catch (IOException e) { throw new IllegalStateException("Dashboard could not be loaded.", e); }
                shell.workspacePage(page, subtitle, dashboardRoot, !history.isEmpty());
                return;
            }
            case "Profile" -> {
                box.getChildren().add(roleLabel);
                try { box.getChildren().add(employeeSchedule(context.employee())); }
                catch(IOException | RuntimeException failure) {
                    closeCalendar();
                    box.getChildren().add(new Label("Calendar unavailable."));
                }
                if (identity.organizationId() != null)
                    box.getChildren().add(new Label("Organization " + identity.organizationId()));
                box.getChildren().add(button("Unread notifications: " + data.session().unread(),
                        "unreadCount", () -> navigate("Notifications")));

            }
            case "Settings" -> {
                try { box.getChildren().add(configurationPanel()); }
                catch(IOException | RuntimeException error) {
                    disposeConfiguration();
                    box.getChildren().add(new Label("Configuration unavailable."));
                }
                if (identity.admin()) {
                    var row = new com.shale.ui.component.SettingsManagementRow();
                    var log = new com.shale.ui.component.SettingsManagementRow();
                    log.setTitle("Audit Log");
                    log.setDescription("Review PHI audit and entity activity for the current tenant.");
                    log.setActionText("Open");
                    log.getActionButton().setId("viewAuditLogButton");
                    log.setOnAction(event -> navigate("Audit Log"));
                    box.getChildren().add(log);
                    row.setTitle("Firm-wide roles");
                    row.setDescription("Manage which roles can edit the case overview.");
                    row.setActionText("Manage permissions");
                    row.getActionButton().setId("manageOverviewPermissions");
                    VBox permissions = new VBox(8);
                    var session = active;
                    row.setOnAction(event -> {
                        if (!permissions.isDisabled()) manageRolePermissions(permissions, session, null);
                    });
                    for(String label:java.util.List.of("Users","Firm-wide roles")) {
                        var manage=new com.shale.ui.component.SettingsManagementRow();
                        manage.setTitle(label);
                        manage.setActionText("Manage");
                        boolean users=label.equals("Users");
                        manage.getActionButton().setId(users?"manageUsers":"manageFirmRoles");
                        manage.setOnAction(e->{
                            var remote=new DirectoryClient(session,()->active==session && "Settings".equals(page),
                                    ()->end(session),0,ignored->{}).employees();
                            if(users)com.shale.ui.controller.UserManagementLauncher.authenticated(remote,worker)
                                    .open(stage,context.tenant(),context.employee(),ignored->{});
                            else new com.shale.ui.controller.FirmWideRoleManagementLauncher(remote.roles(),worker)
                                    .open(stage,context.tenant(),context.employee(),ignored->{});
                        });
                        box.getChildren().add(manage);
                    }
                    box.getChildren().addAll(row, permissions);
                    var dateTypes=new com.shale.ui.component.SettingsManagementRow();
                    dateTypes.setTitle("Case Date Types");
                    dateTypes.setActionText("Manage");
                    dateTypes.setOnAction(event -> {
                        var dates=new DirectoryClient(session,()->session==active && "Settings".equals(page),
                                () -> end(session),0,ignored -> {}).calendar().dates();
                        new com.shale.ui.controller.CaseDateTypeManagementLauncher(dates,worker,ignored -> {})
                                .open(stage,context.tenant(),context.employee(),ignored -> {});
                    });
                    box.getChildren().add(dateTypes);
                    var materialSettings = new DirectoryClient(session,() -> session == active && "Settings".equals(page),
                            () -> end(session),0,ignored -> {}).materials(0);
                    for (String title : java.util.List.of("Storage Locations","Request Definitions")) {
                        var management = new com.shale.ui.component.SettingsManagementRow();
                        management.setTitle(title);
                        management.setActionText("Manage");
                        management.setOnAction(event -> {
                            if(session!=active) return;
                            if(title.equals("Storage Locations")) {
                                var items=new com.shale.desktop.session.MaterialInventoryClient(session,
                                        () -> session == active && "Settings".equals(page),()->end(session));
                                new com.shale.ui.controller.MaterialLocationSettings(items,context.tenant(),context.employee()).open(stage);
                            } else new com.shale.ui.controller.RequestDefinitionManagementLauncher(materialSettings,worker)
                                    .open(stage,context.tenant(),context.employee(),ignored -> {});
                        });
                        box.getChildren().add(management);
                    }
                    var participantService = new DirectoryClient(session,
                            () -> session == active && "Settings".equals(page), () -> end(session),0,ignored -> {})
                            .participantService();
                    for (String title : java.util.List.of("Case Team Roles","Case Party Roles","Case Affiliations")) {
                        var setting = new com.shale.ui.component.SettingsManagementRow();
                        setting.setTitle(title);
                        setting.setActionText("Manage");
                        setting.setOnAction(event -> {
                            if (session != active) return;
                            if (title.equals("Case Team Roles"))
                                new com.shale.ui.controller.CaseTeamRoleManagementLauncher(participantService,worker)
                                        .open(stage,context.tenant(),context.employee(),ignored -> {});
                            else com.shale.ui.controller.PartyCatalogEditor.open(stage,participantService,
                                    context.tenant(),context.employee(),title.equals("Case Party Roles"),worker,()->{});
                        });
                        box.getChildren().add(setting);
                    }
                }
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
                    if ("CalendarEvent".equalsIgnoreCase(notice.entityType()) && notice.entityId()!=null)
                        row.getChildren().add(button("Open event","openEvent"+notice.id(),()->openCalendarEvent(notice.entityId())));
                    if ("Task".equalsIgnoreCase(notice.entityType()) && notice.entityId() != null && notice.entityId() > 0) {
                        var session = active;
                        row.getChildren().add(button("Open task", "openTask" + notice.id(),
                                () -> openTask(session, notice.entityId(), false, null)));
                    }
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

    private void openTask(ApiSession session, long id, boolean create, Boolean complete) {
        if (active != session || data == null || updating) return;
        var context = data.context();
        var dates = data.dashboard().dates();
        worker.execute(() -> {
            try {
                var loaded = session.task(id, create, null).editor();
                Platform.runLater(() -> {
                    if (active != session || data == null || updating || closed) return;
                    new Editor(session, id, create, loaded, context.employee()).open(complete, dates);
                });
            } catch (ApiSession.Ended e) {
                Platform.runLater(() -> end(session));
            } catch (Exception problem) {
                Platform.runLater(() -> {
                    if (active == session) taskError(stage, "Task unavailable. Check access and connection.");
                });
            }
        });
    }

    private static void taskError(javafx.stage.Window owner, String message) {
        var alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING, message);
        alert.initOwner(owner);
        alert.show();
    }

    private void dismissEditors() {
        for (var window : java.util.List.copyOf(javafx.stage.Window.getWindows())) {
            if (window instanceof javafx.stage.Stage child && child.getOwner() == stage) child.hide();
        }
    }

    private final class Editor {
        private final ApiSession session;
        private final long id;
        private final boolean creating;
        private final int employee;
        private volatile TaskEditor view;
        private Command pending;

        Editor(ApiSession session, long id, boolean creating, TaskEditor view, int employee) {
            this.session = session;
            this.id = id;
            this.creating = creating;
            this.view = view;
            this.employee = employee;
        }

        private java.util.List<AssignedTeamMember> members() {
            return view.assigned().stream().map(x -> new AssignedTeamMember(x.userId(), x.displayName(), x.color())).toList();
        }

        private java.util.List<TaskNoteEntry> notes() {
            return view.notes().stream().map(n -> new TaskNoteEntry(n.id(), n.userId(), n.userDisplayName(),
                    n.body(), n.createdAt(), n.updatedAt(), n.userId() == employee)).toList();
        }

        private Command command(Operation op, Integer member, Long note, String body) {
            return new Command(null, op, view.revision(), null, null, null, null, null, false, null, member, note, body);
        }

        private boolean sameFields(com.shale.core.dto.TaskDetailDto a, com.shale.core.dto.TaskDetailDto b) {
            return java.util.Objects.equals(a.title(), b.title()) && java.util.Objects.equals(a.description(), b.description())
                    && java.util.Objects.equals(a.dueAt(), b.dueAt()) && java.util.Objects.equals(a.statusId(), b.statusId())
                    && java.util.Objects.equals(a.priorityId(), b.priorityId())
                    && java.util.Objects.equals(a.completedAt(), b.completedAt());
        }

        private synchronized void apply(Command draft) {
            if (session != active || closed || updating) throw new IllegalStateException("Session ended.");
            if (pending == null) pending = new Command(java.util.UUID.randomUUID(), draft.operation(),
                    draft.revision(), draft.title(), draft.description(), draft.dueAt(), draft.priorityId(),
                    draft.statusId(), draft.completed(), draft.assignees(), draft.member(), draft.noteId(), draft.body());
            if (!new Command(pending.requestId(), draft.operation(), draft.revision(), draft.title(), draft.description(),
                    draft.dueAt(), draft.priorityId(), draft.statusId(), draft.completed(), draft.assignees(),
                    draft.member(), draft.noteId(), draft.body()).equals(pending))
                throw new IllegalStateException("An earlier save is unconfirmed. Retry it or reopen the task.");
            try (var ignored = drain.saveStarted()) {
                var result = session.task(id, creating, pending);
                if (active != session || closed) throw new ApiSession.Ended();
                pending = null;
                // Never advance the save revision under a draft if somebody edited its core fields
                // while a note or assignment response was lost.
                boolean changed = !creating && result.editor() != null
                        && switch (draft.operation()) {
                            case ASSIGN, REMOVE, NOTE, EDIT_NOTE -> !sameFields(view.detail(), result.editor().detail());
                            default -> false;
                        };
                if (!changed) view = result.editor();
                Platform.runLater(() -> {
                    if (active != session || updating || closed) return;
                    subscription.cancel(false);
                    if (view == null) dismissEditors();
                    if(employeeCalendar!=null) employeeCalendar.refreshWorkspaceTasks();
                    schedule(session, 0);
                });
                if (changed) throw new ApiSession.Conflict();
            } catch (ApiSession.Ended e) {
                Platform.runLater(() -> end(session));
                throw new IllegalStateException("Session ended.");
            } catch (ApiSession.RejectedTask e) {
                pending = null;
                throw new IllegalStateException("Change rejected. Check the task, assignees and required fields.");
            } catch (ApiSession.Conflict e) {
                throw new IllegalStateException("This task changed or the request already succeeded. Reopen to verify.");
            } catch (Exception e) {
                throw new IllegalStateException("Save unconfirmed. Check your connection and retry the same change.");
            }
        }

        private void save(javafx.stage.Stage dialog, Command draft) {
            if (dialog != null) dialog.getScene().getRoot().setDisable(true);
            worker.execute(() -> {
                try {
                    apply(draft);
                    if (dialog != null) Platform.runLater(dialog::hide);
                } catch (IllegalStateException failure) {
                    Platform.runLater(() -> {
                        if (active != session || closed) return;
                        if (dialog != null) dialog.getScene().getRoot().setDisable(false);
                        taskError(dialog == null ? stage : dialog, failure.getMessage());
                    });
                }
            });
        }

        void open(Boolean complete, java.util.Map<Long, java.util.List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> dates) {
            if (creating) {
                NewTaskDialog.showAndWait(stage, view.priorities(), view.choices(), view.policy(),
                        (dialog, x) -> save(dialog, new Command(null, Operation.CREATE, null, x.title(),
                                x.description(), x.dueAt(), x.priorityId(), null, false, x.assignedUserIds(), null, null, null)));
                return;
            }
            if (complete != null) {
                save(null, command(complete ? Operation.COMPLETE : Operation.REOPEN, null, null, null));
                return;
            }
            var x = view.detail();
            var model = new TaskDetailModel(id, x.caseId(), x.caseName(), x.caseResponsibleAttorney(),
                    x.caseResponsibleAttorneyColor(), x.caseNonEngagementLetterSent(), x.casePrimaryStatusName(),
                    x.casePrimaryStatusColor(), x.casePracticeAreaColor(),
                    com.shale.ui.component.factory.CaseCardFactory.toPresentationDates(
                            dates.getOrDefault(x.caseId(), java.util.List.of())),
                    x.title(), x.description(), x.dueAt(), x.statusId(), x.priorityId(), x.createdByDisplayName(),
                    members(), java.util.List.of(), notes(), x.completedAt() != null);
            TaskDetailDialog.showAndWait("MY_TASKS", System.nanoTime(), stage, model, view.statuses(), view.priorities(),
                    ignored -> new CoreTaskHydration(view.detail(), view.statuses(), view.priorities()),
                    ignored -> view.choices(), ignored -> members(),
                    ignored -> view.history().stream().map(h -> new TaskActivityEntry(h.title(), h.body(),
                            h.actorDisplayName(), h.occurredAt())).toList(), ignored -> notes(),
                    new AssignmentEditor() {
                        public java.util.List<AssignedTeamMember> addAndReload(int member) {
                            apply(command(Operation.ASSIGN, member, null, null));
                            return members();
                        }
                        public java.util.List<AssignedTeamMember> removeAndReload(int member) {
                            apply(command(Operation.REMOVE, member, null, null));
                            return view == null ? java.util.List.of() : members();
                        }
                    }, new NotesEditor() {
                        public java.util.List<TaskNoteEntry> addAndReload(String body) {
                            apply(command(Operation.NOTE, null, null, body));
                            return notes();
                        }
                        public java.util.List<TaskNoteEntry> editAndReload(long note, String body) {
                            apply(command(Operation.EDIT_NOTE, null, note, body));
                            return notes();
                        }
                    }, member -> {
                        if (member == employee) navigate("Profile");
                        else employee(member);
                    }, caseId -> { if (active == session && data != null) navigate("Case " + caseId); }, view.policy(),
                    (dialog, result) -> {
                        var p = result.payload();
                        save(dialog, result.action() == TaskDetailAction.DELETE ? command(Operation.DELETE, null, null, null)
                                : new Command(null, Operation.SAVE, view.revision(), p.title(), p.description(),
                                p.dueAt(), p.priorityId(), p.statusId(), p.completed(), null, null, null, null));
                    });
        }
    }

    private void end(ApiSession session) {
        if (active != session) return;
        stopLifecycle();
        clearDirectory();
        disposeCases();
        active = null;
        dismissEditors();
        data = null;
        dashboard = null;
        dashboardRoot = null;
        center = null;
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
        clearDirectory();
        stopLifecycle();
        if (login != null) login.dispose();
        if (subscription != null) subscription.cancel(false);
        var session = active;
        active = null;
        if (session != null) worker.execute(session::close);
        worker.shutdown();
    }
}
