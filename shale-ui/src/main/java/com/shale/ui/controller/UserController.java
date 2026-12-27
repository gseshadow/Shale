package com.shale.ui.controller;

import com.shale.contracts.*;

import com.shale.ui.util.ContactFieldFeedback;
import com.shale.core.validation.FieldValidationException;
import com.shale.contracts.ContactValues;
import com.shale.contracts.CaseRecords.CaseRow;
import com.shale.contracts.TaskRecords.AssignedUserTaskRow;
import com.shale.contracts.UserRecords.UserDetailRow;
import com.shale.contracts.UserRecords.UserProfileUpdateRequest;
import com.shale.ui.services.UserDetailService.RoleMembership;
import com.shale.ui.services.UserDetailService.RoleSnapshot;
import com.shale.core.dto.TaskDetailDto;
import com.shale.core.dto.TaskPriorityOptionDto;
import com.shale.core.dto.TaskStatusOptionDto;
import com.shale.core.model.CalendarEvent;
import com.shale.core.model.CalendarFeedCategory;
import com.shale.core.model.CalendarFeedItem;
import com.shale.core.model.CalendarFeedSourceFilter;
import com.shale.ui.component.ScheduleAgendaPane;
import com.shale.ui.component.factory.CaseCardFactory;
import com.shale.ui.component.factory.CaseCardFactory.CaseCardModel;
import com.shale.ui.component.dialog.AppDialogs;
import com.shale.ui.component.dialog.ContactPickerDialog;
import com.shale.ui.component.dialog.TaskDetailDialog;
import com.shale.ui.component.dialog.NewCalendarEventDialog;
import com.shale.ui.component.factory.TaskCardFactory;
import com.shale.ui.services.CalendarService;
import com.shale.ui.services.CaseTaskService;
import com.shale.ui.services.PhiReadAuditService;
import com.shale.ui.controller.support.CaseListFilterSortSupport;
import com.shale.ui.state.AppState;
import com.shale.ui.services.UiRuntimeBridge;
import com.shale.ui.services.LiveUpdateEvents;
import com.shale.ui.services.UserDetailService;
import com.shale.ui.util.PerfLog;
import com.shale.ui.util.ColorUtil;
import com.shale.ui.util.ReadOnlyTextDisplaySupport;
import com.shale.ui.util.ControlStyles;

import javafx.application.Platform;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class UserController {

	private static final Color DEFAULT_USER_COLOR = Color.WHITE;
	private static final String TASK_SORT_RECENT = "Recent";
	private static final String TASK_SORT_DUE_DATE = "Due Date";
	private static final String TASK_SORT_NAME = "Name";
	private static final String TASK_SORT_PRIORITY = "Priority";
	private static final String COLOR_SWATCH_BASE_STYLE = "-fx-min-width: 22px; -fx-pref-width: 22px; -fx-max-width: 22px; "
			+ "-fx-min-height: 22px; -fx-pref-height: 22px; -fx-max-height: 22px; "
			+ "-fx-background-radius: 11px; -fx-border-radius: 11px; "
			+ "-fx-border-color: rgba(0,0,0,0.18); -fx-border-width: 1px;";

	@FXML
	private Label userTitleLabel;
	@FXML
	private Label userSubtitleLabel;
	@FXML
	private Label userPermissionLabel;
	@FXML
	private Label errorLabel;
	@FXML
	private Button editButton;
	@FXML
	private Button saveButton;
	@FXML
	private Button cancelButton;
	@FXML
	private Button addRoleButton;
	@FXML
	private FlowPane rolesFlow;
	@FXML
	private Label rolesEmptyLabel;
	@FXML
	private VBox assignedCasesContainer;
	@FXML
	private Label assignedCasesEmptyLabel;
	@FXML
	private TextField assignedCasesSearchField;
	@FXML
	private ChoiceBox<String> assignedCasesSortChoice;
	@FXML
	private ScrollPane assignedCasesScroll;
	@FXML
	private VBox assignedTasksContainer;
	@FXML
	private Label assignedTasksEmptyLabel;
	@FXML
	private TextField assignedTasksSearchField;
	@FXML
	private ChoiceBox<String> assignedTasksSortChoice;
	@FXML
	private Button assignedTasksCompletedToggleButton;
	@FXML
	private ScrollPane assignedTasksScroll;
	@FXML
	private ScrollPane pageScroll;
	@FXML
	private FlowPane sectionsFlow;
	@FXML
	private VBox pageContent;
	@FXML
	private VBox userDetailsSection;
	@FXML
	private ScrollPane userDetailsScroll;
	@FXML
	private VBox tasksSection;
	@FXML
	private VBox casesSection;
	@FXML
	private VBox calendarSection;
	@FXML
	private Label userCalendarTitleLabel;
	@FXML
	private Button userCalendarNewEventButton;
	@FXML
	private Button userCalendarRefreshButton;
	@FXML
	private CheckBox userCalendarEventsLayerCheckBox;
	@FXML
	private CheckBox userCalendarTasksLayerCheckBox;
	@FXML
	private CheckBox userCalendarDeadlinesLayerCheckBox;
	@FXML
	private CheckBox userCalendarCaseDatesLayerCheckBox;
	@FXML
	private ScrollPane userCalendarScroll;
	@FXML
	private VBox userCalendarAgendaBox;
	@FXML
	private Label userCalendarStatusLabel;

	@FXML
	private Label displayNameValue;
	@FXML
	private Label firstNameValue;
	@FXML
	private Button editFirstNameButton;
	@FXML
	private TextField firstNameEditor;
	@FXML
	private Label lastNameValue;
	@FXML
	private Button editLastNameButton;
	@FXML
	private TextField lastNameEditor;
	@FXML
	private Label emailValue;
	@FXML
	private Button editEmailButton;
	@FXML
	private TextField emailEditor;
	@FXML
	private Label phoneValue;
	@FXML
	private Button editPhoneButton;
	@FXML
	private TextField phoneEditor;
	@FXML private TextField phoneExtensionEditor;
	@FXML private VBox phoneEditorContainer;
    @FXML private VBox emailEditorContainer;
	private String phoneBaselineInput, phoneBaselineExtension;
	@FXML
	private Label initialsValue;
	@FXML
	private Button editInitialsButton;
	@FXML
	private TextField initialsEditor;
	@FXML
	private HBox colorValueContainer;
	@FXML
	private Region colorPreview;
	@FXML
	private Label colorValue;
	@FXML
	private Button editColorButton;
	@FXML
	private HBox colorEditorContainer;
	@FXML
	private ColorPicker colorEditor;
	@FXML
	private Label colorEditorValue;

	private Integer userId;
	private UserDetailService userDetailService;
	private AppState appState;
	private UiRuntimeBridge runtimeBridge;
	private Consumer<Integer> onOpenCase;
	private java.util.function.BiConsumer<Integer, Long> onOpenCaseDates;
	private Consumer<Integer> onOpenUser;
	private CaseTaskService caseTaskService;
	private PhiReadAuditService phiReadAuditService;
	private CalendarService calendarService;
	private CaseCardFactory caseCardFactory;
	private TaskCardFactory taskCardFactory;
	private Consumer<UiRuntimeBridge.CaseUpdatedEvent> liveCaseUpdatedHandler;
	private Consumer<UiRuntimeBridge.EntityUpdatedEvent> casePresentationUpdatedHandler;
	private boolean liveSubscribed;
	private UserDetailRow currentUser;
	private List<RoleMembership> assignedRoles = List.of();
	private List<RoleMembership> assignableRoles = List.of();
	private RoleLoadState roleLoadState = RoleLoadState.IDLE;
	private List<CaseRow> assignedCases = List.of();
	private java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> assignedCaseCardDates = java.util.Map.of();
	private List<AssignedUserTaskRow> assignedTasks = List.of();
	private java.util.Map<Long, List<TaskCardFactory.AssignedUserModel>> assignedTaskUsers = java.util.Map.of();
	private java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> assignedTaskCaseDates = java.util.Map.of();
	private boolean showCompletedTasks;
	private long userLoadSequence;
	private long rolesRefreshSequence;
	private long assignedCasesRefreshSequence;
	private long assignedTasksRefreshSequence;
	private long assignedCasesRenderSequence;
	private long assignedTasksRenderSequence;
	private PauseTransition assignedCasesFilterDebounce;
	private PauseTransition assignedTasksFilterDebounce;
	private boolean editMode;
	private List<CalendarFeedItem> userCalendarItems = List.of();
	private CalendarFeedSourceFilter userCalendarSourceFilter = CalendarFeedSourceFilter.caseCalendarDefaults();
	private long userCalendarRefreshSequence;
	private ScheduleAgendaPane userScheduleAgendaPane;
	private boolean colorEditedInSession;
	private long pageLoadStartNanos;
	private UserDetailCache userDetailCache;
	private final AtomicBoolean taskDetailDialogInFlight = new AtomicBoolean(false);
	private static final double MIN_SECTION_HEIGHT = 320;
	private static final double WIDE_BREAKPOINT = 1420;
	private static final double MEDIUM_BREAKPOINT = 860;
	private static final double SECTION_GAP = 16;
	private static final double FLOW_HORIZONTAL_PADDING = 24;
	private static final double WIDE_DETAILS_WIDTH = 530;
	private static final double WIDE_TASKS_WIDTH = 380;
	private static final double WIDE_CASES_WIDTH = 460;
	private static final double WIDE_CALENDAR_WIDTH = 520;
	private static final int USER_CALENDAR_PAST_MONTHS = 12;
	private static final int USER_CALENDAR_UPCOMING_MONTHS = 24;
	private static final double MEDIUM_LIST_HEIGHT = 420;
	private static final double NARROW_LIST_HEIGHT = 360;
	private static final double SECTION_HEIGHT_PADDING = 36;

	private final ExecutorService dbExec = Executors.newSingleThreadExecutor(r ->
	{
		Thread t = new Thread(r, "user-detail-loader");
		t.setDaemon(true);
		return t;
	});

	public void init(int userId,
			UserDetailService userDetailService,
			AppState appState,
			UiRuntimeBridge runtimeBridge,
			Consumer<Integer> onOpenCase,
			java.util.function.BiConsumer<Integer, Long> onOpenCaseDates,
			Consumer<Integer> onOpenUser,
			CaseTaskService caseTaskService,
			PhiReadAuditService phiReadAuditService,
			CalendarService calendarService) {
		this.userId = userId;
		this.userDetailService = userDetailService;
		this.appState = appState;
		this.runtimeBridge = runtimeBridge;
		this.onOpenCase = onOpenCase;
		this.onOpenCaseDates = onOpenCaseDates;
		this.onOpenUser = onOpenUser == null ? id ->
		{
		} : onOpenUser;
		this.caseTaskService = caseTaskService;
		this.phiReadAuditService = phiReadAuditService;
		this.calendarService = calendarService;
		this.caseCardFactory = new CaseCardFactory(onOpenCase);
		this.taskCardFactory = new TaskCardFactory(
				this::openTask,
				this::onToggleAssignedTaskComplete,
				onOpenCase,
				this::onOpenUserFromTask);
		this.pageLoadStartNanos = PerfLog.start();
		PerfLog.log("NAV", "start", "page=user_view userId=" + userId);
		PerfLog.log("CTRL", "start", "controller=UserController page=user_view userId=" + userId);
		System.out.println("[TRACE ASSIGNED_CASES][UserController.init] selectedUserId=" + userId);
	}

	private javafx.util.Subscription roleVisibilitySubscription;
	private FirmWideRoleDefinitionRefresh.Subscription roleRefreshSubscription;

	private void setRoleRefreshActive(boolean active) {
		if (active && roleRefreshSubscription == null) {
			roleRefreshSubscription = FirmWideRoleDefinitionRefresh.subscribe(tenantId -> {
				if (currentUser != null && currentUser.shaleClientId() == tenantId) refreshRolesAsync();
			});
			if (currentUser != null) refreshRolesAsync();
		} else if (!active && roleRefreshSubscription != null) {
			roleRefreshSubscription.close();
			roleRefreshSubscription = null;
			rolesRefreshSequence++;
		}
	}

	@FXML
	private void initialize() {
		if (addRoleButton != null && roleVisibilitySubscription == null) {
			roleVisibilitySubscription = addRoleButton.sceneProperty()
					.flatMap(scene -> scene.windowProperty())
					.flatMap(window -> window.showingProperty())
					.orElse(false)
					.subscribe(showing -> setRoleRefreshActive(showing));
		}

		if (editButton != null) {
			editButton.setOnAction(e -> onEdit());
			setVisibleManaged(editButton, false);
		}
		initializeInlineEditButtons();
        if(phoneEditorContainer!=null)phoneEditorContainer.getChildren().add(ContactFieldFeedback.phone(phoneEditor,phoneExtensionEditor,false,this::profilePhoneRetained));
        if(emailEditorContainer!=null)emailEditorContainer.getChildren().add(ContactFieldFeedback.email(emailEditor,true,()->currentUser!=null&&Objects.equals(emailEditor.getText(),safeText(currentUser.email()))));
        if(phoneEditorContainer!=null)ContactFieldFeedback.trackSummary(phoneEditorContainer,errorLabel);
        if(emailEditorContainer!=null)ContactFieldFeedback.trackSummary(emailEditorContainer,errorLabel);
        if(phoneExtensionEditor!=null)ControlStyles.formControl(phoneExtensionEditor);
		if (saveButton != null) {
			saveButton.setOnAction(e -> onSave());
		}
		if (cancelButton != null) {
			cancelButton.setOnAction(e -> onCancel());
		}
		if (addRoleButton != null) {
			addRoleButton.setOnAction(e -> onAddRole());
		}
		initializeAssignedCaseControls();
		initializeAssignedTaskControls();
		initializeUserCalendarControls();
		configureColorEditor();
		configureResponsiveSectionSizing();

		setEditMode(false);
		wireLiveRefreshLifecycle();
		Platform.runLater(this::loadUser);
	}

	private void initializeAssignedCaseControls() {
		assignedCasesFilterDebounce = new PauseTransition(Duration.millis(180));
		assignedCasesFilterDebounce.setOnFinished(e -> renderAssignedCases());
		CaseListFilterSortSupport.initializeControls(assignedCasesSearchField, assignedCasesSortChoice, () ->
		{
			long filterStartNanos = PerfLog.start();
			long generation = ++assignedCasesRenderSequence;
			PerfLog.log("FILTER", "start", "panel=assigned_cases page=user_view userId=" + (currentUser == null ? null : currentUser.id())
					+ " queryLength=" + normalizedAssignedCaseQuery().length() + " generation=" + generation);
			assignedCasesFilterDebounce.playFromStart();
			PerfLog.logDone("FILTER", "panel=assigned_cases page=user_view debounceScheduled=true generation=" + generation, filterStartNanos);
		});
	}

	private void initializeInlineEditButtons() {
		configureTextEditButton(editFirstNameButton, "First Name", UserField.FIRST_NAME);
		configureTextEditButton(editLastNameButton, "Last Name", UserField.LAST_NAME);
		configureTextEditButton(editEmailButton, "Email", UserField.EMAIL);
		configureTextEditButton(editPhoneButton, "Phone", UserField.PHONE);
		configureTextEditButton(editInitialsButton, "Initials", UserField.INITIALS);
		configureInlineEditButton(editColorButton, "Color", () -> showUserColorDialog(editColorButton));
	}

	private void configureTextEditButton(Button button, String fieldLabel, UserField field) {
		configureInlineEditButton(button, fieldLabel, () -> showUserTextFieldDialog(
				"Edit " + fieldLabel,
				fieldLabel,
				field.value(currentUser),
				button,
				value -> saveSingleUserField(field, value)));
	}

	private void configureInlineEditButton(Button button, String fieldLabel, Runnable editAction) {
		if (button == null) {
			return;
		}
		button.setTooltip(new Tooltip("Edit " + fieldLabel));
		button.setOnAction(e ->
		{
			if (!canEditCurrentUser()) {
				setError("You do not have permission to edit this user.");
				return;
			}
			if (currentUser == null) {
				setError("User details are unavailable.");
				return;
			}
			clearError();
			if (editAction != null) {
				editAction.run();
			}
		});
	}

	private void configureResponsiveSectionSizing() {
		if (pageScroll == null || sectionsFlow == null || userDetailsSection == null || tasksSection == null || casesSection == null || calendarSection == null) {
			return;
		}
		pageScroll.setFitToWidth(true);
		pageScroll.setFitToHeight(false);
		pageScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		pageScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
		sectionsFlow.setPrefWrapLength(WIDE_BREAKPOINT);
		pageScroll.viewportBoundsProperty().addListener((obs, oldBounds, newBounds) -> applyResponsiveSectionSizing());
		pageScroll.widthProperty().addListener((obs, oldWidth, newWidth) -> applyResponsiveSectionSizing());
		pageScroll.heightProperty().addListener((obs, oldHeight, newHeight) -> applyResponsiveSectionSizing());
		Platform.runLater(this::applyResponsiveSectionSizing);
	}

	private void applyResponsiveSectionSizing() {
		if (pageScroll == null || sectionsFlow == null) {
			return;
		}
		double viewportWidth = pageScroll.getViewportBounds() == null ? 0 : pageScroll.getViewportBounds().getWidth();
		if (viewportWidth <= 0) {
			viewportWidth = pageScroll.getWidth();
		}
		double viewportHeight = pageScroll.getViewportBounds() == null ? 0 : pageScroll.getViewportBounds().getHeight();
		if (viewportWidth <= 0) {
			return;
		}

		double contentWidth = Math.max(0, viewportWidth - FLOW_HORIZONTAL_PADDING);
		sectionsFlow.setPrefWrapLength(contentWidth);
		if (pageContent != null) {
			pageContent.setMinWidth(viewportWidth);
			pageContent.setPrefWidth(viewportWidth);
		}

		if (contentWidth >= WIDE_BREAKPOINT) {
			applyWideLayout(viewportHeight);
		} else if (contentWidth >= MEDIUM_BREAKPOINT) {
			applyMediumLayout(contentWidth);
		} else {
			applyNarrowLayout(contentWidth);
		}
	}

	private void applyWideLayout(double viewportHeight) {
		double targetHeight = Math.max(MIN_SECTION_HEIGHT, viewportHeight <= 0 ? MIN_SECTION_HEIGHT : viewportHeight - SECTION_HEIGHT_PADDING);
		applySectionSize(userDetailsSection, WIDE_DETAILS_WIDTH, targetHeight);
		applySectionSize(tasksSection, WIDE_TASKS_WIDTH, targetHeight);
		applySectionSize(casesSection, WIDE_CASES_WIDTH, targetHeight);
		applySectionSize(calendarSection, WIDE_CALENDAR_WIDTH, targetHeight);
	}

	private void applyMediumLayout(double contentWidth) {
		double halfWidth = Math.max(280, (contentWidth - SECTION_GAP) / 2);
		applySectionSize(userDetailsSection, halfWidth, Region.USE_COMPUTED_SIZE);
		applySectionSize(tasksSection, halfWidth, MEDIUM_LIST_HEIGHT);
		applySectionSize(casesSection, contentWidth, MEDIUM_LIST_HEIGHT);
		applySectionSize(calendarSection, contentWidth, MEDIUM_LIST_HEIGHT);
	}

	private void applyNarrowLayout(double contentWidth) {
		double sectionWidth = Math.max(260, contentWidth);
		applySectionSize(userDetailsSection, sectionWidth, Region.USE_COMPUTED_SIZE);
		applySectionSize(tasksSection, sectionWidth, NARROW_LIST_HEIGHT);
		applySectionSize(casesSection, sectionWidth, NARROW_LIST_HEIGHT);
		applySectionSize(calendarSection, sectionWidth, NARROW_LIST_HEIGHT);
	}

	private void applySectionSize(Region section, double width, double prefHeight) {
		if (section == null) {
			return;
		}
		section.setMinWidth(Math.min(width, section == userDetailsSection ? 260 : 280));
		section.setPrefWidth(width);
		section.setMaxWidth(width);
		section.setMinHeight(MIN_SECTION_HEIGHT);
		section.setPrefHeight(prefHeight);
		section.setMaxHeight(Double.MAX_VALUE);
		VBox.setVgrow(section, prefHeight == Region.USE_COMPUTED_SIZE ? Priority.NEVER : Priority.ALWAYS);
	}

	private void wireLiveRefreshLifecycle() {
		if (assignedCasesContainer == null) {
			return;
		}
		assignedCasesContainer.sceneProperty().addListener((obs, oldScene, newScene) ->
		{
			if (newScene == null) {
				unsubscribeLiveCaseUpdates();
			} else {
				subscribeLiveCaseUpdates();
			}
		});
		subscribeLiveCaseUpdates();
	}

	private void subscribeLiveCaseUpdates() {
		if (runtimeBridge == null || liveSubscribed) {
			return;
		}
		liveCaseUpdatedHandler = this::handleLiveCaseUpdatedEvent;
		runtimeBridge.subscribeCaseUpdated(liveCaseUpdatedHandler);
		casePresentationUpdatedHandler = event -> {
			if (event != null && currentUser != null && LiveUpdateEvents.ENTITY_CASE_DATE_PRESENTATION.equals(event.entityType())
					&& event.shaleClientId() == currentUser.shaleClientId()) {
				Object purpose=event.patch()==null?null:event.patch().get("purpose");
				if (com.shale.core.model.CaseDatePresentationPurpose.CASE_CARD.name().equals(String.valueOf(purpose))) Platform.runLater(this::refreshAssignedCasesAsync);
			}
		};
		runtimeBridge.subscribeEntityUpdated(casePresentationUpdatedHandler);
		liveSubscribed = true;
	}

	private void unsubscribeLiveCaseUpdates() {
		if (!liveSubscribed || runtimeBridge == null || liveCaseUpdatedHandler == null) {
			return;
		}
		runtimeBridge.unsubscribeCaseUpdated(liveCaseUpdatedHandler);
		if (casePresentationUpdatedHandler != null) runtimeBridge.unsubscribeEntityUpdated(casePresentationUpdatedHandler);
		liveSubscribed = false;
	}

	private void handleLiveCaseUpdatedEvent(UiRuntimeBridge.CaseUpdatedEvent event) {
		if (event == null || currentUser == null) {
			return;
		}
		String mine = runtimeBridge == null ? "" : runtimeBridge.getClientInstanceId();
		if (!mine.isBlank() && mine.equals(event.clientInstanceId())) {
			return;
		}
		Integer currentShaleClientId = appState == null ? null : appState.getShaleClientId();
		if (currentShaleClientId == null || currentShaleClientId <= 0 || event.shaleClientId() != currentShaleClientId) {
			return;
		}
		invalidateAssignedCasesCache();
		refreshAssignedCasesAsync();
	}

	private void loadUser() {
		final long requestId = ++userLoadSequence;
		if (userDetailService == null || userId == null || userId <= 0) {
			setError("User view is not configured.");
			return;
		}
		Integer shaleClientId = appState == null ? null : appState.getShaleClientId();
		if (shaleClientId == null || shaleClientId <= 0) {
			setError("No tenant is selected.");
			return;
		}

		setBusy(true);
		dbExec.submit(() ->
		{
			try {
				long daoStartNanos = PerfLog.start();
				PerfLog.log("DAO", "start", "method=loadUser page=user_view userId=" + userId + " organizationId=" + shaleClientId);
				UserDetailRow loaded = userDetailService.loadUser(userId, shaleClientId);
				PerfLog.logDone("DAO", "method=loadUser page=user_view userId=" + userId + " organizationId=" + shaleClientId + " rows=" + (loaded == null ? 0 : 1), daoStartNanos);
				Platform.runLater(() ->
				{
					if (requestId != userLoadSequence) {
						PerfLog.log("CTRL", "stale", "controller=UserController page=user_view userId=" + userId + " requestId=" + requestId + " activeRequestId="
								+ userLoadSequence);
						return;
					}
					setBusy(false);
					if (loaded == null) {
						setError("User not found.");
						return;
					}
					currentUser = loaded;
					userDetailCache = new UserDetailCache(loaded.id(), loaded.shaleClientId());
					resetAssignedCaseControls();
					resetAssignedTaskControls();
					renderFromCurrent();
					setEditMode(false);
					clearError();
					refreshRolesAsync();
					refreshAssignedCasesAsync();
					refreshAssignedTasksAsync();
					resetAndLoadUserCalendar();
					PerfLog.logDone("NAV", "ready page=user_view userId=" + userId, pageLoadStartNanos);
				});
			} catch (Exception ex) {
				Platform.runLater(() ->
				{
					setBusy(false);
					setError("Failed to load user details.");
				});
			}
		});
	}

	private void refreshRolesAsync() {
		if (userDetailService == null || currentUser == null || appState == null || appState.getUserId() == null) {
			assignedRoles = List.of(); assignableRoles = List.of(); roleLoadState = RoleLoadState.ERROR; renderRoles(); return;
		}
		final UserDetailRow target = currentUser;
		final int actorUserId = appState.getUserId();
		final long requestId = ++rolesRefreshSequence;
		roleLoadState = RoleLoadState.LOADING; renderRoles();
		dbExec.submit(() -> {
			try {
				RoleSnapshot loaded = userDetailService.loadFirmWideRoles(target, actorUserId, isAdminViewer());
				Platform.runLater(() -> {
					if (!isCurrentRoleRequest(requestId, target)) return;
					assignedRoles = loaded.assigned(); assignableRoles = loaded.available(); roleLoadState = RoleLoadState.LOADED;
					clearError(); renderRoles();
				});
			} catch (Exception ex) {
				Platform.runLater(() -> {
					if (!isCurrentRoleRequest(requestId, target)) return;
					assignedRoles = List.of(); assignableRoles = List.of(); roleLoadState = RoleLoadState.ERROR;
					renderRoles(); setError("Failed to load roles for this user. Select Retry to try again.");
				});
			}
		});
	}

	private boolean isCurrentRoleRequest(long requestId, UserDetailRow target) {
		return requestId == rolesRefreshSequence && currentUser != null && currentUser.id() == target.id()
				&& currentUser.shaleClientId() == target.shaleClientId();
	}

	private void refreshAssignedCasesAsync() {
		if (userDetailService == null || currentUser == null) {
			assignedCases = List.of();
			System.out.println("[TRACE ASSIGNED_CASES][UserController.refreshAssignedCasesAsync] "
					+ "userDetailServiceOrCurrentUserMissing=true");
			renderAssignedCases();
			return;
		}
		final int targetUserId = currentUser.id();
		final int targetShaleClientId = currentUser.shaleClientId();
		if (userDetailCache != null && userDetailCache.matches(targetUserId, targetShaleClientId) && userDetailCache.assignedCases != null) {
			assignedCases = userDetailCache.assignedCases;
			PerfLog.log("CACHE", "hit", "panel=assigned_cases page=user_view userId=" + targetUserId + " rows=" + assignedCases.size());
			renderAssignedCases();
		}
		final long requestId = ++assignedCasesRefreshSequence;
		final String targetUserName = safeText(currentUser.displayName());
		final String targetUserEmail = safeText(currentUser.email());
		System.out.println("[TRACE ASSIGNED_CASES][UserController.refreshAssignedCasesAsync] "
				+ "requestId=" + requestId
				+ " selectedUserId=" + targetUserId
				+ " selectedUserName=\"" + targetUserName + "\""
				+ " selectedUserEmail=\"" + targetUserEmail + "\"");
		dbExec.submit(() ->
		{
			try {
				long assignedCasesStartNanos = PerfLog.start();
				PerfLog.log("DAO", "start", "method=loadAssignedCases page=user_view userId=" + targetUserId);
				List<CaseRow> loaded = userDetailService.loadAssignedCases(targetShaleClientId, targetUserId);
				var loadedCardDates = userDetailService.loadAssignedCaseCardDates(targetShaleClientId,
						appState.getUserId(), loaded == null ? List.of() : loaded);
				PerfLog.logDone("DAO", "method=loadAssignedCases page=user_view userId=" + targetUserId + " rows=" + (loaded == null ? 0 : loaded.size()), assignedCasesStartNanos);
				Platform.runLater(() ->
				{
					if (requestId != assignedCasesRefreshSequence || currentUser == null
                            || currentUser.id() != targetUserId || currentUser.shaleClientId() != targetShaleClientId) {
						System.out.println("[TRACE ASSIGNED_CASES][UserController.refreshAssignedCasesAsync] "
								+ "requestId=" + requestId
								+ " selectedUserId=" + targetUserId
								+ " staleResultDiscard=true");
						return;
					}
					assignedCases = loaded == null ? List.of() : List.copyOf(loaded);
					assignedCaseCardDates = loadedCardDates;
					if (userDetailCache != null && userDetailCache.matches(targetUserId, targetShaleClientId)) {
						userDetailCache.assignedCases = assignedCases;
					}
					System.out.println("[TRACE ASSIGNED_CASES][UserController.refreshAssignedCasesAsync] "
							+ "requestId=" + requestId
							+ " selectedUserId=" + targetUserId
							+ " controllerRowsReceived=" + assignedCases.size()
							+ " asyncRefreshReplacement=true"
							+ " staleResultDiscard=false");
					renderAssignedCases();
				});
			} catch (Exception ex) {
				Platform.runLater(() ->
				{
					System.err.println("[TRACE ASSIGNED_CASES][UserController.refreshAssignedCasesAsync] "
							+ "requestId=" + requestId
							+ " selectedUserId=" + targetUserId
							+ " controllerException=" + ex.getMessage());
					ex.printStackTrace(System.err);
					assignedCases = List.of();
					renderAssignedCases();
					setError("Failed to load assigned cases for this user.");
				});
			}
		});
	}

	private void refreshAssignedTasksAsync() {
		if (userDetailService == null || currentUser == null || appState == null) {
			assignedTasks = List.of();
			assignedTaskUsers = java.util.Map.of();
			renderAssignedTasks();
			return;
		}
		Integer shaleClientId = appState.getShaleClientId();
		if (shaleClientId == null || shaleClientId <= 0) {
			assignedTasks = List.of();
			assignedTaskUsers = java.util.Map.of();
			renderAssignedTasks();
			return;
		}
		final int targetUserId = currentUser.id();
		final int tenantId = shaleClientId;
		if (userDetailCache != null && userDetailCache.matches(targetUserId, tenantId) && userDetailCache.assignedTasks != null) {
			assignedTasks = userDetailCache.assignedTasks;
			assignedTaskUsers = userDetailCache.assignedTaskUsers == null ? java.util.Map.of() : userDetailCache.assignedTaskUsers;
			PerfLog.log("CACHE", "hit", "panel=assigned_tasks page=user_view userId=" + targetUserId + " organizationId=" + tenantId + " rows=" + assignedTasks.size());
			renderAssignedTasks();
		}
		final long requestId = ++assignedTasksRefreshSequence;
		dbExec.submit(() ->
		{
			try {
				long assignedTasksStartNanos = PerfLog.start();
				PerfLog.log("DAO", "start", "method=loadAssignedTasks page=user_view userId=" + targetUserId + " organizationId=" + tenantId);
				List<AssignedUserTaskRow> loaded = userDetailService.loadAssignedTasks(tenantId, targetUserId);
				var loadedCaseDates = userDetailService.loadCaseCardDates(tenantId, appState.getUserId(),
						(loaded == null ? List.<AssignedUserTaskRow>of() : loaded).stream().map(AssignedUserTaskRow::caseId)
								.filter(java.util.Objects::nonNull).distinct().toList());
				PerfLog.logDone("DAO", "method=loadAssignedTasks page=user_view userId=" + targetUserId + " organizationId=" + tenantId + " rows=" + (loaded == null ? 0
						: loaded.size()), assignedTasksStartNanos);
				List<Long> taskIds = (loaded == null ? List.<AssignedUserTaskRow>of() : loaded).stream()
						.map(AssignedUserTaskRow::taskId)
						.toList();
				long assignedTaskUsersStartNanos = PerfLog.start();
				PerfLog.log("DAO", "start", "method=loadAssignedUsersForTasks page=user_view userId=" + targetUserId + " organizationId=" + tenantId);
				java.util.Map<Long, List<TaskCardFactory.AssignedUserModel>> usersByTask = caseTaskService == null
						? userDetailService.taskAssignees().stream().collect(java.util.stream.Collectors.groupingBy(
                            com.shale.contracts.TaskRecords.TaskAssignedTaskUserRow::taskId,
                            java.util.stream.Collectors.mapping(r->new TaskCardFactory.AssignedUserModel(r.userId(),r.displayName(),r.color()),java.util.stream.Collectors.toList())))
                        : caseTaskService.loadAssignedUsersForTasks(taskIds, tenantId).stream()
								.collect(java.util.stream.Collectors.groupingBy(
										CaseTaskService.TaskAssignedUsersByTask::taskId,
										java.util.stream.Collectors.mapping(
												row -> new TaskCardFactory.AssignedUserModel(
														row.userId(),
														row.displayName(),
														row.color()),
												java.util.stream.Collectors.toList())));
				PerfLog.logDone("DAO", "method=loadAssignedUsersForTasks page=user_view userId=" + targetUserId + " organizationId=" + tenantId + " rows=" + usersByTask.size(),
						assignedTaskUsersStartNanos);
				Platform.runLater(() ->
				{
					if (requestId != assignedTasksRefreshSequence || currentUser == null || currentUser.id() != targetUserId) {
						return;
					}
					assignedTasks = loaded == null ? List.of() : List.copyOf(loaded);
					assignedTaskUsers = usersByTask;
					assignedTaskCaseDates = loadedCaseDates;
					if (userDetailCache != null && userDetailCache.matches(targetUserId, tenantId)) {
						userDetailCache.assignedTasks = assignedTasks;
						userDetailCache.assignedTaskUsers = assignedTaskUsers;
					}
					renderAssignedTasks();
				});
			} catch (Exception ex) {
				Platform.runLater(() ->
				{
					assignedTasks = List.of();
					assignedTaskUsers = java.util.Map.of();
					renderAssignedTasks();
					setError("Failed to load assigned tasks for this user.");
				});
			}
		});
	}

    private record ScheduleUser(int tenant,int id,String displayName,String color) {}
    private ScheduleUser workspaceUser;
    private Consumer<Long> workspaceTask;

    private ScheduleUser scheduleUser() {
        if(workspaceUser!=null) return workspaceUser;
        return currentUser==null ? null : new ScheduleUser(currentUser.shaleClientId(),currentUser.id(),
                currentUser.displayName(),currentUser.color());
    }

    /** Reuse the employee profile's existing schedule without starting the other profile loaders. */
    public VBox attachSchedule(AppState state,com.shale.contracts.CalendarWorkspace remote,int employee,
                               Consumer<Integer> openCase,Consumer<Long> openTask,
                               java.util.function.BiConsumer<Integer,Long> openDate) {
        this.appState=state;
        this.calendarService=new CalendarService(remote);
        this.workspaceTask=openTask;
        this.onOpenCase=openCase;
        this.onOpenCaseDates=openDate;
        userScheduleAgendaPane=new ScheduleAgendaPane(userCalendarAgendaBox,userCalendarStatusLabel,
                new ScheduleAgendaPane.ClickHandlers(this::openUserCalendarEventEditor,this::openTaskFromCalendar,
                        this::openCaseFromCalendar,openDate));
        if(calendarSection.getParent() instanceof javafx.scene.layout.Pane parent)
            parent.getChildren().remove(calendarSection);
        calendarSection.setVisible(true);
        calendarSection.setManaged(true);
        userCalendarNewEventButton.setDisable(true);
        showUserCalendarMessage("Loading calendar…");
        int tenant=state.getShaleClientId();
        dbExec.submit(()->{
            try {
                var user=remote.employees().stream().filter(r->r.id()==employee).findFirst().orElseThrow();
                Platform.runLater(()->{
                    if(dbExec.isShutdown()) return;
                    workspaceUser=new ScheduleUser(tenant,employee,user.displayName(),user.color());
                    userCalendarNewEventButton.setDisable(false);
                    resetAndLoadUserCalendar();
                });
            } catch(RuntimeException unavailable) {
                Platform.runLater(()->{ if(!dbExec.isShutdown()) showUserCalendarMessage("Calendar is unavailable."); });
            }
        });
        return calendarSection;
    }

    private java.util.function.BiConsumer<Long,Boolean> workspaceComplete;
    public void workspaceTasks(Consumer<Long> open,java.util.function.BiConsumer<Long,Boolean> toggle){
        workspaceTask=open;
        workspaceComplete=toggle;
    }
    public void refreshWorkspaceAccess() {
        if(currentUser!=null && !dbExec.isShutdown()) {
            refreshActionVisibility();
            refreshRolesAsync();
        }
    }
    public void refreshWorkspaceTasks() {
        if(currentUser!=null && !dbExec.isShutdown()) refreshAssignedTasksAsync();
    }
    public void disposeSchedule() {
        userLoadSequence++;
        rolesRefreshSequence++;
        assignedTasksRefreshSequence++;
        assignedCasesRefreshSequence++;
        assignedTasksRenderSequence++;
        assignedCasesRenderSequence++;
        unsubscribeLiveCaseUpdates();
        if(roleVisibilitySubscription!=null)roleVisibilitySubscription.unsubscribe();
        setRoleRefreshActive(false);
        userCalendarRefreshSequence++;
        workspaceUser=null;
        dbExec.shutdownNow();
    }

    private void initializeUserCalendarControls() {
		setUserCalendarLayerDefaults();
		if (userCalendarAgendaBox != null) {
			userScheduleAgendaPane = new ScheduleAgendaPane(userCalendarAgendaBox, userCalendarStatusLabel,
					new ScheduleAgendaPane.ClickHandlers(this::openUserCalendarEventEditor, this::openTaskFromCalendar, this::openCaseFromCalendar, onOpenCaseDates));
		}
		List<CheckBox> boxes = List.of(userCalendarEventsLayerCheckBox, userCalendarTasksLayerCheckBox,
				userCalendarDeadlinesLayerCheckBox, userCalendarCaseDatesLayerCheckBox).stream().filter(Objects::nonNull).toList();
		for (CheckBox box : boxes) {
			box.selectedProperty().addListener((obs, oldValue, newValue) ->
			{
				updateUserCalendarSourceFilterFromControls();
				renderUserCalendar(false);
			});
		}
		if (userCalendarRefreshButton != null)
			userCalendarRefreshButton.setOnAction(e -> loadUserCalendarAsync(true));
		if (userCalendarNewEventButton != null)
			userCalendarNewEventButton.setOnAction(e -> onUserCalendarNewEvent());
	}

	private void setUserCalendarLayerDefaults() {
		if (userCalendarEventsLayerCheckBox != null)
			userCalendarEventsLayerCheckBox.setSelected(true);
		if (userCalendarTasksLayerCheckBox != null)
			userCalendarTasksLayerCheckBox.setSelected(true);
		if (userCalendarDeadlinesLayerCheckBox != null)
			userCalendarDeadlinesLayerCheckBox.setSelected(true);
		if (userCalendarCaseDatesLayerCheckBox != null)
			userCalendarCaseDatesLayerCheckBox.setSelected(true);
		userCalendarSourceFilter = CalendarFeedSourceFilter.caseCalendarDefaults();
	}

	private void updateUserCalendarSourceFilterFromControls() {
		EnumSet<CalendarFeedCategory> enabled = EnumSet.noneOf(CalendarFeedCategory.class);
		if (userCalendarEventsLayerCheckBox == null || userCalendarEventsLayerCheckBox.isSelected())
			enabled.add(CalendarFeedCategory.CALENDAR_EVENTS);
		if (userCalendarTasksLayerCheckBox == null || userCalendarTasksLayerCheckBox.isSelected())
			enabled.add(CalendarFeedCategory.TASKS);
		if (userCalendarDeadlinesLayerCheckBox == null || userCalendarDeadlinesLayerCheckBox.isSelected())
			enabled.add(CalendarFeedCategory.CASE_DEADLINES);
		if (userCalendarCaseDatesLayerCheckBox == null || userCalendarCaseDatesLayerCheckBox.isSelected())
			enabled.add(CalendarFeedCategory.OTHER_CASE_DATES);
		userCalendarSourceFilter = new CalendarFeedSourceFilter(enabled);
	}

	private void resetAndLoadUserCalendar() {
		userCalendarItems = List.of();
		setUserCalendarLayerDefaults();
		if (userCalendarScroll != null)
			userCalendarScroll.setVvalue(0.0);
		loadUserCalendarAsync(true);
	}

	private void loadUserCalendarAsync(boolean resetScroll) {
		if (calendarService == null || appState == null || scheduleUser()==null) {
			showUserCalendarMessage("Calendar is unavailable.");
			return;
		}
		Integer tenantId = appState.getShaleClientId();
		if (tenantId == null || tenantId <= 0 || tenantId != scheduleUser().tenant()) {
			showUserCalendarMessage("Calendar is unavailable because no tenant is selected.");
			return;
		}
		final int targetUserId = scheduleUser().id();
		final int targetTenantId = tenantId;
		final long requestId = ++userCalendarRefreshSequence;
		LocalDate today = LocalDate.now();
		LocalDateTime start = today.minusMonths(USER_CALENDAR_PAST_MONTHS).atStartOfDay();
		LocalDateTime end = today.plusMonths(USER_CALENDAR_UPCOMING_MONTHS).plusDays(1).atStartOfDay();
		showUserCalendarMessage("Loading calendar…");
		dbExec.submit(() ->
		{
			try {
				List<CalendarFeedItem> loaded = calendarService.listCalendarFeedForUserSchedule(targetTenantId, start, end, targetUserId);
				Platform.runLater(() ->
				{
					if (requestId != userCalendarRefreshSequence || scheduleUser()==null || scheduleUser().id() != targetUserId)
						return;
					userCalendarItems = loaded == null ? List.of() : List.copyOf(loaded);
					renderUserCalendar(resetScroll);
				});
			} catch (RuntimeException ex) {
				Platform.runLater(() ->
				{
					if (requestId == userCalendarRefreshSequence)
						showUserCalendarMessage("Failed to load user schedule.");
				});
			}
		});
	}

	private void renderUserCalendar(boolean resetScroll) {
		if (userCalendarTitleLabel != null)
			userCalendarTitleLabel.setText((scheduleUser()==null ? "User" : safeText(scheduleUser().displayName())) + "'s Schedule");
		if (userScheduleAgendaPane == null)
			return;
		userScheduleAgendaPane.render(userCalendarItems, userCalendarSourceFilter,
				"No user schedule layers selected.",
				"No shared or user calendar items in this range.",
				"No upcoming schedule items.");
		if (resetScroll && userCalendarScroll != null)
			userCalendarScroll.setVvalue(0.0);
	}

	private void showUserCalendarMessage(String message) {
		if (userScheduleAgendaPane != null)
			userScheduleAgendaPane.showMessage(message);
	}

	private void openTaskFromCalendar(Long taskId) {
        if(workspaceTask!=null) { workspaceTask.accept(taskId); return; }
		openTask(taskId);
		loadUserCalendarAsync(false);
	}

	private void openCaseFromCalendar(Integer caseId) {
		if (caseId != null && caseId > 0 && onOpenCase != null)
			onOpenCase.accept(caseId);
	}

	private void onUserCalendarNewEvent() {
		if (calendarService == null || appState == null || scheduleUser()==null)
			return;
		Integer tenantId = appState.getShaleClientId();
		if (tenantId == null || tenantId <= 0)
			return;
		final int viewedUserId = scheduleUser().id();
		final String viewedName = safeText(scheduleUser().displayName());
		final String viewedColor = scheduleUser().color();
		dbExec.submit(() ->
		{
			try {
				var eventTypes = calendarService.listEffectiveEventTypes(tenantId);
				Platform.runLater(() -> NewCalendarEventDialog.showAndWait(taskDialogOwner(), eventTypes, LocalDate.now(), List.of(),
						List.of(new NewCalendarEventDialog.AssignedUserOption(viewedUserId, viewedName, viewedColor))).ifPresent(value ->
						{
							LocalDateTime startsAt = value.allDay() ? value.date().atStartOfDay() : value.date().atTime(value.startTime());
							LocalDateTime endsAt = value.allDay() ? null : startsAt.plusMinutes(value.durationMinutes());
							CalendarEvent event = new CalendarEvent(null, tenantId, value.calendarEventTypeId(), value.caseId(), null, value.title(), value.description(), startsAt,
									endsAt, value.allDay(), "MANUAL", null, null, value.assignedToUserId(), false, false, appState.getUserId(), null, null);
							dbExec.submit(() ->
							{
								calendarService.createEvent(event);
								Platform.runLater(() -> loadUserCalendarAsync(false));
							});
						}));
			} catch (RuntimeException ex) {
				Platform.runLater(() -> showUserCalendarMessage("Unable to open the event dialog."));
			}
		});
	}

	private void openUserCalendarEventEditor(int eventId) {
		if (calendarService == null || appState == null)
			return;
		Integer tenantId = appState.getShaleClientId();
		if (tenantId == null || tenantId <= 0)
			return;
		dbExec.submit(() ->
		{
			try {
				CalendarEvent event = calendarService.getEventById(eventId, tenantId);
				if (event == null)
					return;
				var types = calendarService.listEffectiveEventTypes(tenantId);
				var initial = new NewCalendarEventDialog.CreateCalendarEventInput(event.title(), event.calendarEventTypeId(), event.startsAt().toLocalDate(), event.allDay(), event
						.allDay() ? null : event.startsAt().toLocalTime(), 60, event.description(), event.caseId(), event.assignedToUserId());
				Platform.runLater(() -> NewCalendarEventDialog.showEditDialog(taskDialogOwner(), types, initial, input ->
				{
					LocalDateTime startsAt = input.allDay() ? input.date().atStartOfDay() : input.date().atTime(input.startTime());
					LocalDateTime endsAt = input.allDay() ? null : startsAt.plusMinutes(input.durationMinutes());
					calendarService.updateEvent(new CalendarEvent(event.calendarEventId(), event.shaleClientId(), input.calendarEventTypeId(), input.caseId(), event.taskId(), input
							.title(), input.description(), startsAt, endsAt, input.allDay(), event.sourceType(), event.sourceField(), event.sourceId(), input.assignedToUserId(),
							event.completed(), event.cancelled(), appState.getUserId(), event.createdAt(), event.updatedAt()));
					loadUserCalendarAsync(false);
					return null;
				}, () ->
				{
					calendarService.deleteCalendarEvent(event.calendarEventId(), tenantId);
					loadUserCalendarAsync(false);
					return null;
				}, null, null, List.of(), List.of(new NewCalendarEventDialog.AssignedUserOption(event.assignedToUserId(), event.assignedToUserId() == null ? "Shared"
						: safeText(event.title()), null))));
			} catch (RuntimeException ex) {
				Platform.runLater(() -> showUserCalendarMessage("Unable to open this event."));
			}
		});
	}

	private void onEdit() {
		if (!canEditCurrentUser()) {
			setError("You do not have permission to edit this user.");
			return;
		}
		if (currentUser == null) {
			setError("User details are unavailable.");
			return;
		}
		writeEditorsFromCurrent();
		setEditMode(true);
		clearError();
	}

	private void onCancel() {
		if (currentUser != null) {
			writeEditorsFromCurrent();
			renderFromCurrent();
		}
		setEditMode(false);
		clearError();
	}

	private void onSave() {
		if (!canEditCurrentUser()) {
			setError("You do not have permission to save changes for this user.");
			return;
		}
		if (currentUser == null || userDetailService == null) {
			setError("User details are unavailable.");
			return;
		}

        try {
        if(emailEditor!=null&&!Objects.equals(safeText(currentUser.email()),emailEditor.getText()))ContactValues.INSTANCE.email(emailEditor.getText(),true,"email");
		UserProfileUpdateRequest request = new UserProfileUpdateRequest(
				currentUser.id(),
				currentUser.shaleClientId(),
				safeText(firstNameEditor == null ? null : firstNameEditor.getText()),
				safeText(lastNameEditor == null ? null : lastNameEditor.getText()),
				retainUserValue(currentUser.email(),emailEditor == null ? currentUser.email() : emailEditor.getText()),
				profilePhoneCandidate(),
				safeText(initialsEditor == null ? null : initialsEditor.getText()),
				selectedStoredColor(),currentUser.rowVer());

		saveUserProfile(request);
        } catch(FieldValidationException invalid){setError(invalid.getMessage());if(invalid.errors().getFirst().field().equals("email")&&emailEditorContainer!=null){ContactFieldFeedback.focus(emailEditorContainer,invalid);}else if(phoneEditorContainer!=null)ContactFieldFeedback.focus(phoneEditorContainer,invalid);}
	}

    private boolean profilePhoneRetained(){return currentUser!=null&&phoneEditor!=null&&Objects.equals(phoneBaselineInput,phoneEditor.getText())&&Objects.equals(phoneBaselineExtension,phoneExtensionEditor==null?null:phoneExtensionEditor.getText());}
    private String profilePhoneCandidate(){if(phoneEditor==null||profilePhoneRetained())return currentUser.phone();var v=ContactValues.INSTANCE.phone(phoneEditor.getText(),phoneExtensionEditor==null?null:phoneExtensionEditor.getText(),false,"phone");return v==null?null:v.displayInput()+(v.extension()==null?"":" ext. "+v.extension());}

	private void showUserTextFieldDialog(String title, String label, String currentValue, Button ownerButton, Consumer<String> onSave) {
		Dialog<String> dialog = new Dialog<>();
		AppDialogs.applySecondaryDialogShell(dialog, title);
		dialog.initOwner(dialogOwner(ownerButton));
		ButtonType saveType = new ButtonType("Save", ButtonData.OK_DONE);
		dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

		TextField field = new TextField(safeText(currentValue));
        TextField extension=new TextField();
        boolean phone="Phone".equals(label);
        if(phone&&ContactValues.INSTANCE.usablePhone(currentValue,null)){var initial=ContactValues.INSTANCE.phone(currentValue,null,false,"phone");if(initial!=null){field.setText(initial.displayInput());extension.setText(initial.extension());}}
        String originalNumber=field.getText(),originalExtension=extension.getText();
        java.util.function.Supplier<String> candidate=()->{if(Objects.equals(originalNumber,field.getText())&&Objects.equals(originalExtension,extension.getText()))return currentValue;if(phone){var v=ContactValues.INSTANCE.phone(field.getText(),extension.getText(),false,"phone");return v==null?null:v.displayInput()+(v.extension()==null?"":" ext. "+v.extension());}return field.getText();};
        ControlStyles.formControl(field);ControlStyles.formControl(extension);
		Label error = new Label();
		error.getStyleClass().add("dialog-error-text");
		error.setVisible(false);
		error.setManaged(false);
		VBox body = new VBox(8,
				new Label(label),
				currentValueLabel(currentValue),
				field,
				error);
		if(phone)body.getChildren().addAll(new Label("US default; international +country code"),new Label("Extension (optional, 1–12 digits)"),extension,ContactFieldFeedback.phone(field,extension,false,()->Objects.equals(originalNumber,field.getText())&&Objects.equals(originalExtension,extension.getText())));
        else if("Email".equals(label))body.getChildren().add(ContactFieldFeedback.email(field,true,()->Objects.equals(safeText(currentValue),safeText(field.getText()))));
        body.getStyleClass().add("field-edit-dialog-body");
		dialog.getDialogPane().setContent(body);ContactFieldFeedback.trackSummary(body,error);

		Node save = dialog.getDialogPane().lookupButton(saveType);
		save.addEventFilter(javafx.event.ActionEvent.ACTION, e ->
		{
			String validationMessage;
            try{String input=candidate.get();validationMessage=Objects.equals(currentValue,input)?"":validateUserField(label,input);}catch(FieldValidationException invalid){validationMessage=invalid.getMessage();ContactFieldFeedback.focus(body,invalid);}
			if (!validationMessage.isBlank()) {
				error.setText(validationMessage);
				error.setVisible(true);
				error.setManaged(true);
				e.consume();
			}
		});
		installUnsavedUserDialogConfirmation(dialog, () -> !Objects.equals(safeText(currentValue), safeText(field.getText())));
		dialog.setResultConverter(button -> button == saveType ? Objects.toString(candidate.get(),"") : null);
		dialog.showAndWait().ifPresent(onSave);
	}

	private void showUserColorDialog(Button ownerButton) {
		String currentValue = currentUser == null ? null : currentUser.color();
		Dialog<String> dialog = new Dialog<>();
		AppDialogs.applySecondaryDialogShell(dialog, "Edit Color");
		dialog.initOwner(dialogOwner(ownerButton));
		ButtonType saveType = new ButtonType("Save", ButtonData.OK_DONE);
		dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

		ColorPicker picker = new ColorPicker(ColorUtil.toFxColor(currentValue));
		Label selectedValue = new Label(ColorUtil.toDisplayValue(currentValue));
		picker.setOnAction(e -> selectedValue.setText("#" + ColorUtil.toStoredColor(picker.getValue())));
		VBox body = new VBox(8, new Label("Color"), currentValueLabel(ColorUtil.toDisplayValue(currentValue)), picker, selectedValue);
		body.getStyleClass().add("field-edit-dialog-body");
		dialog.getDialogPane().setContent(body);

		installUnsavedUserDialogConfirmation(dialog,
				() -> !Objects.equals(safeText(currentValue), safeText(ColorUtil.toStoredColor(picker.getValue()))));
		dialog.setResultConverter(button -> button == saveType ? ColorUtil.toStoredColor(picker.getValue()) : null);
		dialog.showAndWait().ifPresent(value -> saveSingleUserField(UserField.COLOR, value));
	}

	private void installUnsavedUserDialogConfirmation(Dialog<?> dialog, java.util.function.BooleanSupplier hasChanges) {
		Node cancel = dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
		if (cancel == null) {
			return;
		}
		cancel.addEventFilter(javafx.event.ActionEvent.ACTION, e ->
		{
			if (hasChanges == null || !hasChanges.getAsBoolean()) {
				return;
			}
			boolean confirmed = AppDialogs.showConfirmation(
					dialog.getOwner(),
					"Discard Changes?",
					"Discard unsaved changes?",
					"Canceling will discard the changes in this field.",
					"Discard Changes",
					AppDialogs.DialogActionKind.DANGER);
			if (!confirmed) {
				e.consume();
			}
		});
	}

	private void saveSingleUserField(UserField field, String value) {
		if (!canEditCurrentUser()) {
			setError("You do not have permission to save changes for this user.");
			return;
		}
		if (currentUser == null || userDetailService == null || field == null) {
			setError("User details are unavailable.");
			return;
		}
		UserProfileUpdateRequest request = field.request(currentUser, value);
		saveUserProfile(request);
	}

	private void saveUserProfile(UserProfileUpdateRequest request) {
		setBusy(true);
		long saveStartNanos = PerfLog.start();
		PerfLog.log("SAVE", "start", "page=user_view userId=" + request.userId() + " organizationId=" + request.shaleClientId());
		dbExec.submit(() ->
		{
			try {
				long daoStartNanos = PerfLog.start();
				PerfLog.log("DAO", "start", "method=updateBasicProfile page=user_view userId=" + request.userId() + " organizationId=" + request.shaleClientId());
				boolean updated = userDetailService.updateBasicProfile(request);
				PerfLog.logDone("DAO", "method=updateBasicProfile page=user_view userId=" + request.userId() + " organizationId=" + request.shaleClientId() + " updated=" + updated,
						daoStartNanos);
				if (!updated) {
					Platform.runLater(() ->
					{
						setBusy(false);
						setError("User profile could not be saved. Your draft is retained.");
					});
					return;
				}
				UserDetailRow reloaded = userDetailService.loadUser(request.userId(), request.shaleClientId());
				Platform.runLater(() ->
				{
					setBusy(false);
					if (reloaded == null) {
						setError("User could not be reloaded after save.");
						return;
					}
					currentUser = reloaded;
					userDetailCache = new UserDetailCache(reloaded.id(), reloaded.shaleClientId());
					if (isViewingSelf() && appState != null) {
						appState.setUserEmail(reloaded.email());
					}
					renderFromCurrent();
					setEditMode(false);
					clearError();
					PerfLog.logDone("SAVE", "page=user_view userId=" + request.userId() + " organizationId=" + request.shaleClientId(), saveStartNanos);
				});
			} catch (Exception ex) {
				Platform.runLater(() ->
				{
					setBusy(false);
					retainFailedProfileDraft(request);
                    setError(ex instanceof FieldValidationException invalid?invalid.getMessage():"Failed to save user profile. Your draft is retained.");
				});
			}
		});
	}

    private void retainFailedProfileDraft(UserProfileUpdateRequest request){setEditMode(true);if(firstNameEditor!=null)firstNameEditor.setText(request.firstName());if(lastNameEditor!=null)lastNameEditor.setText(request.lastName());if(emailEditor!=null)emailEditor.setText(request.email());if(phoneEditor!=null)phoneEditor.setText(request.phone());if(phoneExtensionEditor!=null)phoneExtensionEditor.setText("");if(initialsEditor!=null)initialsEditor.setText(request.initials());setEditorColor(request.color());}

	private void onAddRole() {
		if (!canManageRoles()) {
			setError("Only admin users can manage roles.");
			return;
		}
		if (currentUser == null || userDetailService == null) {
			setError("User details are unavailable.");
			return;
		}
		if (roleLoadState != RoleLoadState.LOADED) {
			setError("Roles are still loading or could not be loaded. Retry the role load before adding a role.");
			return;
		}
		if (assignableRoles.isEmpty()) {
			AppDialogs.showInfo(dialogOwner(addRoleButton), "Roles", "No additional roles are available for this user.");
			return;
		}

		ContactPickerDialog<RoleMembership> picker = new ContactPickerDialog<>(
				dialogOwner(addRoleButton),
				"Add Role",
				assignableRoles,
				role -> role == null ? "" : fallback(role.name()),
				null);

		var selected = picker.showAndWait();
		if (selected.isEmpty()) {
			return;
		}

		RoleMembership chosen = selected.get();
		UserDetailRow target = currentUser;
		setBusy(true);
		dbExec.submit(() ->
		{
			try {
				userDetailService.addRoleToUser(target, chosen, appState.getUserId());
				Platform.runLater(() ->
				{
					if (!sameUser(target)) return;
					setBusy(false);
					clearError();
					refreshProfileAndRolesAsync(target);
				});
			} catch (Exception ex) {
				Platform.runLater(() ->
				{
					if (!sameUser(target)) return;
					setBusy(false);
					setError("Failed to add role to this user.");
				});
			}
		});
	}

	private void onRemoveRole(RoleMembership role) {
		if (!canManageRoles()) {
			setError("Only admin users can manage roles.");
			return;
		}
		if (currentUser == null || role == null || userDetailService == null) {
			setError("Role details are unavailable.");
			return;
		}
		boolean confirmed = AppDialogs.showConfirmation(
				dialogOwner(addRoleButton),
				"Remove Role",
				"Remove this role from the user?",
				fallback(role.name()),
				"Remove Role",
				AppDialogs.DialogActionKind.DANGER);
		if (!confirmed) {
			return;
		}

		UserDetailRow target = currentUser;
		setBusy(true);
		dbExec.submit(() ->
		{
			try {
				userDetailService.removeRoleFromUser(target, role, appState.getUserId());
				Platform.runLater(() ->
				{
					if (!sameUser(target)) return;
					setBusy(false);
					clearError();
					refreshProfileAndRolesAsync(target);
				});
			} catch (Exception ex) {
				Platform.runLater(() ->
				{
					if (!sameUser(target)) return;
					setBusy(false);
					setError("Failed to remove role from this user.");
				});
			}
		});
	}

	private boolean sameUser(UserDetailRow target) { return currentUser != null && target != null && currentUser.id() == target.id() && currentUser.shaleClientId() == target.shaleClientId(); }

	private void refreshProfileAndRolesAsync(UserDetailRow target) {
		dbExec.submit(() -> {
			try {
				UserDetailRow loaded = userDetailService.loadUser(target.id(), target.shaleClientId());
				Platform.runLater(() -> {
					if (!sameUser(target)) return;
					if (loaded == null) { roleLoadState = RoleLoadState.ERROR; renderRoles(); setError("Role changed, but the user profile could not be refreshed. Select Retry."); return; }
					currentUser = loaded; renderFromCurrent(); refreshRolesAsync();
				});
			} catch (Exception ex) {
				Platform.runLater(() -> { if (sameUser(target)) { roleLoadState = RoleLoadState.ERROR; renderRoles(); setError("Role changed, but refresh failed. Select Retry."); } });
			}
		});
	}

	private void renderFromCurrent() {
		if (currentUser == null) {
			return;
		}

		String displayName = displayName(currentUser);
		if (userTitleLabel != null) {
			userTitleLabel.setText(displayName);
		}
		if (userSubtitleLabel != null) {
			userSubtitleLabel.setText("User #" + currentUser.id());
		}
		if (userPermissionLabel != null) {
			userPermissionLabel.setText(permissionMessage());
		}

		setLabel(displayNameValue, displayName);
		setLabel(firstNameValue, currentUser.firstName());
		setLabel(lastNameValue, currentUser.lastName());
		setLabel(emailValue, currentUser.email());
		setLabel(phoneValue, currentUser.phone());
        if(phoneValue!=null&&currentUser.phone()!=null&&!currentUser.phone().isBlank()){if(ContactValues.INSTANCE.usablePhone(currentUser.phone(),null))phoneValue.setText(ContactValues.INSTANCE.phone(currentUser.phone(),null,false,"phone").preview());else phoneValue.setText(currentUser.phone()+" · Phone needs review");}
        if(emailValue!=null&&!ContactValues.INSTANCE.usableEmail(currentUser.email()))emailValue.setText(safeText(currentUser.email())+" · Email needs review; existing login is retained");
		setLabel(initialsValue, currentUser.initials());
		renderColorValue(currentUser.color());
		writeEditorsFromCurrent();
		refreshActionVisibility();
		renderRoles();
		renderAssignedCases();
		renderAssignedTasks();
	}

	private void renderRoles() {
		if (rolesFlow == null) {
			return;
		}
		List<Node> cards = assignedRoles.stream().map(this::createRoleNode).toList();
		if (roleLoadState == RoleLoadState.LOADING) cards = List.of(new Label("Loading roles…"));
		else if (roleLoadState == RoleLoadState.ERROR) {
			Button retry = new Button("Retry"); ControlStyles.apply(retry, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.SMALL);
			retry.setOnAction(e -> refreshRolesAsync()); cards = List.of(new HBox(8, new Label("Roles could not be loaded."), retry));
		}
		rolesFlow.getChildren().setAll(cards);

		boolean empty = cards.isEmpty() && roleLoadState == RoleLoadState.LOADED;
		if (rolesEmptyLabel != null) {
			rolesEmptyLabel.setVisible(empty);
			rolesEmptyLabel.setManaged(empty);
		}
		setVisibleManaged(addRoleButton, canManageRoles() && roleLoadState == RoleLoadState.LOADED);
	}

	private Node createRoleNode(RoleMembership role) {
		Label roleLabel = new Label(fallback(role == null ? null : role.name()));
		roleLabel.setStyle("-fx-font-weight: 600;");

		HBox row;
		if (canManageRoles()) {
			Button removeButton = new Button("Remove");
			ControlStyles.apply(removeButton, ControlStyles.Purpose.DANGER, ControlStyles.Size.SMALL);
			removeButton.setOnAction(e -> onRemoveRole(role));
			Region spacer = new Region();
			HBox.setHgrow(spacer, Priority.ALWAYS);
			row = new HBox(8, roleLabel, spacer, removeButton);
		} else {
			row = new HBox(roleLabel);
		}
		VBox container = new VBox(row);
		container.getStyleClass().add("secondary-panel");
		container.setPrefWidth(280);
		return container;
	}

	private void renderAssignedCases() {
		if (assignedCasesContainer == null) {
			return;
		}
		long renderStartNanos = PerfLog.start();
		PerfLog.log("RENDER", "start", "panel=assigned_cases page=user_view userId=" + (currentUser == null ? null : currentUser.id()));
		if (caseCardFactory == null) {
			caseCardFactory = new CaseCardFactory(onOpenCase);
		}
		String query = normalizedAssignedCaseQuery();
		Comparator<CaseRow> comparator = assignedCasesComparator();
		boolean hasTextSearchFilter = !query.isEmpty();
		boolean hasStatusFilterAfterDao = false;
		boolean sortCurrentPageOnly = true;
		boolean paginationTruncationAfterDao = false;
		boolean clientSideAttorneyOrNameFilter = hasTextSearchFilter;
		System.out.println("[TRACE ASSIGNED_CASES][UserController.renderAssignedCases] "
				+ "selectedUserId=" + (currentUser == null ? null : currentUser.id())
				+ " renderInputRowCount=" + assignedCases.size()
				+ " textSearchFilterApplied=" + hasTextSearchFilter
				+ " statusFilterApplied=" + hasStatusFilterAfterDao
				+ " sortOnlyCurrentPageLogicApplied=" + sortCurrentPageOnly
				+ " paginationTruncationApplied=" + paginationTruncationAfterDao
				+ " clientSideFilterByResponsibleAttorneyNameOrIdApplied=" + clientSideAttorneyOrNameFilter);
		List<Node> cards = assignedCases.stream()
				.filter(row -> CaseListFilterSortSupport.matchesQuery(query, row.name(), row.responsibleAttorneyName()))
				.sorted(comparator)
				.map(this::createAssignedCaseCard)
				.toList();
		System.out.println("[TRACE ASSIGNED_CASES][UserController.renderAssignedCases] "
				+ "selectedUserId=" + (currentUser == null ? null : currentUser.id())
				+ " rawAssignedCases=" + assignedCases.size()
				+ " query=\"" + query + "\""
				+ " renderedCardCount=" + cards.size());
		assignedCasesContainer.getChildren().setAll(cards);
		System.out.println("[TRACE ASSIGNED_CASES][UserController.renderAssignedCases] "
				+ "selectedUserId=" + (currentUser == null ? null : currentUser.id())
				+ " finalCardCountDisplayed=" + assignedCasesContainer.getChildren().size());
		boolean empty = cards.isEmpty();
		if (assignedCasesEmptyLabel != null) {
			assignedCasesEmptyLabel.setVisible(empty);
			assignedCasesEmptyLabel.setManaged(empty);
			if (!empty) {
				assignedCasesEmptyLabel.toBack();
			} else if (!query.isEmpty()) {
				assignedCasesEmptyLabel.setText("No assigned cases match your search");
			} else {
				assignedCasesEmptyLabel.setText("No assigned cases");
			}
		}
		PerfLog.logDone("RENDER", "panel=assigned_cases page=user_view userId=" + (currentUser == null ? null : currentUser.id()) + " childCount=" + assignedCasesContainer
				.getChildren().size(), renderStartNanos);
	}

	private void initializeAssignedTaskControls() {
		ControlStyles.formControl(assignedTasksSearchField);
		ControlStyles.formControl(assignedTasksSortChoice);
		ControlStyles.apply(assignedTasksCompletedToggleButton, ControlStyles.Purpose.SECONDARY);
		assignedTasksFilterDebounce = new PauseTransition(Duration.millis(180));
		assignedTasksFilterDebounce.setOnFinished(e -> renderAssignedTasks());
		if (assignedTasksSortChoice != null) {
			assignedTasksSortChoice.getItems().setAll(TASK_SORT_RECENT, TASK_SORT_DUE_DATE, TASK_SORT_PRIORITY, TASK_SORT_NAME);
			assignedTasksSortChoice.getSelectionModel().select(TASK_SORT_RECENT);
			assignedTasksSortChoice.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> scheduleAssignedTasksRender());
		}
		if (assignedTasksSearchField != null) {
			assignedTasksSearchField.textProperty().addListener((obs, oldV, newV) -> scheduleAssignedTasksRender());
		}
		if (assignedTasksCompletedToggleButton != null) {
			assignedTasksCompletedToggleButton.setOnAction(e ->
			{
				long toggleStartNanos = PerfLog.start();
				showCompletedTasks = !showCompletedTasks;
				PerfLog.log("FILTER", "start", "panel=assigned_tasks_completed_toggle page=user_view userId=" + (currentUser == null ? null : currentUser.id()) + " showCompleted="
						+ showCompletedTasks);
				renderAssignedTasks();
				PerfLog.logDone("FILTER", "panel=assigned_tasks_completed_toggle page=user_view showCompleted=" + showCompletedTasks, toggleStartNanos);
			});
			updateAssignedTasksCompletedToggleText();
		}
	}

	private void scheduleAssignedTasksRender() {
		long filterStartNanos = PerfLog.start();
		long generation = ++assignedTasksRenderSequence;
		PerfLog.log("FILTER", "start", "panel=assigned_tasks page=user_view userId=" + (currentUser == null ? null : currentUser.id())
				+ " queryLength=" + normalizedAssignedTaskQuery().length() + " showCompleted=" + showCompletedTasks + " generation=" + generation);
		if (assignedTasksFilterDebounce == null) {
			renderAssignedTasks();
		} else {
			assignedTasksFilterDebounce.playFromStart();
		}
		PerfLog.logDone("FILTER", "panel=assigned_tasks page=user_view debounceScheduled=" + (assignedTasksFilterDebounce != null) + " generation=" + generation, filterStartNanos);
	}

	private void resetAssignedTaskControls() {
		if (assignedTasksSearchField != null) {
			assignedTasksSearchField.clear();
		}
		assignedTasksFilterDebounce = new PauseTransition(Duration.millis(180));
		assignedTasksFilterDebounce.setOnFinished(e -> renderAssignedTasks());
		if (assignedTasksSortChoice != null) {
			assignedTasksSortChoice.getSelectionModel().select(TASK_SORT_RECENT);
		}
		showCompletedTasks = false;
		updateAssignedTasksCompletedToggleText();
	}

	private void renderAssignedTasks() {
		if (assignedTasksContainer == null) {
			return;
		}
		long renderStartNanos = PerfLog.start();
		PerfLog.log("RENDER", "start", "panel=assigned_tasks page=user_view userId=" + (currentUser == null ? null : currentUser.id()));
		if (taskCardFactory == null) {
			taskCardFactory = new TaskCardFactory(this::openTask, this::onToggleAssignedTaskComplete, onOpenCase, this::onOpenUserFromTask);
		}
		String query = normalizedAssignedTaskQuery();
		List<Node> taskCards = filteredAssignedTasks(query).stream()
				.map(this::createAssignedTaskCard)
				.toList();
		updateAssignedTasksCompletedToggleText();
		assignedTasksContainer.getChildren().setAll(taskCards);
		boolean empty = taskCards.isEmpty();
		if (assignedTasksEmptyLabel != null) {
			assignedTasksEmptyLabel.setVisible(empty);
			assignedTasksEmptyLabel.setManaged(empty);
			if (!empty) {
				assignedTasksEmptyLabel.toBack();
			} else if (!query.isEmpty()) {
				assignedTasksEmptyLabel.setText("No assigned tasks match your search");
			} else {
				assignedTasksEmptyLabel.setText("No assigned tasks");
			}
		}
		PerfLog.logDone("RENDER", "panel=assigned_tasks page=user_view userId=" + (currentUser == null ? null : currentUser.id()) + " childCount=" + assignedTasksContainer
				.getChildren().size(), renderStartNanos);
	}

	private List<AssignedUserTaskRow> filteredAssignedTasks(String query) {
		Comparator<AssignedUserTaskRow> comparator = assignedTasksComparator();
		return assignedTasks.stream()
				.filter(task -> showCompletedTasks || !isAssignedTaskCompleted(task))
				.filter(task -> matchesAssignedTaskQuery(task, query))
				.sorted(comparator)
				.toList();
	}

	private void updateAssignedTasksCompletedToggleText() {
		if (assignedTasksCompletedToggleButton != null) {
			assignedTasksCompletedToggleButton.setText(showCompletedTasks ? "Hide Completed" : "Show Completed");
		}
	}

	private boolean isAssignedTaskCompleted(AssignedUserTaskRow task) {
		return task != null && task.completedAt() != null;
	}

	private Node createAssignedTaskCard(AssignedUserTaskRow row) {
		TaskCardFactory.TaskCardModel model = new TaskCardFactory.TaskCardModel(
				row.taskId(),
				row.caseId(),
				row.caseName(),
				null,
				null,
				null,
				row.caseResponsibleAttorney(),
				row.caseResponsibleAttorneyColor(),
				row.caseNonEngagementLetterSent(),
				row.title(),
				row.description(),
				null,
				row.taskStatusName(),
				row.taskStatusColorHex(),
				row.priorityColorHex(),
				row.dueAt(),
				row.completedAt(),
				assignedTaskUsers.getOrDefault(row.taskId(), List.of()),
				CaseCardFactory.toPresentationDates(assignedTaskCaseDates.getOrDefault(row.caseId(), List.of())));
		return taskCardFactory.create(model, TaskCardFactory.Variant.USER_ASSIGNED_TASKS, true);
	}

	private String normalizedAssignedTaskQuery() {
		return assignedTasksSearchField == null || assignedTasksSearchField.getText() == null
				? ""
				: assignedTasksSearchField.getText().trim().toLowerCase(Locale.ROOT);
	}

	private Comparator<AssignedUserTaskRow> assignedTasksComparator() {
		String selected = assignedTasksSortChoice == null ? TASK_SORT_RECENT : assignedTasksSortChoice.getValue();
		if (TASK_SORT_NAME.equals(selected)) {
			return Comparator.comparing((AssignedUserTaskRow task) -> safeText(task.title()), String.CASE_INSENSITIVE_ORDER)
					.thenComparingLong(AssignedUserTaskRow::taskId);
		}
		if (TASK_SORT_DUE_DATE.equals(selected)) {
			return Comparator.comparing(
					AssignedUserTaskRow::dueAt,
					Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(AssignedUserTaskRow::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
					.thenComparingLong(AssignedUserTaskRow::taskId);
		}
		if (TASK_SORT_PRIORITY.equals(selected)) {
			return Comparator.comparing(
					AssignedUserTaskRow::prioritySortOrder,
					Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(AssignedUserTaskRow::dueAt, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparingLong(AssignedUserTaskRow::taskId);
		}
		return Comparator.comparing(AssignedUserTaskRow::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
				.thenComparing(AssignedUserTaskRow::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
				.thenComparingLong(AssignedUserTaskRow::taskId);
	}

	private boolean matchesAssignedTaskQuery(AssignedUserTaskRow task, String query) {
		if (task == null) {
			return false;
		}
		if (query == null || query.isBlank()) {
			return true;
		}
		return safeText(task.title()).toLowerCase(Locale.ROOT).contains(query)
				|| safeText(task.description()).toLowerCase(Locale.ROOT).contains(query)
				|| safeText(task.caseName()).toLowerCase(Locale.ROOT).contains(query)
				|| safeText(task.priorityName()).toLowerCase(Locale.ROOT).contains(query);
	}

	private String normalizedAssignedCaseQuery() {
		return CaseListFilterSortSupport.normalizedQuery(assignedCasesSearchField);
	}

	private Comparator<CaseRow> assignedCasesComparator() {
		return CaseListFilterSortSupport.comparator(
				assignedCasesSortChoice,
				CaseRow::name,
				CaseRow::intakeDate,
				CaseRow::statuteOfLimitationsDate);
	}

	private void resetAssignedCaseControls() {
		CaseListFilterSortSupport.resetControls(assignedCasesSearchField, assignedCasesSortChoice);
	}

	private Node createAssignedCaseCard(CaseRow row) {
		Node card = caseCardFactory.create(new CaseCardModel(
				Math.toIntExact(row.id()),
				row.name(),
				row.responsibleAttorneyName(),
				row.responsibleAttorneyColor(),
				row.nonEngagementLetterSent(),
				row.primaryStatusName(),
				row.primaryStatusColor(),
				row.practiceAreaColor(), CaseCardFactory.toPresentationDates(
						assignedCaseCardDates.getOrDefault(row.id(), List.of()))), CaseCardFactory.Variant.FULL);
		if (card instanceof Region region) {
			region.setMaxWidth(Double.MAX_VALUE);
			region.setPrefWidth(380);
			region.setMaxWidth(420);
		}
		return card;
	}

	private void writeEditorsFromCurrent() {
		if (currentUser == null) {
			return;
		}
		if (firstNameEditor != null) {
			firstNameEditor.setText(safeText(currentUser.firstName()));
		}
		if (lastNameEditor != null) {
			lastNameEditor.setText(safeText(currentUser.lastName()));
		}
		if (emailEditor != null) {
			emailEditor.setText(safeText(currentUser.email()));
		}
		if (phoneEditor != null) {
			phoneEditor.setText(safeText(currentUser.phone()));
            if(phoneExtensionEditor!=null){phoneExtensionEditor.setText("");if(ContactValues.INSTANCE.usablePhone(currentUser.phone(),null)){var v=ContactValues.INSTANCE.phone(currentUser.phone(),null,false,"phone");if(v!=null){phoneEditor.setText(v.displayInput());phoneExtensionEditor.setText(safeText(v.extension()));}}}
            phoneBaselineInput=phoneEditor.getText();phoneBaselineExtension=phoneExtensionEditor==null?null:phoneExtensionEditor.getText();
		}
		if (initialsEditor != null) {
			initialsEditor.setText(safeText(currentUser.initials()));
		}
		setEditorColor(currentUser.color());
	}

	private void setEditMode(boolean enabled) {
		this.editMode = enabled && canEditCurrentUser();
		refreshActionVisibility();

		toggleEditableField(firstNameValue, firstNameEditor, this.editMode);
		toggleEditableField(lastNameValue, lastNameEditor, this.editMode);
		if(emailEditorContainer!=null){setVisibleManaged(emailValue,!this.editMode);setVisibleManaged(emailEditorContainer,this.editMode);}else toggleEditableField(emailValue, emailEditor, this.editMode);
		if(phoneEditorContainer!=null){setVisibleManaged(phoneValue,!this.editMode);setVisibleManaged(phoneEditorContainer,this.editMode);}else toggleEditableField(phoneValue, phoneEditor, this.editMode);
		toggleEditableField(initialsValue, initialsEditor, this.editMode);
		toggleEditableField(colorValueContainer, colorEditorContainer, this.editMode);
	}

	private void refreshActionVisibility() {
		boolean canEdit = canEditCurrentUser();
		setVisibleManaged(editButton, false);
		setVisibleManaged(saveButton, canEdit && editMode);
		setVisibleManaged(cancelButton, canEdit && editMode);
		setVisibleManaged(addRoleButton, canManageRoles());
		setVisibleManaged(editFirstNameButton, canEdit);
		setVisibleManaged(editLastNameButton, canEdit);
		setVisibleManaged(editEmailButton, canEdit);
		setVisibleManaged(editPhoneButton, canEdit);
		setVisibleManaged(editInitialsButton, canEdit);
		setVisibleManaged(editColorButton, canEdit);
	}

	private void setBusy(boolean busy) {
		if (editButton != null) {
			editButton.setDisable(busy);
		}
		if (saveButton != null) {
			saveButton.setDisable(busy);
		}
		if (cancelButton != null) {
			cancelButton.setDisable(busy);
		}
		if (addRoleButton != null) {
			addRoleButton.setDisable(busy);
		}
		for (Button button : new Button[] { editFirstNameButton, editLastNameButton, editEmailButton, editPhoneButton, editInitialsButton, editColorButton }) {
			if (button != null) {
				button.setDisable(busy);
			}
		}
		if (firstNameEditor != null) {
			firstNameEditor.setDisable(busy);
		}
		if (lastNameEditor != null) {
			lastNameEditor.setDisable(busy);
		}
		if (emailEditor != null) {
			emailEditor.setDisable(busy);
		}
		if (phoneEditor != null) {
			phoneEditor.setDisable(busy);if(phoneExtensionEditor!=null)phoneExtensionEditor.setDisable(busy);
		}
		if (initialsEditor != null) {
			initialsEditor.setDisable(busy);
		}
		if (colorEditor != null) {
			colorEditor.setDisable(busy);
		}
	}

	private boolean canEditCurrentUser() {
		return currentUser != null && (isAdminViewer() || isViewingSelf());
	}

	private boolean canManageRoles() {
		return currentUser != null && isAdminViewer();
	}

	private boolean isAdminViewer() {
		return appState != null && appState.isAdmin();
	}

	private boolean isViewingSelf() {
		return appState != null
				&& appState.getUserId() != null
				&& currentUser != null
				&& appState.getUserId().intValue() == currentUser.id();
	}

	private String permissionMessage() {
		if (currentUser == null) {
			return "Read only";
		}
		if (isAdminViewer()) {
			return isViewingSelf()
					? "Admin access: you can edit this profile and manage roles."
					: "Admin access: you can edit this user and manage roles.";
		}
		if (isViewingSelf()) {
			return "You can edit your basic profile fields. Roles are read only.";
		}
		return "Read only: only admins or the user themselves can edit this profile.";
	}

	private Window dialogOwner(Button button) {
		if (button != null && button.getScene() != null) {
			return button.getScene().getWindow();
		}
		return null;
	}

	private void onOpenUserFromTask(Integer selectedUserId) {
		if (selectedUserId == null || selectedUserId <= 0) {
			return;
		}
		if (currentUser != null && currentUser.id() == selectedUserId.intValue()) {
			return;
		}
		onOpenUser.accept(selectedUserId);
	}

	private void openTask(Long taskId) {
		showTaskDetailPopup(taskId);
	}

	private void onToggleAssignedTaskComplete(Long taskId) {
        if(workspaceComplete!=null){
            findAssignedTaskById(taskId).ifPresent(t->workspaceComplete.accept(taskId,t.completedAt()==null));
            return;
        }
		if (taskId == null || taskId <= 0 || caseTaskService == null || appState == null) {
			return;
		}
		Integer shaleClientId = appState.getShaleClientId();
		if (shaleClientId == null || shaleClientId <= 0) {
			showTaskActionError("Unable to update task right now.");
			return;
		}
		boolean currentlyCompleted = findAssignedTaskById(taskId)
				.map(task -> task.completedAt() != null)
				.orElse(false);
		new Thread(() ->
		{
			try {
				invalidateAssignedTasksCache();
				if (currentlyCompleted) {
					caseTaskService.uncompleteTask(taskId, shaleClientId, appState.getUserId());
				} else {
					caseTaskService.completeTask(taskId, shaleClientId, appState.getUserId());
				}
				Platform.runLater(this::refreshAssignedTasksAsync);
			} catch (Exception ex) {
				Platform.runLater(() -> showTaskActionError("Failed to update task completion."));
			}
		}, "user-view-toggle-task-" + taskId).start();
	}

	private Optional<AssignedUserTaskRow> findAssignedTaskById(Long taskId) {
		if (taskId == null || assignedTasks == null) {
			return Optional.empty();
		}
		for (AssignedUserTaskRow task : assignedTasks) {
			if (task.taskId() == taskId.longValue()) {
				return Optional.of(task);
			}
		}
		return Optional.empty();
	}

	private void auditTaskRead(Long taskId) {
		if (phiReadAuditService == null || taskId == null || taskId <= 0) {
			return;
		}
		phiReadAuditService.auditRead("Task.Detail.Read", "Task.Detail", "Task", taskId);
		phiReadAuditService.auditRead("Task.Activity.Read", "Task.Activity", "Task", taskId);
	}

	private void showTaskDetailPopup(Long taskId) {
        if(workspaceTask!=null){workspaceTask.accept(taskId);return;}
		if (taskId == null || taskId <= 0 || caseTaskService == null || appState == null) {
			return;
		}
		Integer shaleClientId = appState.getShaleClientId();
		Integer currentUserId = appState.getUserId();
		if (shaleClientId == null || shaleClientId <= 0 || currentUserId == null || currentUserId <= 0) {
			showTaskActionError("You must be signed in to edit tasks.");
			return;
		}
		if (!taskDetailDialogInFlight.compareAndSet(false, true)) {
			return;
		}

		new Thread(() ->
		{
			try {
				TaskDetailDto detail = caseTaskService.loadTaskDetail(taskId, shaleClientId);
				List<TaskStatusOptionDto> statuses = caseTaskService.loadActiveTaskStatuses(shaleClientId);
				List<TaskPriorityOptionDto> priorities = caseTaskService.loadActivePriorities(shaleClientId);
				List<CaseTaskService.AssignedTaskUserOption> assignedTeam = detail == null
						? List.of()
						: caseTaskService.loadAssignedUsersForTask(detail.id(), shaleClientId);
				List<TaskDetailDialog.TaskActivityEntry> activityEntries = detail == null
						? List.of()
						: caseTaskService.loadTaskActivity(detail.id(), shaleClientId).stream()
								.map(item -> new TaskDetailDialog.TaskActivityEntry(
										item.title(),
										item.body(),
										item.actorDisplayName(),
										item.occurredAt()))
								.toList();
				List<TaskDetailDialog.TaskNoteEntry> noteEntries = detail == null
						? List.of()
						: caseTaskService.loadTaskNotes(detail.id(), shaleClientId).stream()
								.map(note -> new TaskDetailDialog.TaskNoteEntry(
										note.id(),
										note.userId(),
										note.userDisplayName(),
										note.body(),
										note.createdAt(),
										note.updatedAt(),
										note.userId() == currentUserId))
								.toList();
				Platform.runLater(() ->
				{
					try {
						if (detail == null) {
							showTaskActionError("Task was not found or may have been deleted.");
							refreshAssignedTasksAsync();
							return;
						}
						TaskDetailDialog.TaskDetailModel model = new TaskDetailDialog.TaskDetailModel(
								detail.id(),
								detail.caseId(),
								detail.caseName(),
								detail.caseResponsibleAttorney(),
								detail.caseResponsibleAttorneyColor(),
								detail.caseNonEngagementLetterSent(),
								detail.casePrimaryStatusName(),
								detail.casePrimaryStatusColor(),
								detail.casePracticeAreaColor(),
								CaseCardFactory.toPresentationDates(assignedTaskCaseDates.getOrDefault(
										detail.caseId(), List.of())),
								detail.title(),
								detail.description(),
								detail.dueAt(),
								detail.statusId(),
								detail.priorityId(),
								detail.createdByDisplayName(),
								assignedTeam.stream()
										.map(member -> new TaskDetailDialog.AssignedTeamMember(
												member.userId(),
												member.displayName(),
												member.color()))
										.toList(),
								activityEntries,
								noteEntries,
								detail.completedAt() != null);
						auditTaskRead(detail.id());
						Optional<TaskDetailDialog.TaskDetailResult> result = TaskDetailDialog.showAndWait(
								"USER_CONTROLLER",
								0L,
								taskDialogOwner(),
								model,
								statuses,
								priorities,
								null,
								id -> caseTaskService.loadAssignableUsersForTask(id, shaleClientId),
								id -> caseTaskService.loadAssignedUsersForTask(id, shaleClientId).stream()
										.map(member -> new TaskDetailDialog.AssignedTeamMember(
												member.userId(),
												member.displayName(),
												member.color()))
										.toList(),
								id -> caseTaskService.loadTaskActivity(id, shaleClientId).stream()
										.map(item -> new TaskDetailDialog.TaskActivityEntry(
												item.title(),
												item.body(),
												item.actorDisplayName(),
												item.occurredAt()))
										.toList(),
								id -> caseTaskService.loadTaskNotes(id, shaleClientId).stream()
										.map(note -> new TaskDetailDialog.TaskNoteEntry(
												note.id(),
												note.userId(),
												note.userDisplayName(),
												note.body(),
												note.createdAt(),
												note.updatedAt(),
												note.userId() == currentUserId))
										.toList(),
								new TaskDetailDialog.AssignmentEditor() {
									@Override
									public List<TaskDetailDialog.AssignedTeamMember> addAndReload(int userId) {
										caseTaskService.addTaskAssignment(model.taskId(), shaleClientId, userId, currentUserId);
										return caseTaskService.loadAssignedUsersForTask(model.taskId(), shaleClientId).stream()
												.map(member -> new TaskDetailDialog.AssignedTeamMember(
														member.userId(),
														member.displayName(),
														member.color()))
												.toList();
									}

									@Override
									public List<TaskDetailDialog.AssignedTeamMember> removeAndReload(int userId) {
										caseTaskService.removeTaskAssignment(model.taskId(), shaleClientId, userId, currentUserId);
										return caseTaskService.loadAssignedUsersForTask(model.taskId(), shaleClientId).stream()
												.map(member -> new TaskDetailDialog.AssignedTeamMember(
														member.userId(),
														member.displayName(),
														member.color()))
												.toList();
									}
								},
								new TaskDetailDialog.NotesEditor() {
									@Override
									public List<TaskDetailDialog.TaskNoteEntry> addAndReload(String body) {
										caseTaskService.addTaskNote(model.taskId(), shaleClientId, currentUserId, body);
										return caseTaskService.loadTaskNotes(model.taskId(), shaleClientId).stream()
												.map(note -> new TaskDetailDialog.TaskNoteEntry(
														note.id(),
														note.userId(),
														note.userDisplayName(),
														note.body(),
														note.createdAt(),
														note.updatedAt(),
														note.userId() == currentUserId))
												.toList();
									}

									@Override
									public List<TaskDetailDialog.TaskNoteEntry> editAndReload(long noteId, String body) {
										caseTaskService.updateTaskNote(noteId, shaleClientId, currentUserId, body);
										return caseTaskService.loadTaskNotes(model.taskId(), shaleClientId).stream()
												.map(note -> new TaskDetailDialog.TaskNoteEntry(
														note.id(),
														note.userId(),
														note.userDisplayName(),
														note.body(),
														note.createdAt(),
														note.updatedAt(),
														note.userId() == currentUserId))
												.toList();
									}
								},
								this::onOpenUserFromTask,
								onOpenCase,
								caseTaskService.resolveTaskDueDatePolicy(shaleClientId));
						if (result.isEmpty()) {
							return;
						}
						TaskDetailDialog.TaskDetailResult action = result.get();
						if (action.action() == TaskDetailDialog.TaskDetailAction.DELETE) {
							deleteTaskFromDetail(taskId, shaleClientId, currentUserId);
							return;
						}
						TaskDetailDialog.SaveTaskPayload payload = action.payload();
						if (payload == null) {
							return;
						}
						saveTaskFromDetail(taskId, shaleClientId, currentUserId, payload);
					} finally {
						taskDetailDialogInFlight.set(false);
					}
				});
			} catch (Exception ex) {
				Platform.runLater(() ->
				{
					taskDetailDialogInFlight.set(false);
					showTaskActionError("Failed to load task details.");
				});
			}
		}, "user-view-task-detail-" + taskId).start();
	}

	private void saveTaskFromDetail(long taskId, int shaleClientId, int currentUserId, TaskDetailDialog.SaveTaskPayload payload) {
		invalidateAssignedTasksCache();
		CaseTaskService.UpdateTaskRequest request = new CaseTaskService.UpdateTaskRequest(
				taskId,
				shaleClientId,
				payload.title(),
				payload.description(),
				payload.dueAt(),
				payload.statusId(),
				payload.priorityId(),
				payload.completed(),
				currentUserId);
		new Thread(() ->
		{
			try {
				caseTaskService.updateTask(request);
				Platform.runLater(this::refreshAssignedTasksAsync);
			} catch (Exception ex) {
				Platform.runLater(() -> showTaskActionError("Failed to save task."));
			}
		}, "user-view-task-save-" + taskId).start();
	}

	private void deleteTaskFromDetail(long taskId, int shaleClientId, int currentUserId) {
		invalidateAssignedTasksCache();
		new Thread(() ->
		{
			try {
				caseTaskService.deleteTask(taskId, shaleClientId, currentUserId);
				Platform.runLater(this::refreshAssignedTasksAsync);
			} catch (Exception ex) {
				Platform.runLater(() -> showTaskActionError("Failed to delete task."));
			}
		}, "user-view-task-delete-" + taskId).start();
	}

	private Window taskDialogOwner() {
        if(workspaceTask!=null && calendarSection.getScene()!=null) return calendarSection.getScene().getWindow();
		if (assignedTasksContainer != null && assignedTasksContainer.getScene() != null) {
			return assignedTasksContainer.getScene().getWindow();
		}
		return dialogOwner(addRoleButton);
	}

	private void showTaskActionError(String message) {
		AppDialogs.showError(taskDialogOwner(), "Tasks", message);
	}

	private void configureColorEditor() {
		if (colorPreview != null) {
			colorPreview.setStyle(COLOR_SWATCH_BASE_STYLE + " -fx-background-color: white;");
		}
		if (colorEditor != null) {
			colorEditor.setValue(DEFAULT_USER_COLOR);
			colorEditor.setOnAction(e ->
			{
				colorEditedInSession = true;
				updateColorEditorValueLabel(colorEditor.getValue());
			});
		}
		updateColorEditorValueLabel(colorEditor == null ? DEFAULT_USER_COLOR : colorEditor.getValue());
	}

	private void renderColorValue(String storedColor) {
		if (colorValue != null) {
			colorValue.setText(ColorUtil.toDisplayValue(storedColor));
		}
		updateColorPreview(colorPreview, ColorUtil.toFxColor(storedColor));
	}

	private void setEditorColor(String storedColor) {
		colorEditedInSession = false;
		Color fxColor = ColorUtil.toFxColor(storedColor);
		if (colorEditor != null) {
			colorEditor.setValue(fxColor);
		}
		updateColorEditorValueLabel(fxColor);
	}

	private void updateColorEditorValueLabel(Color color) {
		if (colorEditorValue != null) {
			colorEditorValue.setText(color == null ? "—" : "#" + ColorUtil.toStoredColor(color));
		}
	}

	private String selectedStoredColor() {
		if (!colorEditedInSession && currentUser != null) {
			return currentUser.color();
		}
		Color selected = colorEditor == null ? DEFAULT_USER_COLOR : colorEditor.getValue();
		return ColorUtil.toStoredColor(selected == null ? DEFAULT_USER_COLOR : selected);
	}

	private static void updateColorPreview(Region preview, Color color) {
		if (preview == null) {
			return;
		}
		Color resolved = color == null ? DEFAULT_USER_COLOR : color;
		preview.setStyle(COLOR_SWATCH_BASE_STYLE + " -fx-background-color: " + ColorUtil.toCssBackgroundColor(ColorUtil.toStoredColor(resolved)) + ";");
	}

	private static void toggleEditableField(Node valueNode, Node editorNode, boolean editMode) {
		if (editorNode instanceof TextInputControl textInput) {
			setVisibleManaged(valueNode, false);
			setVisibleManaged(editorNode, true);
			ReadOnlyTextDisplaySupport.apply(textInput, editMode);
			return;
		}
		setVisibleManaged(valueNode, !editMode);
		setVisibleManaged(editorNode, editMode);
	}

	private static void setVisibleManaged(Node node, boolean visible) {
		if (node == null) {
			return;
		}
		node.setVisible(visible);
		node.setManaged(visible);
	}

	private void setError(String message) {
		if (errorLabel == null) {
			return;
		}
		errorLabel.setText(message == null ? "" : message);
		setVisibleManaged(errorLabel, message != null && !message.isBlank());
	}

	private void clearError() {
		setError("");
	}

	private static void setLabel(Label label, String value) {
		if (label != null) {
			label.setText(fallback(value));
		}
	}

	private static Label currentValueLabel(String value) {
		Label label = new Label("Current: " + fallback(value));
		label.getStyleClass().add("field-edit-current-value");
		label.setWrapText(true);
		return label;
	}

    private static String validateUserField(String label,String value){try{if("Email".equals(label))ContactValues.INSTANCE.email(value,true,"email");if("Phone".equals(label))ContactValues.INSTANCE.phone(value,null,false,"phone");return "";}catch(IllegalArgumentException invalid){return invalid.getMessage();}}

	private static String displayName(UserDetailRow user) {
		if (user == null) {
			return "User";
		}
		String name = fallback(user.displayName());
		if (!"—".equals(name)) {
			return name;
		}
		String email = fallback(user.email());
		return "—".equals(email) ? "User #" + user.id() : email;
	}

	private void invalidateAssignedCasesCache() {
		if (userDetailCache != null) {
			userDetailCache.assignedCases = null;
			PerfLog.log("CACHE", "invalidate", "panel=assigned_cases page=user_view userId=" + userDetailCache.userId);
		}
	}

	private void invalidateAssignedTasksCache() {
		if (userDetailCache != null) {
			userDetailCache.assignedTasks = null;
			userDetailCache.assignedTaskUsers = null;
			PerfLog.log("CACHE", "invalidate", "panel=assigned_tasks page=user_view userId=" + userDetailCache.userId);
		}
	}

	private static final class UserDetailCache {
		private final int userId;
		private final int shaleClientId;
		private List<CaseRow> assignedCases;
		private List<AssignedUserTaskRow> assignedTasks;
		private java.util.Map<Long, List<TaskCardFactory.AssignedUserModel>> assignedTaskUsers;

		private UserDetailCache(int userId, int shaleClientId) {
			this.userId = userId;
			this.shaleClientId = shaleClientId;
		}

		private boolean matches(int userId, int shaleClientId) {
			return this.userId == userId && this.shaleClientId == shaleClientId;
		}
	}

	private enum RoleLoadState { IDLE, LOADING, LOADED, ERROR }

	private enum UserField {
		FIRST_NAME {
			@Override
			String value(UserDetailRow user) {
				return user.firstName();
			}

			@Override
			UserProfileUpdateRequest request(UserDetailRow user, String value) {
				return base(user, safeText(value), user.lastName(), user.email(), user.phone(), user.initials(), user.color());
			}
		},
		LAST_NAME {
			@Override
			String value(UserDetailRow user) {
				return user.lastName();
			}

			@Override
			UserProfileUpdateRequest request(UserDetailRow user, String value) {
				return base(user, user.firstName(), safeText(value), user.email(), user.phone(), user.initials(), user.color());
			}
		},
		EMAIL {
			@Override
			String value(UserDetailRow user) {
				return user.email();
			}

			@Override
			UserProfileUpdateRequest request(UserDetailRow user, String value) {
				return base(user, user.firstName(), user.lastName(), safeText(value), user.phone(), user.initials(), user.color());
			}
		},
		PHONE {
			@Override
			String value(UserDetailRow user) {
				return user.phone();
			}

			@Override
			UserProfileUpdateRequest request(UserDetailRow user, String value) {
				return base(user, user.firstName(), user.lastName(), user.email(), safeText(value), user.initials(), user.color());
			}
		},
		INITIALS {
			@Override
			String value(UserDetailRow user) {
				return user.initials();
			}

			@Override
			UserProfileUpdateRequest request(UserDetailRow user, String value) {
				return base(user, user.firstName(), user.lastName(), user.email(), user.phone(), safeText(value), user.color());
			}
		},
		COLOR {
			@Override
			String value(UserDetailRow user) {
				return user.color();
			}

			@Override
			UserProfileUpdateRequest request(UserDetailRow user, String value) {
				return base(user, user.firstName(), user.lastName(), user.email(), user.phone(), user.initials(), safeText(value));
			}
		};

		abstract String value(UserDetailRow user);

		abstract UserProfileUpdateRequest request(UserDetailRow user, String value);

		static UserProfileUpdateRequest base(UserDetailRow user, String firstName, String lastName, String email, String phone, String initials, String color) {
			return new UserProfileUpdateRequest(
					user.id(),
					user.shaleClientId(),
					safeText(firstName),
					safeText(lastName),
					retainUserValue(user.email(),email),
					retainUserValue(user.phone(),phone),
					safeText(initials),
					color,user.rowVer());
		}
	}

    private static String retainUserValue(String baseline,String proposed){return Objects.equals(safeText(baseline),safeText(proposed))?baseline:proposed;}

	private static String safeText(String value) {
		return value == null ? "" : value.trim();
	}

	private static String fallback(String value) {
		return value == null || value.isBlank() ? "—" : value.trim();
	}
}
