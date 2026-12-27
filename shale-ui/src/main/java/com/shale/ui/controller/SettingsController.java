package com.shale.ui.controller;

import static com.shale.core.service.ContactServicePort.*;

import com.shale.core.dto.EffectiveCaseDateTypeDto;
import com.shale.core.dto.CaseDateSemanticRoleMappingDto;
import com.shale.core.dto.MaterialTypeDto;
import com.shale.core.dto.RequestMethodDto;
import com.shale.core.dto.RequestStatusDto;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.MaterialRequestServicePort;
import com.shale.core.service.ContactServicePort;
import com.shale.core.service.OrganizationServicePort;
import com.shale.core.service.TaskPolicyConfigurationServicePort;
import com.shale.core.model.TaskDueDatePolicy;
import com.shale.data.dao.UserDao;
import com.shale.data.service.adapter.UserServiceAdapter;
import com.shale.ui.component.dialog.AppDialogs;
import com.shale.ui.component.spellcheck.UserDictionarySession;
import com.shale.ui.component.SettingsManagementRow;
import com.shale.ui.notification.NotificationPreferenceKey;
import com.shale.ui.notification.NotificationPreferences;
import com.shale.ui.notification.NotificationPreferencesService;
import com.shale.ui.services.UiRuntimeBridge;
import com.shale.ui.state.AppState;
import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ControlStyles;
import com.shale.ui.util.ControlAvailability;
import com.shale.ui.util.ExternalBrowserHelper;
import com.shale.ui.theme.AppearancePreferenceService;
import com.shale.ui.theme.Theme;
import com.shale.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.RadioButton;
import javafx.scene.Node;
import javafx.stage.Window;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SettingsController {
	private static final String AI_CONNECTIONS_URL = "https://app.myshale.com/settings#connected-apps";
	private final ExternalBrowserHelper browser;

	public SettingsController() {
		this(new ExternalBrowserHelper());
	}

	SettingsController(ExternalBrowserHelper browser) {
		this.browser = browser;
	}
	private static final Logger LOG = LoggerFactory.getLogger(SettingsController.class);
	@FXML
	private CheckBox taskAssignedToMeCheck;
	@FXML
	private CheckBox taskOverdueCheck;
	@FXML
	private CheckBox taskDueTodayCheck;
	@FXML
	private CheckBox taskDueTomorrowCheck;
	@FXML
	private CheckBox appUpdatesCheck;
	@FXML
	private CheckBox connectivityCheck;
	@FXML
	private CheckBox taskOverdueBannerCheck;
	@FXML
	private CheckBox taskDueTodayBannerCheck;
	@FXML
	private CheckBox appUpdatesBannerCheck;
	@FXML
	private CheckBox connectivityBannerCheck;
	@FXML
	private Label notificationSettingsStatusLabel;
	@FXML
	private Button applyNotificationPreferencesButton;
	@FXML
	private Button resetNotificationPreferencesButton;
	@FXML
	private Button viewAuditLogButton;
	@FXML
	private SettingsManagementRow auditLogRow;
	@FXML
	private SettingsManagementRow caseStatusesRow;
	private Button manageCaseStatusesButton;
	@FXML
	private SettingsManagementRow practiceAreasRow;
	private Button managePracticeAreasButton;
	@FXML
	private SettingsManagementRow linkTypesRow;
	private Button manageLinkTypesButton;
	@FXML
	private SettingsManagementRow caseDatesRow;
	@FXML private SettingsManagementRow caseDateMappingsRow;
	@FXML private VBox caseDateRoleMappingsContent;
	private Button manageCaseDateTypesButton;
	@FXML
	private VBox caseDateRoleMappingsContainer;
	@FXML
	private Label caseDateMappingStatusLabel;
	@FXML
	private SettingsManagementRow requestFieldsRow;
    @FXML private SettingsManagementRow storageLocationsRow;
    private Button storageLocationsButton;
	private Button manageRequestFieldsButton;
	@FXML
	private SettingsManagementRow contactClassificationsRow;
	@FXML private SettingsManagementRow caseTeamRolesRow;
    @FXML private SettingsManagementRow partyRolesRow;
    @FXML private SettingsManagementRow affiliationsRow;
    private Button managePartyRoles,manageAffiliations;
	private Button manageCaseTeamRolesButton;
	private Button manageContactClassificationsButton;
	@FXML private SettingsManagementRow organizationTypesRow;
	private Button manageOrganizationTypesButton;
	@FXML private SettingsManagementRow customDictionaryRow;
	private Button manageCustomDictionaryButton;
	@FXML private SettingsManagementRow notificationPreferencesRow;
	@FXML private VBox notificationPreferencesContent;
	@FXML private SettingsManagementRow appearanceRow;
	@FXML private SettingsManagementRow devicesSessionsRow;
	@FXML private VBox devicesSessionsContent;
	@FXML private SettingsManagementRow aiConnectionsRow;
	@FXML private Label aiConnectionsStatusLabel;
	private DevicesSessionsPane devicesSessionsPane;
	@FXML private VBox appearanceContent;
	@FXML private ToggleButton lightThemeButton, darkThemeButton;
	@FXML private Label appearanceStatusLabel;
	@FXML private SettingsManagementRow userManagementRow;
	@FXML private SettingsManagementRow adminSessionsRow;
	@FXML private SettingsManagementRow automaticUpdatesRow;
	@FXML private VBox automaticUpdatesContent;
	@FXML private CheckBox automaticUpdatesCheck;
	@FXML private Label automaticUpdatesStatusLabel;
	@FXML private SettingsManagementRow firmWideRolesRow;
	@FXML private SettingsManagementRow taskPolicyRow;
	@FXML private VBox taskPolicyContent;
	@FXML private RadioButton taskPolicyOptional, taskPolicyWarn, taskPolicyRequired;
	@FXML private Button saveTaskPolicyButton;
	@FXML private Label taskPolicyStatusLabel;
	private Button manageFirmWideRolesButton;
	@FXML private VBox personalGroup, caseConfigurationGroup, requestConfigurationGroup,
			contactOrganizationConfigurationGroup, administrationGroup;

	private NotificationPreferencesService notificationPreferencesService;
	private AppearancePreferenceService appearancePreferenceService;
	private Theme confirmedAppearance = Theme.LIGHT;
	private boolean restoringAppearance;
	private int appearanceSaveGeneration;
	private Integer appearanceUserId, appearanceTenantId;
	private boolean appearanceThemeListenerInstalled;
	private final ChangeListener<Theme> appearanceThemeListener = (observable, previous, current) ->
			selectAppearance(current == null ? Theme.LIGHT : current);
	private AppState appState;
	private CaseServicePort caseService;
	private MaterialRequestServicePort materialRequestService;
	private ContactServicePort contactService;
	private OrganizationServicePort organizationService;
	private TaskPolicyConfigurationServicePort taskPolicyService;
	private TaskPolicyConfigurationServicePort.TaskPolicyConfiguration loadedTaskPolicy;
	private boolean taskPolicyLoading;
	private UserDao userDao;
	private Runnable onOpenAuditLog;
	private boolean fxmlReady;
	private UiRuntimeBridge runtimeBridge;
	private int caseDateMappingLoadGeneration;

	private final ExecutorService settingsLoadExecutor = Executors.newFixedThreadPool(4, runnable ->
	{
		Thread thread = new Thread(runnable, "settings-section-loader");
		thread.setDaemon(true);
		return thread;
	});
	private final ExecutorService appearanceSaveExecutor = Executors.newSingleThreadExecutor(runnable ->
	{
		Thread thread = new Thread(runnable, "appearance-preference-saver");
		thread.setDaemon(true);
		return thread;
	});

	@FXML
	private void initialize() {
		fxmlReady = true;
		bindDirectoryRows();
		configureSettingsSemanticButtons();
		configureContactClassifications();
		configureOrganizationTypes();
		configureCaseTeamRoles();
		configureCustomDictionary();
		updateAdminControlsVisibility();
		if (notificationPreferencesService != null) {
			loadFromPreferences();
		}
		if (appearancePreferenceService != null) configureAppearance();
	}

    private com.shale.data.dao.ConfigurationWorkspace configuration;
    private com.shale.data.dao.ConfigurationWorkspace.Notifications saved;
    private boolean disposed;

    public VBox workspaceConfiguration(AppState state, com.shale.data.dao.ConfigurationWorkspace remote,
                                       CaseServicePort dates) {
        appState=state;
        configuration=remote;
        caseService=dates;
        contactService=remote.classifications();
        organizationService=remote.types();
        setTaskPolicyService(remote.policy());
        configureCustomDictionary();
        configureContactClassifications();
        configureOrganizationTypes();
        updateAdminControlsVisibility();
        VBox panel=new VBox(8);
        panel.getChildren().addAll(customDictionaryRow,notificationPreferencesRow,notificationPreferencesContent);
        if(isAdminUser()){
            panel.getChildren().addAll(contactClassificationsRow,organizationTypesRow,caseStatusesRow,
                    practiceAreasRow,linkTypesRow,caseDateMappingsRow,caseDateRoleMappingsContent,taskPolicyRow,taskPolicyContent);
        }
        loadNotificationSettings();
        return panel;
    }

    private AdminSessionsPane sessionsPane;
    private com.shale.data.dao.EmployeeWorkspace sessionDirectory;

    public void attachSessions(VBox panel, UiRuntimeBridge bridge, com.shale.data.dao.EmployeeWorkspace directory) {
        runtimeBridge = bridge;
        sessionDirectory = directory;
        updateAdminControlsVisibility();
        devicesSessionsRow.getActionButton().setId("mySessions");
        bind(adminSessionsRow, this::openWorkspaceSessions).setId("manageSessions");
        automaticUpdatesRow.getActionButton().setId("automaticUpdates");
        panel.getChildren().addAll(devicesSessionsRow, devicesSessionsContent, automaticUpdatesRow, automaticUpdatesContent);
        if (hasAdminContext()) panel.getChildren().add(adminSessionsRow);
    }

    public void disposeConfiguration(){
        if (devicesSessionsPane != null) devicesSessionsPane.close();
        if (sessionsPane != null) {
            var pane = sessionsPane;
            pane.dispose();
            if (pane.getScene() != null && pane.getScene().getWindow() != null)
                pane.getScene().getWindow().hide();
            sessionsPane = null;
        }
        disposed=true;
        settingsLoadExecutor.shutdownNow();
        appearanceSaveExecutor.shutdownNow();
    }

    private void saveNotificationSettings(){
        if(saved==null)return;
        var changes=new java.util.TreeMap<String,Boolean>();
        selectedValues().forEach((key,value)->changes.put(key.name(),value));
        var command=new com.shale.data.dao.ConfigurationWorkspace.Notifications(changes,saved.version());
        updateNotifications(command);
    }

    private void loadNotificationSettings(){updateNotifications(null);}

    private void updateNotifications(com.shale.data.dao.ConfigurationWorkspace.Notifications command){
        applyNotificationPreferencesButton.setDisable(true);
        resetNotificationPreferencesButton.setDisable(true);
        notificationSettingsStatusLabel.setText(command==null?"Loading…":"Saving…");
        settingsLoadExecutor.execute(()->{
            try{
                var result=command==null?configuration.notifications():configuration.save(command);
                Platform.runLater(()->{
                    if(disposed)return;
                    saved=result;
                    var prefs=NotificationPreferences.defaults();
                    for(var entry:result.values().entrySet())
                        prefs=prefs.withEnabled(NotificationPreferenceKey.valueOf(entry.getKey()),entry.getValue());
                    showNotificationPreferences(prefs);
                    notificationSettingsStatusLabel.setText(command==null?"":"Notification settings applied.");
                    applyNotificationPreferencesButton.setDisable(false);
                    resetNotificationPreferencesButton.setDisable(false);
                });
            }catch(RuntimeException unavailable){
                Platform.runLater(()->{
                    if(disposed)return;
                    notificationSettingsStatusLabel.setText("Settings unavailable or changed. Reset to reload.");
                    applyNotificationPreferencesButton.setDisable(saved==null);
                    resetNotificationPreferencesButton.setDisable(false);
                });
            }
        });
    }

    private void bindDirectoryRows() {
		manageCustomDictionaryButton = bind(customDictionaryRow, this::onManageCustomDictionary);
		manageCaseStatusesButton = bind(caseStatusesRow, this::onManageCaseStatuses);
		managePracticeAreasButton = bind(practiceAreasRow, this::onManagePracticeAreas);
		manageLinkTypesButton = bind(linkTypesRow, this::onManageLinkTypes);
		manageCaseTeamRolesButton = bind(caseTeamRolesRow, this::onManageCaseTeamRoles);
        managePartyRoles=bind(partyRolesRow,e->manageParties(e,true));
        manageAffiliations=bind(affiliationsRow,e->manageParties(e,false));
		manageCaseDateTypesButton = bind(caseDatesRow, this::onManageCaseDateTypes);
		storageLocationsButton = bind(storageLocationsRow, this::onStorageLocations);
        manageRequestFieldsButton = bind(requestFieldsRow, this::onManageRequestFields);
		manageContactClassificationsButton = bind(contactClassificationsRow, this::onManageContactClassifications);
		manageOrganizationTypesButton = bind(organizationTypesRow, this::onManageOrganizationTypes);
		viewAuditLogButton = bind(auditLogRow, this::onViewAuditLog);
		bind(notificationPreferencesRow, event -> toggleInline(notificationPreferencesContent, notificationPreferencesRow, false));
		bind(appearanceRow, event -> toggleInline(appearanceContent, appearanceRow, false));
		bind(devicesSessionsRow, event -> toggleDevicesSessions());
		bind(aiConnectionsRow, event -> openAiConnections());
		bind(userManagementRow, this::onManageUsers);
		bind(adminSessionsRow, this::onManageAdminSessions);
		bind(taskPolicyRow, event -> toggleTaskPolicy());
		bind(automaticUpdatesRow, event -> toggleAutomaticUpdates());
		manageFirmWideRolesButton = bind(firmWideRolesRow, this::onManageFirmWideRoles);
		bind(caseDateMappingsRow, event -> {
			boolean opening = !caseDateRoleMappingsContent.isManaged();
			toggleInline(caseDateRoleMappingsContent, caseDateMappingsRow, false);
			if (opening) loadCaseDateRoleMappingsAsync(null);
		});
	}

	private void openAiConnections() {
		setVisibleManaged(aiConnectionsStatusLabel, false);
		try {
			browser.openHttpOrHttps(AI_CONNECTIONS_URL);
		} catch (IllegalStateException failure) {
			aiConnectionsStatusLabel.setText("Shale could not open your browser. Open Shale Web manually and choose Settings → Connected apps.");
			setVisibleManaged(aiConnectionsStatusLabel, true);
		}
	}

	public void setTaskPolicyService(TaskPolicyConfigurationServicePort service) {
		this.taskPolicyService=Objects.requireNonNull(service,"taskPolicyService");
		if(fxmlReady) updateTaskPolicySaveState();
	}

	private void toggleTaskPolicy(){boolean opening=!taskPolicyContent.isManaged();toggleInline(taskPolicyContent,taskPolicyRow,false);if(opening)loadTaskPolicy();}
	private void loadTaskPolicy(){
		if(!isAdminUser()||taskPolicyService==null){taskPolicyStatusLabel.setText("Task policy is available to administrators.");return;}
		taskPolicyLoading=true;taskPolicyStatusLabel.setText("Loading task policy…");updateTaskPolicySaveState();
		int tenant=requireTenantId(),actor=requireActorUserId();
		settingsLoadExecutor.submit(()->{try{var value=taskPolicyService.load(tenant,actor);Platform.runLater(()->{loadedTaskPolicy=value;selectTaskPolicy(value.dueDatePolicy());taskPolicyLoading=false;taskPolicyStatusLabel.setText("");updateTaskPolicySaveState();});}catch(Exception failure){LOG.warn("Task policy could not be loaded",failure);Platform.runLater(()->{taskPolicyLoading=false;taskPolicyStatusLabel.setText("Task due-date policy could not be loaded. Try again.");updateTaskPolicySaveState();});}});
	}
	@FXML private void onTaskPolicySelectionChanged(ActionEvent event){updateTaskPolicySaveState();}
	@FXML private void onSaveTaskPolicy(ActionEvent event){
		TaskDueDatePolicy selected=selectedTaskPolicy();if(taskPolicyLoading||loadedTaskPolicy==null||selected==null||selected==loadedTaskPolicy.dueDatePolicy()||!isAdminUser())return;
		taskPolicyLoading=true;taskPolicyStatusLabel.setText("Saving task policy…");updateTaskPolicySaveState();
		var command=new TaskPolicyConfigurationServicePort.UpdateTaskPolicyCommand(requireTenantId(),requireActorUserId(),loadedTaskPolicy.id(),selected,loadedTaskPolicy.rowVer());
		settingsLoadExecutor.submit(()->{try{var value=taskPolicyService.update(command);Platform.runLater(()->{loadedTaskPolicy=value;selectTaskPolicy(value.dueDatePolicy());taskPolicyLoading=false;taskPolicyStatusLabel.setText("Task due-date policy saved for the firm.");updateTaskPolicySaveState();});}catch(Exception failure){LOG.warn("Task policy could not be saved",failure);Platform.runLater(()->{taskPolicyLoading=false;taskPolicyStatusLabel.setText(failure instanceof IllegalStateException?"The task policy changed. Reload this section and try again.":"Task due-date policy could not be saved.");updateTaskPolicySaveState();});}});
	}
	private void updateTaskPolicySaveState(){if(saveTaskPolicyButton!=null)saveTaskPolicyButton.setDisable(taskPolicyLoading||!isAdminUser()||taskPolicyService==null||loadedTaskPolicy==null||selectedTaskPolicy()==null||selectedTaskPolicy()==loadedTaskPolicy.dueDatePolicy());}
	private TaskDueDatePolicy selectedTaskPolicy(){if(taskPolicyOptional!=null&&taskPolicyOptional.isSelected())return TaskDueDatePolicy.OPTIONAL;if(taskPolicyRequired!=null&&taskPolicyRequired.isSelected())return TaskDueDatePolicy.REQUIRED;if(taskPolicyWarn!=null&&taskPolicyWarn.isSelected())return TaskDueDatePolicy.WARN;return null;}
	private void selectTaskPolicy(TaskDueDatePolicy policy){TaskDueDatePolicy p=policy==null?TaskDueDatePolicy.WARN:policy;taskPolicyOptional.setSelected(p==TaskDueDatePolicy.OPTIONAL);taskPolicyWarn.setSelected(p==TaskDueDatePolicy.WARN);taskPolicyRequired.setSelected(p==TaskDueDatePolicy.REQUIRED);}

	private void toggleAutomaticUpdates() {
		boolean opening = !automaticUpdatesContent.isManaged();
		toggleInline(automaticUpdatesContent, automaticUpdatesRow, false);
		if (opening) loadAutomaticUpdates();
	}

	private void loadAutomaticUpdates() {
		var capability = runtimeBridge == null ? Optional.<UiRuntimeBridge.WorkstationAutomaticUpdates>empty()
				: runtimeBridge.workstationAutomaticUpdates();
		if (capability.isEmpty()) {
			automaticUpdatesCheck.setDisable(true);
			automaticUpdatesStatusLabel.setText("Workstation preference storage is unavailable. Automatic updates are not permitted.");
			return;
		}
		var preference = capability.get().read();
		automaticUpdatesCheck.setSelected(preference.unattendedExecutionPermitted());
		automaticUpdatesCheck.setDisable(false);
		automaticUpdatesStatusLabel.setText(switch (preference.status()) {
			case ENABLED -> "Enabled — eligible updates are evaluated overnight while Shale is left running and idle.";
			case DISABLED -> "Unattended automatic updates are disabled on this workstation.";
			case MISSING -> "Not configured; unattended automatic updates default to disabled.";
			case CORRUPT -> "The saved preference is corrupt. Automatic updates are not permitted; choose a preference to reset it.";
			case UNAVAILABLE -> "Preference storage is unavailable. Automatic updates are not permitted.";
		});
	}

	@FXML private void onAutomaticUpdatesChanged(ActionEvent event) {
		boolean requested = automaticUpdatesCheck.isSelected();
		var capability = runtimeBridge == null ? Optional.<UiRuntimeBridge.WorkstationAutomaticUpdates>empty()
				: runtimeBridge.workstationAutomaticUpdates();
		if (capability.isEmpty()) { loadAutomaticUpdates(); return; }
		var result = capability.get().change(requested);
		if (result != UiRuntimeBridge.WorkstationAutomaticUpdates.ChangeResult.SAVED) {
			loadAutomaticUpdates();
			automaticUpdatesStatusLabel.setText("The preference could not be saved. The prior workstation setting remains authoritative.");
			return;
		}
		loadAutomaticUpdates();
	}

	private void toggleDevicesSessions() {
		boolean opening=!devicesSessionsContent.isManaged();
		if(opening&&devicesSessionsPane==null){devicesSessionsPane=new DevicesSessionsPane(runtimeBridge,appState,settingsLoadExecutor);devicesSessionsContent.getChildren().setAll(devicesSessionsPane);}
		toggleInline(devicesSessionsContent,devicesSessionsRow,false);
		if(devicesSessionsPane!=null){if(opening)devicesSessionsPane.open();else devicesSessionsPane.close();}
	}

	@FXML
	private void onAppearanceSelected(ActionEvent event) {
		if (restoringAppearance || appearancePreferenceService == null) return;
		Theme selected = event != null && event.getSource() == darkThemeButton ? Theme.DARK : Theme.LIGHT;
		if (selected == ThemeManager.application().getActiveTheme()) {
			selectAppearance(selected);
			return;
		}
		ThemeManager.application().setActiveTheme(selected);
		selectAppearance(selected);
		appearanceStatusLabel.setText("Saving appearance…");
		int generation = ++appearanceSaveGeneration;
		appearancePreferenceService.saveForCurrentUser(selected, appearanceSaveExecutor).whenComplete((ignored, failure) ->
				Platform.runLater(() -> finishAppearanceSave(generation, selected, failure)));
	}

	private void finishAppearanceSave(int generation, Theme selected, Throwable failure) {
		if (generation != appearanceSaveGeneration) return;
		if (appState == null || !Objects.equals(appearanceUserId, appState.getUserId())
				|| !Objects.equals(appearanceTenantId, appState.getShaleClientId())) return;
		if (failure == null) {
			confirmedAppearance = selected;
			appearanceStatusLabel.setText("Appearance saved.");
			return;
		}
		LOG.warn("Appearance preference could not be saved; restoring the confirmed theme.");
		restoringAppearance = true;
		try {
			ThemeManager.application().setActiveTheme(confirmedAppearance);
			selectAppearance(confirmedAppearance);
			appearanceStatusLabel.setText("Appearance could not be saved. Your previous theme was restored.");
		} finally {
			restoringAppearance = false;
		}
	}

	private void configureAppearance() {
		appearanceUserId = appState == null ? null : appState.getUserId();
		appearanceTenantId = appState == null ? null : appState.getShaleClientId();
		confirmedAppearance = ThemeManager.application().getActiveTheme();
		selectAppearance(confirmedAppearance);
		if (!appearanceThemeListenerInstalled) {
			appearanceThemeListenerInstalled = true;
			ThemeManager.application().activeThemeProperty().addListener(new WeakChangeListener<>(appearanceThemeListener));
		}
	}

	private void selectAppearance(Theme theme) {
		if (lightThemeButton != null) lightThemeButton.setSelected(theme != Theme.DARK);
		if (darkThemeButton != null) darkThemeButton.setSelected(theme == Theme.DARK);
	}

	private static Button bind(SettingsManagementRow row, javafx.event.EventHandler<ActionEvent> handler) {
		row.setOnAction(handler);
		return row.getActionButton();
	}

	private void toggleInline(VBox content, SettingsManagementRow row, boolean ignored) {
		boolean show = !content.isManaged();
		setVisibleManaged(content, show);
		row.setExpanded(show);
		row.setActionText(show ? "Close" : "Open");
	}

	private void configureCustomDictionary() {
		if (manageCustomDictionaryButton == null) return;
		boolean available = appState != null && appState.getShaleClientId() != null
				&& appState.getShaleClientId() > 0 && appState.getUserId() != null && appState.getUserId() > 0;
		ControlAvailability.apply(manageCustomDictionaryButton, customDictionaryRow, available, this::onManageCustomDictionary);
	}

	@FXML private void onManageCustomDictionary(ActionEvent event) {
		if (appState == null || appState.getShaleClientId() == null || appState.getShaleClientId() <= 0
				|| appState.getUserId() == null || appState.getUserId() <= 0) return;
		new CustomDictionaryManagementLauncher(UserDictionarySession.current(), settingsLoadExecutor)
				.open(settingsWindow(event), result -> { });
	}

	private void configureSettingsSemanticButtons() {
		ControlStyles.apply(applyNotificationPreferencesButton, ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD);
		ControlStyles.apply(resetNotificationPreferencesButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		ControlStyles.apply(viewAuditLogButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		ControlStyles.apply(saveTaskPolicyButton, ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD);
		if (manageCaseDateTypesButton != null) ControlStyles.apply(manageCaseDateTypesButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		if (manageCaseStatusesButton != null) ControlStyles.apply(manageCaseStatusesButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		if (manageLinkTypesButton != null) ControlStyles.apply(manageLinkTypesButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		if (managePracticeAreasButton != null) ControlStyles.apply(managePracticeAreasButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		if (manageRequestFieldsButton != null) ControlStyles.apply(manageRequestFieldsButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		if (manageContactClassificationsButton != null) ControlStyles.apply(manageContactClassificationsButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		if (manageCustomDictionaryButton != null) ControlStyles.apply(manageCustomDictionaryButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
	}

	public void init(NotificationPreferencesService notificationPreferencesService, AppState appState, Runnable onOpenAuditLog, CaseServicePort caseService,
			MaterialRequestServicePort materialRequestService, ContactServicePort contactService, UserDao userDao, UiRuntimeBridge runtimeBridge) {
		this.notificationPreferencesService = Objects.requireNonNull(notificationPreferencesService, "notificationPreferencesService");
		this.appState = Objects.requireNonNull(appState, "appState");
		this.onOpenAuditLog = Objects.requireNonNull(onOpenAuditLog, "onOpenAuditLog");
		this.runtimeBridge = runtimeBridge;
		this.caseService = Objects.requireNonNull(caseService, "caseService");
		this.materialRequestService = Objects.requireNonNull(materialRequestService, "materialRequestService");
		this.contactService = Objects.requireNonNull(contactService, "contactService");
		this.userDao = Objects.requireNonNull(userDao, "userDao");
		if (fxmlReady) {
			configureCustomDictionary();
			configureContactClassifications();
			configureCaseTeamRoles();
			loadFromPreferences();
			updateAdminControlsVisibility();
		}
	}

	public void init(NotificationPreferencesService notificationPreferencesService,
			AppearancePreferenceService appearancePreferenceService, AppState appState, Runnable onOpenAuditLog,
			CaseServicePort caseService, MaterialRequestServicePort materialRequestService,
			ContactServicePort contactService, OrganizationServicePort organizationService,
			UserDao userDao, UiRuntimeBridge runtimeBridge) {
		this.appearancePreferenceService = Objects.requireNonNull(appearancePreferenceService, "appearancePreferenceService");
		init(notificationPreferencesService, appState, onOpenAuditLog, caseService, materialRequestService,
				contactService, organizationService, userDao, runtimeBridge);
		if (fxmlReady) configureAppearance();
	}

	public void init(NotificationPreferencesService notificationPreferencesService, AppState appState, Runnable onOpenAuditLog, CaseServicePort caseService,
			MaterialRequestServicePort materialRequestService, ContactServicePort contactService, OrganizationServicePort organizationService,
			UserDao userDao, UiRuntimeBridge runtimeBridge) {
		this.organizationService=Objects.requireNonNull(organizationService,"organizationService");
		init(notificationPreferencesService,appState,onOpenAuditLog,caseService,materialRequestService,contactService,userDao,runtimeBridge);
		if(fxmlReady)configureOrganizationTypes();
	}

	private void manageParties(ActionEvent event,boolean roles) {
        if(!requireAdminLookupManagement(roles ? "Case Party Roles" : "Case Affiliations") || caseService==null) return;
        PartyCatalogEditor.open(settingsWindow(event),caseService,requireTenantId(),requireActorUserId(),roles,settingsLoadExecutor,()->{});
    }

    private void configureCaseTeamRoles() {
		if(manageCaseTeamRolesButton!=null){ControlStyles.apply(manageCaseTeamRolesButton,ControlStyles.Purpose.SECONDARY,ControlStyles.Size.STANDARD);manageCaseTeamRolesButton.setDisable(caseService==null||appState==null||!appState.isAdmin());}
	}

	@FXML private void onManageCaseTeamRoles(ActionEvent event){if(!requireAdminLookupManagement("Case Team Roles")||caseService==null)return;new CaseTeamRoleManagementLauncher(caseService,settingsLoadExecutor).open(settingsWindow(event),requireTenantId(),requireActorUserId(),result->{ });}

	private void configureContactClassifications() {
		if (manageContactClassificationsButton != null)
			manageContactClassificationsButton.setDisable(contactService == null || appState == null || !appState.isAdmin());
	}

	@FXML
	private void onManageContactClassifications(ActionEvent event) {
		if (!requireAdminLookupManagement("Contact Classifications") || contactService == null) return;
		new ContactClassificationManagementLauncher(contactService, settingsLoadExecutor)
				.open(settingsWindow(event), requireTenantId(), requireActorUserId(), result -> { });
	}

	private void configureOrganizationTypes(){
		if(manageOrganizationTypesButton!=null) {
			ControlStyles.apply(manageOrganizationTypesButton,ControlStyles.Purpose.SECONDARY,ControlStyles.Size.STANDARD);
			manageOrganizationTypesButton.setDisable(organizationService==null||appState==null||!appState.isAdmin());
		}
	}

	@FXML private void onManageOrganizationTypes(ActionEvent event) {
		if(!requireAdminLookupManagement("Organization Types")||organizationService==null)return;
		new OrganizationTypeManagementLauncher(organizationService,settingsLoadExecutor)
				.open(settingsWindow(event),requireTenantId(),requireActorUserId(),result->{ });
	}

	/**
	 * Compatibility overload for existing embedders that do not yet supply Contact
	 * administration.
	 */
	public void init(NotificationPreferencesService notificationPreferencesService, AppState appState,
			Runnable onOpenAuditLog, CaseServicePort caseService, MaterialRequestServicePort materialRequestService,
			UserDao userDao, UiRuntimeBridge runtimeBridge) {
		init(notificationPreferencesService, appState, onOpenAuditLog, caseService, materialRequestService,
				noOpContactService(), userDao, runtimeBridge);
	}

	public void init(NotificationPreferencesService notificationPreferencesService, AppState appState, Runnable onOpenAuditLog, CaseServicePort caseService, UserDao userDao,
			UiRuntimeBridge runtimeBridge) {
		init(notificationPreferencesService, appState, onOpenAuditLog, caseService, new MaterialRequestServicePort() {
			@Override
			public List<MaterialTypeDto> listEffectiveMaterialTypes(int tenantId) {
				return List.of();
			}

			@Override
			public List<RequestMethodDto> listEffectiveRequestMethods(int tenantId) {
				return List.of();
			}

			@Override
			public List<RequestStatusDto> listEffectiveRequestStatuses(int tenantId) {
				return List.of();
			}

			@Override
			public List<com.shale.core.dto.MaterialRequestSummaryDto> listMaterialRequests(long caseId, int tenantId) {
				return List.of();
			}

			@Override
			public Optional<com.shale.core.dto.MaterialRequestDetailDto> getMaterialRequest(long caseId, long materialRequestId, int tenantId, int actorUserId) {
				return Optional.empty();
			}

			@Override
			public List<com.shale.core.dto.MaterialRequestFollowUpDto> listFollowUps(long caseId, long materialRequestId, int tenantId, int actorUserId) {
				return List.of();
			}

			@Override
			public com.shale.core.dto.MaterialRequestDetailDto createMaterialRequest(CreateMaterialRequestCommand command) {
				throw new UnsupportedOperationException();
			}

			@Override
			public com.shale.core.dto.MaterialRequestDetailDto updateMaterialRequest(UpdateMaterialRequestCommand command) {
				throw new UnsupportedOperationException();
			}
		}, noOpContactService(), userDao, runtimeBridge);
	}

	private static ContactServicePort noOpContactService() {
		return new ContactServicePort() {
			@Override
			public List<ContactSummary> searchContacts(int t, String q, int l) {
				return List.of();
			}

			@Override
			public Optional<ContactDetail> getContactDetail(int c, int t) {
				return Optional.empty();
			}

			@Override
			public List<Definition> getEffectiveContactTypes(int t) {
				return List.of();
			}

			@Override
			public List<Definition> getEffectiveSpecialties(int t) {
				return List.of();
			}

			@Override
			public List<CredentialDefinition> getEffectiveCredentialDefinitions(int t) {
				return List.of();
			}

			@Override
			public List<AdministrationDefinition> listDefinitionsForAdministration(DefinitionCategory c, int t, int a) {
				throw new UnsupportedOperationException("Contact classification administration service is not configured.");
			}

			@Override
			public Optional<ClassificationProfile> getClassificationProfile(int c, int t) {
				return Optional.empty();
			}

			@Override
			public int createContact(CreateContactCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public boolean updateContact(UpdateContactCommand c) {
				return false;
			}

			@Override
			public boolean softDeleteContact(int c, int t, int a) {
				return false;
			}

			@Override
			public DefinitionMutationResult createDefinition(CreateDefinitionCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public DefinitionMutationResult updateDefinition(UpdateDefinitionCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public DefinitionMutationResult setDefinitionActive(DefinitionLifecycleCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public DefinitionMutationResult removeDefinition(DefinitionLifecycleCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public DefinitionMutationResult restoreDefinition(DefinitionLifecycleCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public AssignmentMutationResult assignClassification(AssignClassificationCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public AssignmentMutationResult removeClassification(AssignmentLifecycleCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public AssignmentMutationResult restoreClassification(AssignmentLifecycleCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public List<AssignmentMutationResult> reorderCredentials(ReorderCredentialsCommand c) {
				return List.of();
			}

			@Override
			public ContactProfileMutationResult updateContactProfile(UpdateContactProfileCommand c) {
				throw new UnsupportedOperationException();
			}

			@Override
			public DirectoryPage getContactDirectoryPage(int shaleClientId, int actorUserId, int page, int pageSize, String query, ContactServicePort.DirectoryFilters filters) {
				// TODO Auto-generated method stub
				return null;
			}
		};
	}

	@FXML
	private void onApplyNotificationPreferences() {
        if(configuration!=null){saveNotificationSettings();return;}
		if (notificationPreferencesService == null) {
			return;
		}
		NotificationPreferences preferences = notificationPreferencesService.getForCurrentUser();
		Map<NotificationPreferenceKey, Boolean> selected = selectedValues();
		for (Map.Entry<NotificationPreferenceKey, Boolean> entry : selected.entrySet()) {
			preferences = preferences.withEnabled(entry.getKey(), entry.getValue());
		}
		notificationPreferencesService.setForCurrentUser(preferences);
		if (notificationSettingsStatusLabel != null) {
			notificationSettingsStatusLabel.setText("Notification settings applied for this session.");
		}
	}

	@FXML
	private void onResetNotificationPreferences() {
        if(configuration!=null){loadNotificationSettings();return;}
		loadFromPreferences();
		if (notificationSettingsStatusLabel != null) {
			notificationSettingsStatusLabel.setText("Notification settings reset to saved values.");
		}
	}

	@FXML
	private void publishLinkTypeChanged(int linkTypeId, String change) {
		if (runtimeBridge == null)
			return;
		try {
			runtimeBridge.publishLinkTypeChanged(linkTypeId, requireTenantId(), requireActorUserId(), change);
			runtimeBridge.publishEntityAuditActivityAdded(null, requireTenantId(), requireActorUserId());
		} catch (RuntimeException ignored) {
		}
	}

	private void publishCaseDateTypeChanged(int typeId) {
		if (runtimeBridge == null)
			return;
		try {
			runtimeBridge.publishCaseDateTypeChanged(typeId, requireTenantId(), requireActorUserId());
		} catch (RuntimeException ignored) {
		}
	}

	private void publishCaseDatePresentationChanged(com.shale.core.model.CaseDatePresentationPurpose purpose) {
		if (runtimeBridge == null) return;
		runtimeBridge.publishCaseDatePresentationChanged(0L, purpose.name(), requireTenantId(), requireActorUserId());
	}

	@FXML
	private void onViewAuditLog(ActionEvent event) {
		if (!isAdminUser() || onOpenAuditLog == null) {
			return;
		}
		try {
			onOpenAuditLog.run();
		} catch (RuntimeException ex) {
			AppDialogs.showError(settingsWindow(event), "Audit Log", "Unable to open the audit log. " + rootMessage(ex));
		}
	}

	private Window settingsWindow(ActionEvent event) {
		if (event != null && event.getSource() instanceof Node node && node.getScene() != null) {
			return node.getScene().getWindow();
		}
		return auditLogRow == null || auditLogRow.getScene() == null ? null : auditLogRow.getScene().getWindow();
	}

	@FXML
	private void onStorageLocations(ActionEvent event) {
        if (!requireAdminLookupManagement("Storage Locations") || runtimeBridge==null) return;
        runtimeBridge.materials().ifPresent(api->new MaterialLocationSettings(api,requireTenantId(),requireActorUserId()).open(settingsWindow(event)));
    }

    @FXML
    private void onManageRequestFields(ActionEvent event) {
		if (!requireAdminLookupManagement("Request Fields") || materialRequestService == null) return;
		new RequestDefinitionManagementLauncher(materialRequestService, settingsLoadExecutor)
				.open(settingsWindow(event), requireTenantId(), requireActorUserId(), result -> { });
	}

	@FXML
	private void onManageCaseDateTypes(ActionEvent event) {
		if (!requireAdminLookupManagement("Case Date Types") || caseService == null) return;
		new CaseDateTypeManagementLauncher(caseService, settingsLoadExecutor, this::publishCaseDateTypeChanged,
				this::publishCaseDatePresentationChanged)
				.open(settingsWindow(event), requireTenantId(), requireActorUserId(), result -> {
					if (result.changed()) loadCaseDateRoleMappingsAsync("Case Date settings refreshed.");
				});
	}

	@FXML
	private void onManagePracticeAreas(ActionEvent event) {
		if (!requireAdminLookupManagement("Practice Areas") || caseService == null) return;
		var launcher=configuration==null ? new PracticeAreaManagementLauncher(caseService, settingsLoadExecutor)
                : new PracticeAreaManagementLauncher(configuration.lookups(), settingsLoadExecutor);
        launcher
				.open(settingsWindow(event), requireTenantId(), result -> { });
	}

	@FXML
	private void onManageCaseStatuses(ActionEvent event) {
		if (!requireAdminLookupManagement("Case Statuses") || caseService == null) return;
		var launcher=configuration==null ? new CaseStatusManagementLauncher(caseService, settingsLoadExecutor)
                : new CaseStatusManagementLauncher(configuration.lookups(), settingsLoadExecutor);
        launcher
				.open(settingsWindow(event), requireTenantId(), requireActorUserId(), result -> { });
	}

	@FXML
	private void onManageLinkTypes(ActionEvent event) {
		if (!requireAdminLookupManagement("Link Types") || caseService == null) return;
		new LinkTypeManagementLauncher(caseService, settingsLoadExecutor, this::publishLinkTypeChanged, runtimeBridge)
				.open(settingsWindow(event), requireTenantId(), requireActorUserId(), result -> { });
	}

	private void loadCaseDateRoleMappingsAsync(String successMessage) {
		if (caseService == null || caseDateRoleMappingsContainer == null || !isAdminUser()) return;
		final int generation = ++caseDateMappingLoadGeneration;
		final int tenantId = requireTenantId(), actorUserId = requireActorUserId();
		caseDateRoleMappingsContainer.getChildren().setAll(loadingLabel("Loading protected mappings…"));
		settingsLoadExecutor.submit(() -> {
			try {
				List<EffectiveCaseDateTypeDto> types = caseService.listCaseDateTypesForAdministration(tenantId, actorUserId);
				List<CaseDateSemanticRoleMappingDto> mappings = caseService.listCaseDateSemanticRoleMappings(tenantId, actorUserId);
				Platform.runLater(() -> { if (generation == caseDateMappingLoadGeneration) { renderCaseDateRoleMappings(mappings, types); setCaseDateMappingMessage(successMessage); } });
			} catch (RuntimeException ex) {
				LOG.error("Case Date protected mapping load failed tenantId={} actorId={}", tenantId, actorUserId, ex);
				Platform.runLater(() -> { if (generation == caseDateMappingLoadGeneration) caseDateRoleMappingsContainer.getChildren().setAll(loadingLabel("Protected mappings could not be loaded.")); });
			}
		});
	}

	private Label loadingLabel(String message) {
		Label label = new Label(message);
		label.getStyleClass().add("search-summary-text");
		label.setWrapText(true);
		return label;
	}

	private void renderCaseDateRoleMappings(List<CaseDateSemanticRoleMappingDto> mappings, List<EffectiveCaseDateTypeDto> types) {
		if (caseDateRoleMappingsContainer == null)
			return;
		List<EffectiveCaseDateTypeDto> eligible = types.stream()
				.filter(type -> type.shaleClientId() != null && type.active() && !type.deleted())
				.toList();
		FlowPane section = new FlowPane(10, 10);
		section.setPrefWrapLength(760);
		if (eligible.isEmpty()) {
			Label empty = new Label("No custom types are available for overrides.");
			empty.getStyleClass().add("search-summary-text");
			empty.setWrapText(true);
			section.getChildren().add(empty);
		}
		for (CaseDateSemanticRoleMappingDto mapping : mappings) {
			section.getChildren().add(buildCaseDateRoleMappingRow(mapping, eligible));
		}
		caseDateRoleMappingsContainer.getChildren().setAll(section);
	}

	private VBox buildCaseDateRoleMappingRow(CaseDateSemanticRoleMappingDto mapping,
			List<EffectiveCaseDateTypeDto> eligible) {
		VBox row = new VBox(6);
		row.getStyleClass().addAll("shale-entity-card", "shale-entity-card-compact", "case-date-built-in-card", "shale-density-compact");
		row.setMinWidth(240);
		row.setPrefWidth(340);
		row.setMaxWidth(380);
		Label role = new Label(mapping.roleName());
		role.getStyleClass().add("app-dialog-field-label");
		role.setWrapText(true);
		HBox badges = new HBox(6, metadataPill("Built-in"), metadataPill("Required"));
		Label effective = new Label(mapping.tenantOverride()
				? mapping.effectiveTypeName() + " is currently used for this required date."
				: "Using the built-in default.");
		effective.getStyleClass().add("search-summary-text");
		effective.setWrapText(true);
		row.getChildren().addAll(role, badges, effective);

		FlowPane actions = new FlowPane(8, 6);
		actions.setPrefWrapLength(520);
		if (!eligible.isEmpty()) {
			ComboBox<EffectiveCaseDateTypeDto> selector = ControlStyles.formControl(new ComboBox<>());
			selector.setPromptText("Select a custom Case Date Type");
			selector.setMaxWidth(360);
			selector.getItems().setAll(eligible);
			selector.setConverter(new javafx.util.StringConverter<>() {
				@Override
				public String toString(EffectiveCaseDateTypeDto value) {
					return value == null ? "" : value.name();
				}

				@Override
				public EffectiveCaseDateTypeDto fromString(String value) {
					return null;
				}
			});
			eligible.stream().filter(type -> type.id() == mapping.effectiveTypeId()).findFirst().ifPresent(selector::setValue);
			Button save = ActionButtonFactory.semantic(mapping.tenantOverride() ? "Change" : "Save override", event ->
			{
				EffectiveCaseDateTypeDto selected = selector.getValue();
				if (selected == null) {
					setCaseDateMappingMessage("Select an eligible tenant Case Date Type.");
					return;
				}
				try {
					caseService.saveCaseDateSemanticRoleMapping(new CaseServicePort.SaveCaseDateSemanticRoleMappingCommand(
							requireTenantId(), requireActorUserId(), mapping.roleKey(), selected.id(),
							mapping.tenantMappingId(), mapping.tenantMappingRowVer()));
					publishCaseDateTypeChanged(selected.id());
					loadCaseDateRoleMappingsAsync("Protected role mapping saved.");
				} catch (RuntimeException ex) {
					showCaseDateMappingError(ex);
				}
			}, ControlStyles.Purpose.PRIMARY, ControlStyles.Size.SMALL);
			actions.getChildren().addAll(selector, save);
		}
		if (mapping.tenantOverride()) {
			Button reset = ActionButtonFactory.semantic("Reset to global default", event ->
			{
				try {
					caseService.resetCaseDateSemanticRoleMapping(new CaseServicePort.ResetCaseDateSemanticRoleMappingCommand(
							requireTenantId(), requireActorUserId(), mapping.roleKey(), mapping.tenantMappingId(),
							mapping.tenantMappingRowVer()));
					publishCaseDateTypeChanged(mapping.effectiveTypeId());
					loadCaseDateRoleMappingsAsync("Protected role mapping reset to the global default.");
				} catch (RuntimeException ex) {
					showCaseDateMappingError(ex);
				}
			}, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.SMALL);
			actions.getChildren().add(reset);
		}
		if (!actions.getChildren().isEmpty())
			row.getChildren().add(actions);
		return row;
	}

	private Label metadataPill(String text) {
		Label label = new Label(text == null || text.isBlank() ? "—" : text);
		label.getStyleClass().add("shale-indicator-chip");
		return label;
	}

	private void setCaseDateMappingMessage(String message) {
		if (caseDateMappingStatusLabel != null) {
			caseDateMappingStatusLabel.setText(message == null ? "" : message);
		}
	}

	private void showCaseDateMappingError(RuntimeException error) {
		LOG.error("Protected Case Date mapping mutation failed", error);
		Window owner = caseDateRoleMappingsContainer == null || caseDateRoleMappingsContainer.getScene() == null
				? null : caseDateRoleMappingsContainer.getScene().getWindow();
		AppDialogs.showError(owner, "Protected Case Date Mappings",
				"The protected Case Date mapping could not be saved. Contact an administrator if the problem continues.");
	}

	private boolean requireAdminLookupManagement(String sectionName) {
		if (isAdminUser()) {
			return true;
		}
		return false;
	}

	private int requireActorUserId() {
		Integer id = appState == null ? null : appState.getUserId();
		if (id == null || id <= 0)
			throw new IllegalStateException("No actor user is selected.");
		return id;
	}

	private int requireTenantId() {
		Integer id = appState == null ? null : appState.getShaleClientId();
		if (id == null || id <= 0)
			throw new IllegalStateException("No tenant is selected.");
		return id;
	}

	@FXML
	private void onManageFirmWideRoles(ActionEvent event) {
		if (!requireAdminLookupManagement("Firm-wide Roles") || userDao == null) return;
		new FirmWideRoleManagementLauncher(new UserServiceAdapter(userDao), settingsLoadExecutor)
				.open(settingsWindow(event), requireTenantId(), requireActorUserId(), result -> {
					if (result.changed()) FirmWideRoleDefinitionRefresh.publish(requireTenantId());
				});
	}

	private void onManageUsers(ActionEvent event) {
		if (!hasAdminContext() || userDao == null) return;
		final int tenantId = requireTenantId();
		final int actorUserId = requireActorUserId();
		new UserManagementLauncher(userDao, settingsLoadExecutor)
				.open(settingsWindow(event), tenantId, actorUserId, result -> { });
	}

	private void openWorkspaceSessions(ActionEvent event) {
        if (!hasAdminContext() || runtimeBridge == null || disposed || sessionsPane != null) return;
        var pane = new AdminSessionsPane(runtimeBridge, appState, settingsLoadExecutor,
                () -> sessionDirectory.team().stream().map(user ->
                        new AdminSessionsPane.UserOption(user.id(), user.displayName(), user.email())).toList());
        sessionsPane = pane;
        new com.shale.ui.component.DefinitionManagementSession().show(settingsWindow(event), "Sessions",
                "Review and revoke durable sessions for users in this tenant.", pane,
                () -> !pane.mutationInFlight(), pane::dispose, result -> sessionsPane = null);
        pane.open();
    }

    private void onManageAdminSessions(ActionEvent event) {
        if (!hasAdminContext() || runtimeBridge == null || userDao == null) return;
        new AdminSessionsLauncher(runtimeBridge, appState, new UserServiceAdapter(userDao), settingsLoadExecutor)
				.open(settingsWindow(event), result -> { });
	}

	private static String rootMessage(Throwable ex) {
		Throwable current = ex;
		while (current.getCause() != null && current.getCause() != current) current = current.getCause();
		String message = current.getMessage();
		return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
	}

	private void loadFromPreferences() {
		if (notificationPreferencesService == null) {
			return;
		}
		showNotificationPreferences(notificationPreferencesService.getForCurrentUser());
    }

    private void showNotificationPreferences(NotificationPreferences preferences) {
        setChecked(taskAssignedToMeCheck, preferences.isEnabled(NotificationPreferenceKey.TASK_ASSIGNED_TO_ME));
		setChecked(taskOverdueCheck, preferences.isEnabled(NotificationPreferenceKey.TASK_DUE_OVERDUE));
		setChecked(taskDueTodayCheck, preferences.isEnabled(NotificationPreferenceKey.TASK_DUE_TODAY));
		setChecked(taskDueTomorrowCheck, preferences.isEnabled(NotificationPreferenceKey.TASK_DUE_TOMORROW));
		setChecked(appUpdatesCheck, preferences.isEnabled(NotificationPreferenceKey.APP_UPDATES));
		setChecked(connectivityCheck, preferences.isEnabled(NotificationPreferenceKey.CONNECTIVITY_STATUS));
		setChecked(taskOverdueBannerCheck, preferences.isEnabled(NotificationPreferenceKey.TASK_DUE_OVERDUE_BANNER));
		setChecked(taskDueTodayBannerCheck, preferences.isEnabled(NotificationPreferenceKey.TASK_DUE_TODAY_BANNER));
		setChecked(appUpdatesBannerCheck, preferences.isEnabled(NotificationPreferenceKey.APP_UPDATES_BANNER));
		setChecked(connectivityBannerCheck, preferences.isEnabled(NotificationPreferenceKey.CONNECTIVITY_BANNER));
		if (notificationSettingsStatusLabel != null) {
			notificationSettingsStatusLabel.setText("");
		}
	}

	private Map<NotificationPreferenceKey, Boolean> selectedValues() {
		Map<NotificationPreferenceKey, Boolean> values = new EnumMap<>(NotificationPreferenceKey.class);
		values.put(NotificationPreferenceKey.TASK_ASSIGNED_TO_ME, isChecked(taskAssignedToMeCheck));
		values.put(NotificationPreferenceKey.TASK_DUE_OVERDUE, isChecked(taskOverdueCheck));
		values.put(NotificationPreferenceKey.TASK_DUE_TODAY, isChecked(taskDueTodayCheck));
		values.put(NotificationPreferenceKey.TASK_DUE_TOMORROW, isChecked(taskDueTomorrowCheck));
		values.put(NotificationPreferenceKey.APP_UPDATES, isChecked(appUpdatesCheck));
		values.put(NotificationPreferenceKey.CONNECTIVITY_STATUS, isChecked(connectivityCheck));
		values.put(NotificationPreferenceKey.TASK_DUE_OVERDUE_BANNER, isChecked(taskOverdueBannerCheck));
		values.put(NotificationPreferenceKey.TASK_DUE_TODAY_BANNER, isChecked(taskDueTodayBannerCheck));
		values.put(NotificationPreferenceKey.APP_UPDATES_BANNER, isChecked(appUpdatesBannerCheck));
		values.put(NotificationPreferenceKey.CONNECTIVITY_BANNER, isChecked(connectivityBannerCheck));
		return values;
	}

	private static boolean isChecked(CheckBox checkBox) {
		return checkBox != null && checkBox.isSelected();
	}

	private static void setChecked(CheckBox checkBox, boolean selected) {
		if (checkBox != null) {
			checkBox.setSelected(selected);
		}
	}

	private boolean isAdminUser() {
		return appState != null && appState.isAdmin();
	}


	private boolean hasAdminContext() {
		return isAdminUser() && appState.getShaleClientId() != null && appState.getShaleClientId() > 0
				&& appState.getUserId() != null && appState.getUserId() > 0;
	}

	private void updateAdminControlsVisibility() {
		boolean admin = isAdminUser();
		setVisibleManaged(auditLogRow, admin);
		setVisibleManaged(taskPolicyRow, admin && taskPolicyService != null);
		if (!admin) setVisibleManaged(taskPolicyContent, false);
		setVisibleManaged(caseDateMappingsRow, admin && caseService != null);
		setVisibleManaged(userManagementRow, hasAdminContext() && userDao != null);
		setVisibleManaged(adminSessionsRow, hasAdminContext() && runtimeBridge != null);
		setVisibleManaged(automaticUpdatesRow, runtimeBridge != null);
		ControlAvailability.apply(manageFirmWideRolesButton, firmWideRolesRow,
				hasAdminContext() && userDao != null, this::onManageFirmWideRoles);
		if (!admin) {
			setVisibleManaged(caseDateRoleMappingsContent, false);
		}
		boolean context = hasAdminContext();
		ControlAvailability.apply(managePracticeAreasButton, practiceAreasRow,
				context && caseService != null, this::onManagePracticeAreas);
		ControlAvailability.apply(manageCaseStatusesButton, caseStatusesRow,
				context && caseService != null, this::onManageCaseStatuses);
		ControlAvailability.apply(manageLinkTypesButton, linkTypesRow,
				context && caseService != null, this::onManageLinkTypes);
		ControlAvailability.apply(managePartyRoles,partyRolesRow,context && caseService!=null,e->manageParties(e,true));
        ControlAvailability.apply(manageAffiliations,affiliationsRow,context && caseService!=null,e->manageParties(e,false));
        ControlAvailability.apply(manageCaseTeamRolesButton, caseTeamRolesRow,
				context && caseService != null, this::onManageCaseTeamRoles);
		ControlAvailability.apply(manageCaseDateTypesButton, caseDatesRow,
				context && caseService != null, this::onManageCaseDateTypes);
		ControlAvailability.apply(storageLocationsButton,storageLocationsRow,
            context && runtimeBridge != null && runtimeBridge.materials().isPresent(),this::onStorageLocations);
        ControlAvailability.apply(manageRequestFieldsButton, requestFieldsRow,
				context && materialRequestService != null, this::onManageRequestFields);
		ControlAvailability.apply(manageContactClassificationsButton, contactClassificationsRow,
				context && contactService != null, this::onManageContactClassifications);
		ControlAvailability.apply(manageOrganizationTypesButton, organizationTypesRow,
				context && organizationService != null, this::onManageOrganizationTypes);
		setVisibleManaged(caseConfigurationGroup, hasManagedChild(caseConfigurationGroup));
		setVisibleManaged(requestConfigurationGroup, hasManagedChild(requestConfigurationGroup));
		setVisibleManaged(contactOrganizationConfigurationGroup, hasManagedChild(contactOrganizationConfigurationGroup));
		setVisibleManaged(administrationGroup, hasManagedChild(administrationGroup));
	}

	private static boolean hasManagedChild(VBox group) {
		return group != null && group.getChildren().stream().skip(1).anyMatch(Node::isManaged);
	}

	private static void setVisibleManaged(Node node, boolean visible) {
		if (node != null) {
			node.setVisible(visible);
			node.setManaged(visible);
		}
	}
}
