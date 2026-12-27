package com.shale.ui.controller;

import com.shale.ui.component.dialog.NotificationCenterDialog;
import com.shale.ui.navigation.SceneManager;
import com.shale.ui.notification.AppNotification;
import com.shale.ui.notification.NotificationCenterService;
import com.shale.ui.notification.NotificationCategory;
import com.shale.ui.services.UiRuntimeBridge;
import com.shale.ui.services.UiUpdateLauncher;
import com.shale.ui.services.UpdateFlowCoordinator;
import com.shale.ui.services.ApplicationUpdatePolicyCoordinator;
import com.shale.core.model.ApplicationVersionEnforcementState;
import com.shale.ui.state.AppState;
import com.shale.ui.util.NavButtonStyler;
import com.shale.ui.util.ControlStyles;

import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

public final class MainController {

	// Top bar
	@FXML
	private Label userEmailLabel;

	@FXML
	private TextField globalSearchField;

	@FXML
	private Button globalSearchButton;

	@FXML
	private Button newIntakeButton;

	@FXML
	private Button backButton;

	@FXML
	private Button updateButton;

	@FXML
	private HBox notificationBannerHost;
	@FXML private VBox updatePolicyBanner;
	@FXML private Label updatePolicyMessage;
	@FXML private Label updatePolicyDetail;
	@FXML private Button updatePolicyAction;
	@FXML private Button updatePolicyDismiss;

	@FXML
	private Label notificationBannerLabel;

	@FXML
	private Button notificationBellButton;

	@FXML
	private Button profileButton;

	// Sidebar nav buttons
	@FXML
	private Button navMyShaleButton;

	@FXML
	private Button navCasesButton;

	@FXML
	private Button navContactsButton;

	@FXML
	private Button navOrganizationsButton;

	@FXML
	private Button navTeamButton;

	@FXML
	private Button navReportsButton;

	@FXML
	private Button navSettingsButton;

	@FXML
	private Button navCalendarButton;

	@FXML
	private Button logoutButton;

	// Content shell
	@FXML
	private Label sectionTitleLabel;

	@FXML
	private Label sectionSubtitleLabel;

	@FXML
	private VBox sectionHeaderBox;

	@FXML
	private StackPane sectionContent;

	@FXML
	private Label placeholderLabel;

	private SceneManager sceneManager;
	private AppState appState;
	private UiRuntimeBridge runtimeBridge;
	private UiUpdateLauncher updateLauncher;
	private NotificationCenterService notificationCenterService;
	private UpdateFlowCoordinator updateFlowCoordinator;
	private ApplicationUpdatePolicyCoordinator.Presentation shownUpdatePolicy;
	private String dismissedRecommendedKey;
	private boolean updaterPackageAvailable;
    private com.shale.ui.component.UniversalSearchPopup searchPopup;

    private void configureSearchPopup() {
        if (searchPopup == null && globalSearchField != null && sceneManager != null)
            searchPopup = sceneManager.createUniversalSearchPopup(globalSearchField);
    }

    public void bindDirectory(com.shale.ui.state.AppState state,
            com.shale.ui.component.UniversalSearchPopup.Source source,
            java.util.function.Consumer<String> full,
            java.util.function.Consumer<com.shale.ui.services.SearchService.Suggestion> open) {
        disposeSearchPopup();
        globalSearchField.setDisable(false);
        globalSearchField.setPromptText("Search cases, contacts, organizations...");
        globalSearchButton.setDisable(false);
        searchPopup = new com.shale.ui.component.UniversalSearchPopup(globalSearchField,state,source,
                new com.shale.ui.services.RecentSearchHistory(),state::isAdmin,full,open);
    }

    public void dismissSearchPopup() { if (searchPopup != null) searchPopup.dismiss(); }
    /** Called once after the initial route is installed, for every sign-in path. */
    public void focusInitialPage() {
        dismissSearchPopup();
        navMyShaleButton.requestFocus();
    }
    public void disposeSearchPopup() {
        if (searchPopup != null) { searchPopup.close(); searchPopup = null; }
    }

	public MainController() {
		System.out.println("MainController()");// TODO remove
	}

	/** Bind the existing shell without constructing SQL-backed scene factories. */
    public void initWorkspace(java.util.function.Consumer<String> navigate, Runnable logout, Runnable update) {
        globalSearchField.setDisable(true);
        globalSearchField.setPromptText("Search requires the case workspace");
        globalSearchButton.setDisable(true);
        newIntakeButton.setOnAction(e -> navigate.accept("New Intake"));
        for (var button : java.util.List.of(navMyShaleButton, navCasesButton, navContactsButton,
                navOrganizationsButton, navTeamButton, navReportsButton, navCalendarButton, navSettingsButton)) {
            button.setOnAction(e -> navigate.accept(button.getText()));
        }
        profileButton.setOnAction(e -> navigate.accept("Profile"));
        notificationBellButton.setOnAction(e -> navigate.accept("Notifications"));
        logoutButton.setOnAction(e -> logout.run());
        backButton.setOnAction(e -> navigate.accept("Back"));
        updatePolicyAction.setOnAction(e -> update.run());
    }

    public void workspacePage(String title, String subtitle, Node content, boolean back) {
        Button selected = null;
        for (var button : java.util.List.of(navMyShaleButton, navCasesButton, navContactsButton,
                navOrganizationsButton, navTeamButton, navReportsButton, navCalendarButton, navSettingsButton)) {
            if (title.equals(button.getText())) selected = button;
        }
        highlightNav(selected);
        setSectionHeader(title, subtitle, true);
        sectionContent.getChildren().setAll(content);
        backButton.setDisable(!back);
    }

    public void workspaceStatus(String email, int unread, String policy, boolean canUpdate) {
        userEmailLabel.setText(email);
        notificationBellButton.setText("\uD83D\uDD14 " + unread);
        notificationBellButton.setAccessibleText("Notifications, " + unread + " unread");
        updatePolicyBanner.setManaged(!policy.isEmpty());
        updatePolicyBanner.setVisible(!policy.isEmpty());
        updatePolicyMessage.setText(policy);
        updatePolicyDetail.setText("");
        updatePolicyDismiss.setVisible(false);
        updatePolicyDismiss.setManaged(false);
        updatePolicyAction.setManaged(canUpdate);
        updatePolicyAction.setVisible(canUpdate);
    }

    // Injected by SceneManager
	public void init(SceneManager sceneManager,
			AppState appState,
			UiRuntimeBridge runtimeBridge,
			NotificationCenterService notificationCenterService) {
		System.out.println("MainController.init()");// TODO remove
		this.sceneManager = sceneManager;
		this.appState = appState;
		this.runtimeBridge = runtimeBridge;
		this.notificationCenterService = notificationCenterService;
        configureSearchPopup();
		refreshSessionLabel();
		bindNotificationShell();
	}

	@FXML
	private void initialize() {
		System.out.println("MainController.initialize()");// TODO remove
		styleNavigationButtons();
		styleShellControls();
        configureSearchPopup();
		highlightNav(navMyShaleButton);

		if (globalSearchField != null) {
			globalSearchField.setOnAction(e -> onGlobalSearch());
		}

		refreshSessionLabel();
		bindNotificationShell();
	}

	private void styleShellControls() {
		ControlStyles.formControl(globalSearchField);
		ControlStyles.apply(globalSearchButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
		ControlStyles.apply(newIntakeButton, ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD);
		ControlStyles.apply(logoutButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.SMALL);
		ControlStyles.apply(profileButton, ControlStyles.Purpose.NAVIGATION, ControlStyles.Size.SMALL);
		ControlStyles.apply(updatePolicyAction, ControlStyles.Purpose.PRIMARY, ControlStyles.Size.SMALL);
		ControlStyles.apply(updatePolicyDismiss, ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL);
	}

	@FXML
	private void onGlobalSearch() {
        if (searchPopup != null) { searchPopup.submitFullSearch(); return; }
		String query = globalSearchField == null || globalSearchField.getText() == null
				? ""
				: globalSearchField.getText().trim();
		if (query.isEmpty()) {
			return;
		}
		sceneManager.openSearchView(query);
	}

	@FXML
	private void onNavMyShale() {
		sceneManager.openMyShaleView();
	}

	@FXML
	private void onNavCases() {
		sceneManager.openCasesListView();
	}

	@FXML
	private void onNavContacts() {
		sceneManager.openContactsListView();
	}

	@FXML
	private void onNavOrganizations() {
		sceneManager.openOrganizationsListView();
	}

	@FXML
	private void onNavTeam() {
		sceneManager.openTeamListView();
	}

	@FXML
	private void onNavReports() {
		sceneManager.openReportsView();
	}

	@FXML
	private void onNavCalendar() {
		sceneManager.openCalendarView();
	}

	@FXML
	private void onNavSettings() {
		sceneManager.openSettingsView();
	}

	@FXML
	private void onNewIntake() {
		sceneManager.showNewIntakeDialog(caseId -> sceneManager.openCaseProfile(caseId, "OVERVIEW"));
	}

	@FXML
	private void onProfile() {
		if (appState != null && appState.getUserId() != null && appState.getUserId() > 0) {
			sceneManager.openUserProfile(appState.getUserId());
		}
	}

	@FXML
	private void onBack() {
		sceneManager.goBack();
	}

	@FXML
	private void onUpdate() {
		if (updateLauncher != null) {
			try {
				updateLauncher.launchUpdater();
				sceneManager.onUpdaterLaunchSucceeded();
			} catch (RuntimeException ex) {
				sceneManager.showError(ex.getMessage());
			}
		} else {
			System.out.println("Update launcher not configured.");
		}
	}

	@FXML private void onDismissUpdatePolicy() {
		if(shownUpdatePolicy!=null&&shownUpdatePolicy.state()==com.shale.core.model.ApplicationUpdatePolicyState.RECOMMENDED)
			dismissedRecommendedKey=shownUpdatePolicy.revision()+":"+shownUpdatePolicy.targetVersion();
		updatePolicyBanner.setVisible(false); updatePolicyBanner.setManaged(false);
	}

	public void showUpdatePolicy(ApplicationUpdatePolicyCoordinator.Presentation presentation) {
		if (updatePolicyBanner == null) return;
		shownUpdatePolicy=presentation;
		String key=presentation==null?"":presentation.revision()+":"+presentation.targetVersion();
		if(presentation!=null&&presentation.state()==com.shale.core.model.ApplicationUpdatePolicyState.RECOMMENDED&&key.equals(dismissedRecommendedKey))return;
		boolean visible=presentation!=null&&presentation.visible();
		updatePolicyBanner.setVisible(visible);updatePolicyBanner.setManaged(visible);
		if(!visible)return;
		updatePolicyMessage.setText(presentation.message());updatePolicyDetail.setText(!presentation.targetVersion().isBlank()&&!updaterPackageAvailable
				? presentation.detail()+" The updater package is temporarily unavailable; retry the update check later." : presentation.detail());
		updatePolicyDismiss.setVisible(presentation.dismissible());updatePolicyDismiss.setManaged(presentation.dismissible());
		updatePolicyAction.setVisible(!presentation.targetVersion().isBlank()&&updaterPackageAvailable);updatePolicyAction.setManaged(!presentation.targetVersion().isBlank()&&updaterPackageAvailable);
		updatePolicyBanner.getStyleClass().removeAll("update-policy-recommended","update-policy-required","update-policy-overdue","update-policy-unknown");
		updatePolicyBanner.getStyleClass().add(switch(presentation.state()){
			case RECOMMENDED->"update-policy-recommended";case REQUIRED_BEFORE_DEADLINE->"update-policy-required";
			case REQUIRED_DEADLINE_REACHED->"update-policy-overdue";default->"update-policy-unknown";});
	}
	public void showEnforcementState(ApplicationVersionEnforcementState state) {
		boolean blocked=state==ApplicationVersionEnforcementState.DRAINING_REQUIRED_UPDATE
				||state==ApplicationVersionEnforcementState.BLOCKED_NEW_WORK;
		if(newIntakeButton!=null){newIntakeButton.setDisable(blocked);newIntakeButton.setAccessibleHelp(blocked
				? com.shale.ui.services.SafeWorkDrainCoordinator.BLOCKED_MESSAGE : "Start a new intake");}
	}
	public void setUpdaterPackageAvailable(boolean available){updaterPackageAvailable=available;if(shownUpdatePolicy!=null)showUpdatePolicy(shownUpdatePolicy);}

	@FXML
	private void onLogout() {
		sceneManager.logout();
	}

	@FXML
	private void onOpenNotificationCenter() {
		openNotificationCenter();
	}

	public void openNotificationCenter() {
		if (notificationCenterService == null || notificationBellButton == null || notificationBellButton.getScene() == null) {
			return;
		}
		NotificationCenterDialog.show(
				notificationBellButton.getScene().getWindow(),
				notificationCenterService,
				sceneManager::openTaskProfile,
				caseId -> sceneManager.openCaseProfile(caseId, "OVERVIEW"),
				this::onNotificationActivated);
	}


	private void onNotificationActivated(AppNotification notification) {
		if (notification == null) {
			return;
		}
		if (isMaterialRequestNotification(notification)) {
			Long caseId = notification.getCaseId();
			if (caseId != null && caseId > 0 && caseId <= Integer.MAX_VALUE) {
				sceneManager.openCaseProfile(caseId.intValue(), "REQUESTS");
			}
			return;
		}
		if (isCalendarAssignmentNotification(notification)) {
			Long calendarEventId = notification.getEntityId();
			if (calendarEventId != null && calendarEventId > 0) {
				sceneManager.openCalendarEventFromNotification(calendarEventId);
			}
			return;
		}
		if (updateFlowCoordinator == null || !isAvailableUpdateNotification(notification)) {
			return;
		}
		updateFlowCoordinator.presentAvailableUpdate(isMandatoryUpdateNotification(notification), () -> {});
	}

	private static boolean isMaterialRequestNotification(AppNotification notification) {
		String entityType = notification == null ? null : notification.getEntityType();
		return entityType != null && "MaterialRequest".equalsIgnoreCase(entityType.trim())
				&& notification.getEntityId() != null && notification.getEntityId() > 0;
	}

	private static boolean isCalendarAssignmentNotification(AppNotification notification) {
		if (notification == null) {
			return false;
		}
		String entityType = notification.getEntityType();
		if (entityType == null || !"CalendarEvent".equalsIgnoreCase(entityType.trim())) {
			return false;
		}
		Long entityId = notification.getEntityId();
		return entityId != null && entityId > 0;
	}

	private static boolean isAvailableUpdateNotification(AppNotification notification) {
		return notification.getCategory() == NotificationCategory.APP_UPDATE
				&& notification.getId() != null
				&& notification.getId().startsWith("update-available-");
	}

	private static boolean isMandatoryUpdateNotification(AppNotification notification) {
		if (notification == null) {
			return false;
		}
		String id = notification.getId();
		if (id != null && id.contains("mandatory")) {
			return true;
		}
		String title = notification.getTitle();
		return title != null && title.toLowerCase().contains("required");
	}

	public void showMyShaleView() {
		highlightNav(navMyShaleButton);
		setSectionHeader("My Shale", "Overview of your tasks, assigned cases, and recent activity.", true);
		Node myShaleRoot = sceneManager.createMyShaleView(
				caseId -> sceneManager.openCaseProfile(caseId, "OVERVIEW"),
				sceneManager::openUserProfile);
		sectionContent.getChildren().setAll(myShaleRoot);
	}

	public void showTasksView() {
		highlightNav(null);
		setSectionHeader("Tasks", "Review and manage your assigned and created tasks.", true);
		Node tasksRoot = sceneManager.createTasksView(
				caseId -> sceneManager.openCaseProfile(caseId, "OVERVIEW"),
				sceneManager::openUserProfile);
		sectionContent.getChildren().setAll(tasksRoot);
	}

	public void showCasesListView() {
		highlightNav(navCasesButton);
		setSectionHeader("Cases", "Browse, search, and manage cases.", true);
		Node casesRoot = sceneManager.createCasesView(caseId -> sceneManager.openCaseProfile(caseId, "OVERVIEW"));
		sectionContent.getChildren().setAll(casesRoot);
	}

	public void showContactsListView() {
		highlightNav(navContactsButton);
		setSectionHeader("Contacts", "Manage clients, experts, and other contacts.", true);
		Node contactsRoot = sceneManager.createContactsView(sceneManager::openContactProfile);
		sectionContent.getChildren().setAll(contactsRoot);
	}

	public void showOrganizationsListView() {
		highlightNav(navOrganizationsButton);
		setSectionHeader("Organizations", "Browse, search, and manage organizations.", true);
		Node organizationsRoot = sceneManager.createOrganizationsView(sceneManager::openOrganizationProfile);
		sectionContent.getChildren().setAll(organizationsRoot);
	}

	public void showTeamListView() {
		highlightNav(navTeamButton);
		setSectionHeader("Team", "See and manage your team members.", true);
		Node teamRoot = sceneManager.createTeamView(sceneManager::openUserProfile);
		sectionContent.getChildren().setAll(teamRoot);
	}

	public void showReportsView() {
		highlightNav(navReportsButton);
		setSectionHeader("Reports", "Analyze case activity and status trends.", true);
		Node reportsRoot = sceneManager.createReportsView();
		sectionContent.getChildren().setAll(reportsRoot);
	}

	public void showCalendarView() {
		highlightNav(navCalendarButton);
		setSectionHeader("Calendar", "Calendar events and case/task deadlines will appear here.", true);
		Node calendarRoot = sceneManager.createCalendarView();
		sectionContent.getChildren().setAll(calendarRoot);
	}

	public void showSettingsView() {
		highlightNav(navSettingsButton);
		setSectionHeader("Settings", "Configure Shale preferences and system settings.", true);
		Node settingsRoot = sceneManager.createSettingsView();
		sectionContent.getChildren().setAll(settingsRoot);
	}

	public void showSearchResultsView(String query) {
		highlightNav(null);
		setSectionHeader("Search", "Results for: \"" + query + "\"", true);
		Node searchRoot = sceneManager.createSearchView(
				query,
				caseId -> sceneManager.openCaseProfile(caseId, "OVERVIEW"),
				sceneManager::openContactProfile,
				sceneManager::openOrganizationProfile,
				sceneManager::openUserProfile);
		sectionContent.getChildren().setAll(searchRoot);
	}

	public void showCaseProfileView(int caseId, String sectionKey) {
		highlightNav(navCasesButton);
		setSectionHeader("", "", false);
		Node caseRoot = sceneManager.createCaseView(caseId, sectionKey, sceneManager::openOrganizationProfile, sceneManager::openCasesListView);
		sectionContent.getChildren().setAll(caseRoot);
	}

	public void showOrganizationProfileView(int organizationId, Node organizationRoot) {
		highlightNav(navOrganizationsButton);
		setSectionHeader("", "", false);
		sectionContent.getChildren().setAll(organizationRoot);
	}

	public void showUserView(int userId, Node userRoot) {
		highlightNav(navTeamButton);
		setSectionHeader("", "", false);
		sectionContent.getChildren().setAll(userRoot);
	}

	public void showContactView(int contactId, Node contactRoot) {
		highlightNav(navContactsButton);
		setSectionHeader("", "", false);
		sectionContent.getChildren().setAll(contactRoot);
	}

	private void setSectionHeader(String title, String subtitle, boolean visible) {
		if (sectionTitleLabel != null) {
			sectionTitleLabel.setText(title == null ? "" : title);
		}
		if (sectionSubtitleLabel != null) {
			sectionSubtitleLabel.setText(subtitle == null ? "" : subtitle);
		}
		if (sectionHeaderBox != null) {
			sectionHeaderBox.setVisible(visible);
			sectionHeaderBox.setManaged(visible);
		}
	}

	public void updateBackButtonState(boolean canGoBack) {
		if (backButton != null) {
			backButton.setDisable(!canGoBack);
		}
	}

	private void styleNavigationButtons() {
		for (Button button : getNavigationButtons()) {
			NavButtonStyler.applyBaseStyle(button);
		}
	}

	private List<Button> getNavigationButtons() {
		return List.of(
				navMyShaleButton,
				navCasesButton,
				navContactsButton,
				navOrganizationsButton,
				navTeamButton,
				navReportsButton,
				navCalendarButton,
				navSettingsButton
		);
	}

	private void setSectionContentText(String text) {
		if (placeholderLabel == null) {
			placeholderLabel = new Label();
			sectionContent.getChildren().setAll(placeholderLabel);
		}
		placeholderLabel.setText(text);
		sectionContent.getChildren().setAll(placeholderLabel);
	}

	private void highlightNav(Button active) {
		if (navMyShaleButton == null)
			return;

		navMyShaleButton.setDisable(false);
		navCasesButton.setDisable(false);
		navContactsButton.setDisable(false);
		navOrganizationsButton.setDisable(false);
		navTeamButton.setDisable(false);
		navReportsButton.setDisable(false);
		navCalendarButton.setDisable(false);
		navSettingsButton.setDisable(false);

		NavButtonStyler.setActive(active, getNavigationButtons());
	}

	public void setUpdateLauncher(UiUpdateLauncher updateLauncher) {
		this.updateLauncher = updateLauncher;
		this.updateFlowCoordinator = new UpdateFlowCoordinator(updateLauncher, sceneManager::onUpdaterLaunchSucceeded);
	}

	private void refreshSessionLabel() {
		if (appState == null || userEmailLabel == null) {
			return;
		}
		String email = appState.getUserEmail();
		if (email != null && !email.isBlank()) {
			userEmailLabel.setText(email);
		}
	}

	private void bindNotificationShell() {
		if (notificationCenterService == null
				|| notificationBellButton == null
				|| notificationBannerHost == null
				|| notificationBannerLabel == null) {
			return;
		}

		notificationBellButton.textProperty().bind(
				Bindings.createStringBinding(
						() -> notificationCenterService.getUnreadCount() > 0
								? "🔔 " + notificationCenterService.getUnreadCount()
								: "🔔",
						notificationCenterService.unreadCountProperty()));

		notificationCenterService.unreadCountProperty().addListener((obs, oldValue, newValue) -> {
			if (newValue.intValue() > 0) {
				if (!notificationBellButton.getStyleClass().contains("notification-bell-button-unread")) {
					notificationBellButton.getStyleClass().add("notification-bell-button-unread");
				}
			} else {
				notificationBellButton.getStyleClass().remove("notification-bell-button-unread");
			}
		});
		if (notificationCenterService.getUnreadCount() > 0
				&& !notificationBellButton.getStyleClass().contains("notification-bell-button-unread")) {
			notificationBellButton.getStyleClass().add("notification-bell-button-unread");
		}

		notificationCenterService.activeBannerProperty().addListener((obs, oldValue, newValue) -> showBanner(newValue));
		showBanner(notificationCenterService.getActiveBanner().orElse(null));
	}

	private void showBanner(AppNotification bannerNotification) {
		boolean hasBanner = bannerNotification != null;
		notificationBannerHost.setVisible(hasBanner);
		notificationBannerHost.setManaged(hasBanner);
		if (hasBanner) {
			notificationBannerLabel.setText(bannerNotification.getTitle());
		}
	}
}
