package com.shale.ui.controller;

import com.shale.contracts.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import com.shale.core.dto.CaseTaskListItemDto;
import com.shale.core.dto.CaseUpdateDto;
import com.shale.core.dto.RecentCaseUpdateActivityDto;
import com.shale.core.dto.TaskDetailDto;
import com.shale.core.dto.TaskPriorityOptionDto;
import com.shale.core.dto.TaskStatusOptionDto;
import com.shale.contracts.CaseRecords;
import com.shale.contracts.CaseSummaryRecords;
import com.shale.contracts.CaseSummaryRecords.CaseBoardRow;
import com.shale.contracts.UserBoardLanePreferencesRecords;
import com.shale.ui.component.dialog.AppDialogs;
import com.shale.ui.component.dialog.TaskDetailDialog;
import com.shale.ui.component.board.LaneBoardLayout;
import com.shale.ui.component.factory.CaseCardFactory;
import com.shale.ui.component.factory.CaseCardFactory.CaseCardModel;
import com.shale.ui.component.factory.DashboardWidgetFactory;
import com.shale.ui.component.factory.StatusIndicatorFactory;
import com.shale.ui.component.factory.TaskCardFactory;
import com.shale.ui.controller.support.CaseListUiSupport;
import com.shale.ui.notification.AppNotification;
import com.shale.ui.notification.NotificationCenterService;
import com.shale.ui.services.CaseTaskService;
import com.shale.ui.services.PhiReadAuditService;
import com.shale.ui.services.UiRuntimeBridge;
import com.shale.ui.services.LiveUpdateEvents;
import com.shale.ui.services.UserPreferencesService;
import com.shale.ui.state.AppState;
import com.shale.ui.util.AppSectionTabs;
import com.shale.ui.util.ControlStyles;
import com.shale.ui.util.PerfLog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

public final class MyShaleController {

	private static final Logger log = LoggerFactory.getLogger(MyShaleController.class);

	private static final String SORT_NAME = "Name";
	private static final String SORT_INTAKE = "Date of Intake";
	private static final String SORT_SOL = "Statute of Limitations Date";
	private static final String SORT_TORT_NOTICE = "Tort Notice Deadline";
	private static final String SORT_UPDATED_OLDEST = "Last Updated (Oldest)";
	private static final String SORT_UPDATED_NEWEST = "Last Updated (Newest)";
	private static final String MY_TASKS_SORT_DUE_ASC = "Due Date (Soonest)";
	private static final String MY_TASKS_SORT_DUE_DESC = "Due Date (Latest)";
	private static final String MY_TASKS_COLUMN_ORDER_CASE_NAME = "Case Name";
	private static final String MY_TASKS_COLUMN_ORDER_OLDEST_INCOMPLETE_DUE = "Oldest Incomplete Due Date";
	private static final CaseFilterOption ALL_CASES_OPTION = new CaseFilterOption(null, "All Cases");
	private static final PriorityFilterOption ALL_PRIORITIES_OPTION = new PriorityFilterOption(null, "All Priorities");
	private static final MyTasksStatusFilterOption ALL_ACTIVE_TASK_STATUSES_OPTION = new MyTasksStatusFilterOption(MyTasksStatusFilterKind.ALL_ACTIVE, null, null, "All Active");
	private static final MyTasksStatusFilterOption COMPLETED_TASK_STATUS_OPTION = new MyTasksStatusFilterOption(MyTasksStatusFilterKind.COMPLETED, null, null, "Completed");
	private static final MyTasksStatusFilterOption ALL_TASK_STATUSES_OPTION = new MyTasksStatusFilterOption(MyTasksStatusFilterKind.ALL, null, null, "All");
	private static final String SECTION_OVERVIEW = "Overview";
	private static final String SECTION_TASKS = "My Tasks";
	private static final String SECTION_MY_CASES = "My Cases";
	private static final double TASKS_CASE_COLUMN_MIN_WIDTH = 225;
	private static final double TASKS_CASE_COLUMN_PREF_WIDTH = 260;
	private static final double TASKS_CASE_COLUMN_MAX_WIDTH = 300;
	private static final double TASKS_SINGLE_LANE_MAX_WIDTH = 430;
	private static final double MY_CASES_STATUS_COLUMN_MIN_WIDTH = 336;
	private static final double MY_CASES_STATUS_COLUMN_PREF_WIDTH = 376;
	private static final double MY_CASES_STATUS_COLUMN_MAX_WIDTH = 416;
	private static final double OVERVIEW_CARD_GAP = 10;
	private static final double OVERVIEW_SECTION_HORIZONTAL_PADDING = 10;
	private static final double OVERVIEW_COLUMN_GAP = 12;
	private static final double OVERVIEW_PRIMARY_SHARE = 0.625;
	private static final double OVERVIEW_TWO_COLUMN_BREAKPOINT = 800;
	private static final String OVERVIEW_SORT_DUE_ASC = "Due Date (earliest first)";
	private static final String OVERVIEW_SORT_DUE_DESC = "Due Date (latest first)";
	private static final String OVERVIEW_SORT_PRIORITY = "Priority";
	private static final String OVERVIEW_SORT_CASE_NAME = "Case Name";
	private static final String OVERVIEW_SORT_TITLE = "Title";
	private static final String NO_CASE_COLUMN_TITLE = "No Case";
	private static final String MY_TASKS_BOARD_KEY = "my_shale_tasks";
	private static final String MY_TASKS_LANE_TYPE_CASE = "CASE";
	private static final String PREF_MY_TASKS_SORT = "my_shale_tasks.task_sort";
	private static final String PREF_MY_TASKS_SHOW_COMPLETED = "my_shale_tasks.show_completed";
	private static final String PREF_MY_TASKS_PRIORITY_FILTER = "my_shale_tasks.priority_filter";
	private static final String PREF_MY_TASKS_LANE_ORDER = "my_shale_tasks.lane_order";
	private static final String PREF_MY_TASKS_CASE_FILTER = "my_shale_tasks.case_filter";
	private static final double MY_TASKS_GRID_HGAP = 10;
	private static final double MY_TASKS_GRID_VGAP = 10;
	private static final long MY_SHALE_PRIORITY_CACHE_TTL_NANOS = java.util.concurrent.TimeUnit.MINUTES.toNanos(5);
	private static final int IMPORTANT_DATES_WINDOW_DAYS = 30;
	private static final int IMPORTANT_DATES_ROW_LIMIT = 10;
	private static final int NOTIFICATIONS_ROW_LIMIT = 10;
	private static final int RECENT_CASE_ACTIVITY_ROW_LIMIT = 10;
	private static final int INACTIVE_CASE_DAYS = 45;
	private static final int RECENTLY_UPDATED_CASE_DAYS = 7;
	private static final DateTimeFormatter IMPORTANT_DATE_LABEL_FORMATTER = DateTimeFormatter.ofPattern("MMM d");

	@FXML
	private ChoiceBox<String> myTasksSortChoice;
	@FXML
	private ChoiceBox<MyTasksSource> myTasksSourceChoice;
	@FXML
	private ChoiceBox<CaseFilterOption> myTasksCaseFilterChoice;
	@FXML
	private ChoiceBox<PriorityFilterOption> myTasksPriorityFilterChoice;
	@FXML
	private ChoiceBox<MyTasksStatusFilterOption> myTasksStatusFilterChoice;
	@FXML
	private ChoiceBox<String> myTasksColumnOrderChoice;
	@FXML
	private TextField myTasksSearchField;
	@FXML
	private Button myTasksShowCompletedButton;
	@FXML
	private Button myTasksClearAllFiltersButton;
	@FXML
	private Button myTasksBoardViewButton;
	@FXML
	private Button myTasksGridViewButton;
	@FXML
	private ScrollPane myTasksScroll;
	@FXML
	private HBox myTasksList;
	@FXML
	private Label myTasksLoadingLabel;
	@FXML
	private Label myTasksEmptyLabel;
	@FXML
	private Label myTasksErrorLabel;
	@FXML
	private Label myTasksResultCount;
	@FXML
	private HBox sectionTabsBar;
	@FXML
	private ScrollPane sectionTabsScroll;
	@FXML
	private VBox overviewSectionPane;
	@FXML
	private VBox tasksSectionPane;
	@FXML
	private VBox myCasesSectionPane;
	@FXML
	private VBox myTasksPanel;
	@FXML
	private VBox tasksSectionContentHost;
	@FXML
	private VBox myCasesSectionContentHost;
	@FXML
	private VBox overviewMainRow;
	@FXML
	private ScrollPane overviewScroll;
	@FXML
	private Label overviewLoadingLabel;
	@FXML
	private StackPane sectionContentStack;
	@FXML
	private ScrollPane myCasesBoardScroll;
	@FXML
	private HBox myCasesBoardList;
	@FXML
	private Label myCasesLoadingLabel;
	@FXML
	private Label myCasesBoardEmptyLabel;
	@FXML
	private Label myCasesErrorLabel;
	@FXML
	private Label myCasesResultCount;
	@FXML
	private TextField myCasesBoardSearchField;
	@FXML
	private ChoiceBox<String> myCasesBoardSortChoice;
	@FXML
	private ChoiceBox<BoardStatusFilterOption> myCasesBoardStatusFilterChoice;
	@FXML
	private Button myCasesClearAllFiltersButton;

	private CaseRecords caseDao;
	private CaseSummaryRecords caseSummaryDao;
	private java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> myCaseCardDates = java.util.Map.of();
	private CaseTaskService caseTaskService;
	private UserBoardLanePreferencesRecords userBoardLanePreferencesDao;
	private AppState appState;
	private UiRuntimeBridge runtimeBridge;
	private PhiReadAuditService phiReadAuditService;
	private com.shale.ui.services.DashboardPreferences userPreferencesService;
    private com.shale.contracts.DashboardSnapshot snapshot;
    private DashboardActions api;

    public interface DashboardActions extends com.shale.ui.services.DashboardPreferences {
        void openCase(Integer id);
        void request(boolean created, boolean descending, boolean completed);
        void lane(long id, boolean pinned, boolean collapsed);
        void unavailable(String feature);
        void task(long id, Boolean complete);
        void createTask();
    }

    /** Inject before FXMLLoader.initialize so selection listeners restore the same employee settings. */
    public void initDashboard(AppState state, DashboardActions actions, NotificationCenterService notifications,
                              Runnable center, Consumer<Integer> employee) {
        init(state, null, null, null, null, null, null, notifications, center,
                actions::openCase, employee, null);
        api = actions;
        userPreferencesService = actions;
        onOpenTask = id -> actions.task(id, null);
    }

    public void acceptDashboard(com.shale.contracts.DashboardSnapshot value) {
        if (api == null || appState == null || !Objects.equals(appState.getUserId(), value.employee())
                || !Objects.equals(appState.getShaleClientId(), value.tenant())) return;
        if (value.equals(snapshot)) return;
        snapshot = value;
        int tenant = value.tenant(), employee = value.employee(), generation = ++taskLoadGeneration;
        myCaseCardDates = taskCaseCardDates = value.dates();
        myAssignedCasesBoard = value.cases().stream().map(this::toVm).toList();
        cachedCasesUserId = employee;
        cachedCasesTenantId = tenant;
        myCasesLoadedOnce = caseStatusOptionsInitialized = true;
        loadingMyCases = myCasesLoadFailed = myCasesDirty = false;
        statusFilterOptions = value.caseStatuses().stream().map(status -> new CaseListUiSupport.StatusFilterOption(
                status.id(), safe(status.name()).isBlank() ? ("Status #" + status.id()) : safe(status.name()),
                CaseRecords.isTerminalStatus(status))).toList();
        syncMyCasesBoardStatusFilterOptions();
        applyPendingMyCaseSummaryStatusFilter();
        pinnedTaskLaneCaseIds.clear();
        collapsedTaskLaneCaseIds.clear();
        for (var key : value.pinned()) addLane(pinnedTaskLaneCaseIds, key);
        for (var key : value.collapsed()) addLane(collapsedTaskLaneCaseIds, key);
        myTaskPrioritiesById = value.priorities().stream().collect(java.util.stream.Collectors.toMap(
                TaskPriorityOptionDto::id, option -> safe(option.name()).isBlank()
                        ? "Priority #" + option.id() : option.name().trim(), (x,y) -> x, LinkedHashMap::new));
        myTaskStatusOptions = value.statuses();
        myTaskAssignedUsers = value.assignees().stream().collect(java.util.stream.Collectors.groupingBy(
                row -> row.taskId(), java.util.stream.Collectors.mapping(
                        row -> new TaskCardFactory.AssignedUserModel(row.userId(), row.displayName(), row.color()),
                        java.util.stream.Collectors.toList())));
        syncMyTaskPriorityFilterOptions();
        syncMyTaskStatusFilterOptions();
        taskPrioritiesHydrated = taskStatusesHydrated = taskAssignedUsersHydrated = true;
        applyTasks(generation, tenant, employee, value.tasks(), PerfLog.start());
        renderMyCasesBoard();
    }

    private static void addLane(Set<Long> target, String key) {
        try { if (Long.parseLong(key) > 0) target.add(Long.parseLong(key)); }
        catch (NumberFormatException ignored) { /* Skip an invalid legacy lane key. */ }
    }
	private NotificationCenterService notificationCenterService;
	private Runnable onOpenNotificationCenter;
	private Consumer<Integer> onOpenCase;
	private Consumer<Integer> onOpenUser;
	private Consumer<Long> onOpenTask = this::showTaskDetailPopup;
	private CaseCardFactory caseCardFactory;
	private TaskCardFactory taskCardFactory;
	private Consumer<UiRuntimeBridge.CaseUpdatedEvent> liveCaseUpdatedHandler;
	private Consumer<UiRuntimeBridge.EntityUpdatedEvent> casePresentationUpdatedHandler;
	private boolean liveSubscribed;
	private final AtomicBoolean taskDetailDialogInFlight = new AtomicBoolean(false);

	private int taskLoadGeneration = 0;
	private int myCasesBoardLoadGeneration = 0;
	private int recentCaseActivityLoadGeneration = 0;

	private List<CaseTaskListItemDto> myTasks = List.of();
	private java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> taskCaseCardDates = java.util.Map.of();
	private List<TaskStatusOptionDto> myTaskStatusOptions = List.of();
	private java.util.Map<Long, List<TaskCardFactory.AssignedUserModel>> myTaskAssignedUsers = java.util.Map.of();
	private java.util.Map<Integer, String> myTaskPrioritiesById = java.util.Map.of();
	private java.util.Map<Integer, String> cachedPriorityNamesById = java.util.Map.of();
	private Integer cachedPriorityTenantId;
	private long cachedPriorityLoadedAtNanos;
	private List<CaseCardVm> myAssignedCasesBoard = List.of();
	private List<RecentCaseActivityItem> recentCaseActivities = List.of();
	private boolean loadingOverview;
	private boolean loadingMyTasks;
	private boolean loadingMyCases;
	private boolean myTasksLoadedOnce;
	private boolean myTasksDirty = true;
	private boolean myCasesLoadedOnce;
	private boolean myCasesDirty = true;
	private String lastMyCasesBoardRenderSignature = "";
	private Integer cachedTasksUserId;
	private Integer cachedTasksTenantId;
	private Integer cachedCasesUserId;
	private Integer cachedCasesTenantId;
	private boolean myCasesLoadFailed;
	private boolean myTasksLoadFailed;
	private boolean caseStatusOptionsInitialized;
	private boolean loadingRecentCaseActivity;
	private boolean recentCaseActivityLoadFailed;
	private boolean showCompletedMyTasks;
	private final Set<Long> pinnedTaskLaneCaseIds = new LinkedHashSet<>();
	private final Set<Long> collapsedTaskLaneCaseIds = new LinkedHashSet<>();
	private List<CaseListUiSupport.StatusFilterOption> statusFilterOptions = List.of();
	private final Map<String, Button> sectionTabs = new LinkedHashMap<>();
	private String activeSection = SECTION_OVERVIEW;
	private boolean suppressMyTaskPreferenceWrites;
	private boolean suppressMyTasksFilterEvents;
	private boolean suppressMyCasesFilterEvents;
	private MyTasksViewMode myTasksViewMode = MyTasksViewMode.BOARD;
	private Integer preferredMyTasksPriorityFilterId;
	private Long preferredMyTasksCaseFilterId;
	private String overviewSearchText = "";
	private Integer overviewPriorityFilterId;
	private Long overviewCaseFilterId;
	private boolean overviewOverdueOnly;
	private String overviewSortMode = OVERVIEW_SORT_DUE_ASC;
	private VBox overviewSectionsContainer;
	private VBox overviewWidgetsContainer;
	private GridPane overviewDashboard;
	private ColumnConstraints overviewPrimaryColumnConstraint;
	private ColumnConstraints overviewBriefingColumnConstraint;
	private boolean overviewColumnsStacked;
	private TextField overviewSearchFieldControl;
	private ChoiceBox<PriorityFilterOption> overviewPriorityChoiceControl;
	private ChoiceBox<CaseFilterOption> overviewCaseChoiceControl;
	private CheckBox overviewOverdueOnlyCheckControl;
	private ChoiceBox<String> overviewSortChoiceControl;
	private boolean suppressOverviewControlEvents;
	private static final BoardStatusFilterOption ALL_BOARD_STATUSES_OPTION = new BoardStatusFilterOption(null, "All Statuses");
	private FlowPane myTasksGrid;
	private boolean notificationWidgetRefreshListenerAttached;
	private boolean overviewWidgetRenderQueued;
	private boolean taskPrioritiesHydrated;
	private boolean taskStatusesHydrated;
	private boolean taskAssignedUsersHydrated;
	private Integer pendingMyCaseSummaryStatusFilterId;

	private enum MyTasksViewMode {
		BOARD,
		GRID
	}

	private enum MyTasksStatusFilterKind {
		ALL_ACTIVE,
		STATUS,
		COMPLETED,
		ALL
	}

	private enum MyTasksSource {
		ASSIGNED_TO_ME("Assigned to Me"),
		CREATED_BY_ME("Created by Me");

		private final String label;

		MyTasksSource(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	private MyTasksSource myTasksSource = MyTasksSource.ASSIGNED_TO_ME;
	private boolean dedicatedTasksMode;

	private final ExecutorService casesDbExec = Executors.newSingleThreadExecutor(r ->
	{
		Thread t = new Thread(r, "my-shale-cases-loader");
		t.setDaemon(true);
		return t;
	});
	private final ExecutorService tasksDbExec = Executors.newSingleThreadExecutor(r ->
	{
		Thread t = new Thread(r, "my-shale-tasks-loader");
		t.setDaemon(true);
		return t;
	});
	private final ExecutorService taskMetadataDbExec = Executors.newFixedThreadPool(3, r ->
	{
		Thread t = new Thread(r, "my-shale-task-metadata-loader");
		t.setDaemon(true);
		return t;
	});
	private final ExecutorService prefsDbExec = Executors.newSingleThreadExecutor(r ->
	{
		Thread t = new Thread(r, "my-shale-prefs-loader");
		t.setDaemon(true);
		return t;
	});

	public void init(
			AppState appState,
			UiRuntimeBridge runtimeBridge,
			CaseRecords caseDao,
			CaseSummaryRecords caseSummaryDao,
			CaseTaskService caseTaskService,
			UserBoardLanePreferencesRecords userBoardLanePreferencesDao,
			UserPreferencesService userPreferencesService,
			NotificationCenterService notificationCenterService,
			Runnable onOpenNotificationCenter,
			Consumer<Integer> onOpenCase,
			Consumer<Integer> onOpenUser,
			PhiReadAuditService phiReadAuditService) {
		this.caseDao = caseDao;
		this.caseSummaryDao = caseSummaryDao;
		this.caseTaskService = caseTaskService;
		this.userBoardLanePreferencesDao = userBoardLanePreferencesDao;
		this.userPreferencesService = userPreferencesService;
		this.notificationCenterService = notificationCenterService;
		this.onOpenNotificationCenter = onOpenNotificationCenter;
		this.appState = appState;
		this.runtimeBridge = runtimeBridge;
		this.phiReadAuditService = phiReadAuditService;
		PerfLog.log("CTRL", "start", "controller=MyShaleController page=my_shale userId=" + (appState == null ? null : appState.getUserId()));
		this.onOpenCase = onOpenCase;
		this.onOpenUser = onOpenUser;
		this.caseCardFactory = new CaseCardFactory(onOpenCase);
		this.taskCardFactory = new TaskCardFactory(
				this::openTask,
				this::onToggleMyTaskComplete,
				onOpenCase,
				onOpenUser == null ? id ->
				{
				} : onOpenUser);
		attachNotificationWidgetRefreshListener();
	}

	@FXML
	private void initialize() {
		long layoutStart = PerfLog.start();
		PerfLog.log("STARTUP", "start", "page=my_shale phase=layout_initialization");
		setupSections();
		applySectionSelectionState(activeSection);
		configureSectionSizing();
		PerfLog.logDone("STARTUP", "page=my_shale phase=layout_placeholders_visible", layoutStart);
		applyMyTasksSemanticControls();
		applyRemainingSemanticControls();

		if (myTasksSortChoice != null) {
			myTasksSortChoice.getItems().setAll(MY_TASKS_SORT_DUE_ASC, MY_TASKS_SORT_DUE_DESC);
			myTasksSortChoice.getSelectionModel().select(restoreMyTasksSortPreference());
			myTasksSortChoice.getSelectionModel().selectedItemProperty()
					.addListener((obs, oldV, newV) -> {
						persistMyTasksSortPreference(newV);
						refreshMyTasks();
					});
		}
		if (myTasksSourceChoice != null) {
			myTasksSourceChoice.getItems().setAll(MyTasksSource.values());
			myTasksSourceChoice.getSelectionModel().select(MyTasksSource.ASSIGNED_TO_ME);
			myTasksSourceChoice.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
				MyTasksSource selected = newV == null ? MyTasksSource.ASSIGNED_TO_ME : newV;
				if (selected == myTasksSource) {
					return;
				}
				myTasksSource = selected;
				if (!suppressMyTasksFilterEvents) {
					refreshMyTasks();
				}
			});
		}
		if (myTasksCaseFilterChoice != null) {
			myTasksCaseFilterChoice.getItems().setAll(ALL_CASES_OPTION);
			myTasksCaseFilterChoice.getSelectionModel().select(ALL_CASES_OPTION);
			myTasksCaseFilterChoice.getSelectionModel().selectedItemProperty()
					.addListener((obs, oldV, newV) -> {
						persistMyTasksCaseFilterPreference(newV);
						if (!suppressMyTasksFilterEvents) {
							renderMyTasks();
						}
					});
		}
		if (myTasksPriorityFilterChoice != null) {
			myTasksPriorityFilterChoice.getItems().setAll(ALL_PRIORITIES_OPTION);
			myTasksPriorityFilterChoice.getSelectionModel().select(ALL_PRIORITIES_OPTION);
			myTasksPriorityFilterChoice.getSelectionModel().selectedItemProperty()
					.addListener((obs, oldV, newV) -> {
						persistMyTasksPriorityFilterPreference(newV);
						if (!suppressMyTasksFilterEvents) {
							renderMyTasks();
						}
					});
		}
		if (myTasksStatusFilterChoice != null) {
			myTasksStatusFilterChoice.getItems().setAll(ALL_ACTIVE_TASK_STATUSES_OPTION, COMPLETED_TASK_STATUS_OPTION, ALL_TASK_STATUSES_OPTION);
			myTasksStatusFilterChoice.getSelectionModel().select(ALL_ACTIVE_TASK_STATUSES_OPTION);
			myTasksStatusFilterChoice.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
				if (!suppressMyTasksFilterEvents) {
					renderMyTasks();
				}
			});
		}
		if (myTasksColumnOrderChoice != null) {
			myTasksColumnOrderChoice.getItems().setAll(
					MY_TASKS_COLUMN_ORDER_CASE_NAME,
					MY_TASKS_COLUMN_ORDER_OLDEST_INCOMPLETE_DUE);
			myTasksColumnOrderChoice.getSelectionModel().select(restoreMyTasksLaneOrderPreference());
			myTasksColumnOrderChoice.getSelectionModel().selectedItemProperty()
					.addListener((obs, oldV, newV) -> {
						persistMyTasksLaneOrderPreference(newV);
						renderMyTasks();
					});
		}
		if (myTasksSearchField != null) {
			myTasksSearchField.textProperty().addListener((obs, oldV, newV) -> {
				if (!suppressMyTasksFilterEvents) {
					renderMyTasks();
				}
			});
		}
		if (api != null && myTasksShowCompletedButton != null
                && myTasksShowCompletedButton.getParent() instanceof javafx.scene.layout.Pane toolbar) {
            Button add = new Button("New Task");
            add.setId("newDashboardTask");
            ControlStyles.apply(add, ControlStyles.Purpose.SECONDARY);
            add.setOnAction(event -> api.createTask());
            toolbar.getChildren().add(add);
        }
        if (myTasksShowCompletedButton != null) {
			showCompletedMyTasks = restoreMyTasksShowCompletedPreference();
			myTasksShowCompletedButton.setOnAction(e ->
			{
				showCompletedMyTasks = !showCompletedMyTasks;
				persistMyTasksShowCompletedPreference(showCompletedMyTasks);
				updateMyTasksCompletionToggleLabel();
				refreshMyTasks();
			});
			updateMyTasksCompletionToggleLabel();
		}
		if (myTasksBoardViewButton != null) {
			myTasksBoardViewButton.setOnAction(e -> setMyTasksViewMode(MyTasksViewMode.BOARD));
		}
		if (myTasksGridViewButton != null) {
			myTasksGridViewButton.setOnAction(e -> setMyTasksViewMode(MyTasksViewMode.GRID));
		}
		if (myTasksClearAllFiltersButton != null) {
			myTasksClearAllFiltersButton.setOnAction(e -> clearAllMyTasksFilters());
		}
		updateMyTasksViewToggleStyles();
		preferredMyTasksPriorityFilterId = restoreMyTasksPriorityFilterPreference();
		preferredMyTasksCaseFilterId = restoreMyTasksCaseFilterPreference();
		if (myCasesBoardSortChoice != null) {
			myCasesBoardSortChoice.getItems().setAll(SORT_NAME, SORT_INTAKE, SORT_SOL, SORT_TORT_NOTICE, SORT_UPDATED_OLDEST, SORT_UPDATED_NEWEST);
			myCasesBoardSortChoice.getSelectionModel().select(SORT_NAME);
			myCasesBoardSortChoice.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> renderMyCasesBoard());
		}
		if (myCasesBoardSearchField != null) {
			myCasesBoardSearchField.textProperty().addListener((obs, oldV, newV) -> {
				if (!suppressMyCasesFilterEvents) {
					renderMyCasesBoard();
				}
			});
		}
		if (myCasesBoardStatusFilterChoice != null) {
			myCasesBoardStatusFilterChoice.getItems().setAll(ALL_BOARD_STATUSES_OPTION);
			myCasesBoardStatusFilterChoice.getSelectionModel().select(ALL_BOARD_STATUSES_OPTION);
			myCasesBoardStatusFilterChoice.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
				if (!suppressMyCasesFilterEvents) {
					renderMyCasesBoard();
				}
			});
		}
		if (myCasesClearAllFiltersButton != null) {
			myCasesClearAllFiltersButton.setOnAction(e -> clearAllMyCasesFilters());
		}

		reloadStatusFilterOptionsAndThen(() -> {
			caseStatusOptionsInitialized = true;
			ensureMyCasesFresh(false);
			renderMyCasesBoard();
		});

		Platform.runLater(() -> onSectionSelected(dedicatedTasksMode ? SECTION_TASKS : SECTION_OVERVIEW));

		if (myCasesSectionPane != null) {
			myCasesSectionPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
				log.debug("My Cases live scene changed oldPresent={} newPresent={}", oldScene != null, newScene != null);
				if (newScene == null) unsubscribeLiveCaseUpdates();
				else subscribeLiveCaseUpdates();
			});
		}
		subscribeLiveCaseUpdates();
	}

	/**
	 * Presents the existing My Tasks board as the dedicated Tasks route. The board,
	 * filters, preferences, handlers, card factory, and scroll owner stay singular;
	 * only the surrounding route chrome and initially selected section change.
	 */
	public void configureDedicatedTasksMode() {
		dedicatedTasksMode = true;
		setVisibleManaged(sectionTabsScroll, false);
		unsubscribeLiveCaseUpdates();
		onSectionSelected(SECTION_TASKS);
	}

	private void applyMyTasksSemanticControls() {
		if (myTasksSortChoice != null) ControlStyles.formControl(myTasksSortChoice);
		if (myTasksSourceChoice != null) ControlStyles.formControl(myTasksSourceChoice);
		if (myTasksCaseFilterChoice != null) ControlStyles.formControl(myTasksCaseFilterChoice);
		if (myTasksPriorityFilterChoice != null) ControlStyles.formControl(myTasksPriorityFilterChoice);
		if (myTasksStatusFilterChoice != null) ControlStyles.formControl(myTasksStatusFilterChoice);
		if (myTasksColumnOrderChoice != null) ControlStyles.formControl(myTasksColumnOrderChoice);
		if (myTasksSearchField != null) ControlStyles.formControl(myTasksSearchField);
		if (myTasksShowCompletedButton != null) ControlStyles.apply(myTasksShowCompletedButton, ControlStyles.Purpose.SECONDARY, ControlStyles.Size.SMALL);
		if (myTasksClearAllFiltersButton != null) ControlStyles.apply(myTasksClearAllFiltersButton, ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL);
		if (myTasksBoardViewButton != null) ControlStyles.apply(myTasksBoardViewButton, ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL);
		if (myTasksGridViewButton != null) ControlStyles.apply(myTasksGridViewButton, ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL);
	}

	private void applyRemainingSemanticControls() {
		if (myCasesBoardSearchField != null) ControlStyles.formControl(myCasesBoardSearchField);
		if (myCasesBoardStatusFilterChoice != null) ControlStyles.formControl(myCasesBoardStatusFilterChoice);
		if (myCasesBoardSortChoice != null) ControlStyles.formControl(myCasesBoardSortChoice);
		if (myCasesClearAllFiltersButton != null) {
			ControlStyles.apply(myCasesClearAllFiltersButton, ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL);
		}
	}

	private void configureSectionSizing() {
		if (sectionContentStack != null) {
			sectionContentStack.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
		if (overviewSectionPane != null) {
			overviewSectionPane.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
			StackPane.setAlignment(overviewSectionPane, Pos.TOP_LEFT);
		}
		if (overviewScroll != null) {
			VBox.setVgrow(overviewScroll, Priority.ALWAYS);
			overviewScroll.setFitToWidth(true);
			overviewScroll.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
		if (overviewMainRow != null) {
			VBox.setVgrow(overviewMainRow, Priority.ALWAYS);
			overviewMainRow.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
		if (tasksSectionPane != null) {
			tasksSectionPane.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
			StackPane.setAlignment(tasksSectionPane, Pos.TOP_LEFT);
		}
		if (myCasesSectionPane != null) {
			myCasesSectionPane.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
			StackPane.setAlignment(myCasesSectionPane, Pos.TOP_LEFT);
		}
		if (tasksSectionContentHost != null) {
			VBox.setVgrow(tasksSectionContentHost, Priority.ALWAYS);
			tasksSectionContentHost.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
		if (myCasesSectionContentHost != null) {
			VBox.setVgrow(myCasesSectionContentHost, Priority.ALWAYS);
			myCasesSectionContentHost.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
		if (myTasksPanel != null) {
			VBox.setVgrow(myTasksPanel, Priority.ALWAYS);
			myTasksPanel.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
		if (myTasksScroll != null) {
			VBox.setVgrow(myTasksScroll, Priority.ALWAYS);
			myTasksScroll.setFitToHeight(true);
			myTasksScroll.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
		if (myCasesBoardScroll != null) {
			VBox.setVgrow(myCasesBoardScroll, Priority.ALWAYS);
			myCasesBoardScroll.setFitToHeight(true);
			myCasesBoardScroll.setFitToWidth(false);
			myCasesBoardScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
			myCasesBoardScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
			myCasesBoardScroll.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
		}
	}

	private void setupSections() {
		if (sectionTabsBar == null) {
			return;
		}
		sectionTabs.clear();
		sectionTabs.putAll(AppSectionTabs.buildTabs(
				sectionTabsBar,
				List.of(
						new AppSectionTabs.TabSpec<>(SECTION_OVERVIEW, SECTION_OVERVIEW),
						new AppSectionTabs.TabSpec<>(SECTION_TASKS, SECTION_TASKS),
						new AppSectionTabs.TabSpec<>(SECTION_MY_CASES, SECTION_MY_CASES)),
				this::onSectionSelected));
	}

	private void onSectionSelected(String section) {
		if (section == null) {
			return;
		}
		long switchStartNanos = PerfLog.start();
		String selectedSection = applySectionSelectionState(section);
		boolean showOverview = SECTION_OVERVIEW.equals(selectedSection);
		boolean showTasks = SECTION_TASKS.equals(selectedSection);
		boolean showMyCases = SECTION_MY_CASES.equals(selectedSection);
		if (showOverview) {
			primeTasksLoadingStateForFirstLoad();
			if (myTasksLoadedOnce && !myTasksDirty && !loadingMyTasks) {
				renderMyOverview();
			}
			ensureMyTasksFresh(false);
			ensureMyCasesFresh(false);
		}
		if (showTasks) {
			primeTasksLoadingStateForFirstLoad();
			attachTasksPanel(tasksSectionContentHost);
			if (myTasksLoadedOnce || loadingMyTasks) {
				renderMyTasks();
			}
			ensureMyTasksFresh(false);
		}
		if (showMyCases) {
			primeMyCasesLoadingStateForFirstLoad();
			if (myCasesLoadedOnce || loadingMyCases) {
				renderMyCasesBoard();
			}
			ensureMyCasesFresh(false);
		}
		PerfLog.logDone("RENDER", "panel=my_shale_sections section=" + selectedSection, switchStartNanos);
	}

	private String applySectionSelectionState(String requestedSection) {
		String selectedSection = sectionTabs.containsKey(requestedSection) ? requestedSection : SECTION_OVERVIEW;
		activeSection = selectedSection;
		Button activeButton = sectionTabs.get(selectedSection);
		AppSectionTabs.setActive(activeButton, sectionTabs.values());
		boolean showOverview = SECTION_OVERVIEW.equals(selectedSection);
		boolean showTasks = SECTION_TASKS.equals(selectedSection);
		boolean showMyCases = SECTION_MY_CASES.equals(selectedSection);
		setVisibleManaged(overviewSectionPane, showOverview);
		setVisibleManaged(tasksSectionPane, showTasks);
		setVisibleManaged(myCasesSectionPane, showMyCases);
		return selectedSection;
	}

	private void primeTasksLoadingStateForFirstLoad() {
		if (!myTasksLoadedOnce && !loadingMyTasks) {
			loadingOverview = true;
		}
	}

	private void primeMyCasesLoadingStateForFirstLoad() {
		// Intentionally left blank: loadingMyCases should only be controlled
		// by refreshMyCasesBoard(...), which owns in-flight state.
	}

	private void attachTasksPanel(Pane host) {
		if (host == null || myTasksPanel == null) {
			return;
		}
		var parent = myTasksPanel.getParent();
		if (parent instanceof HBox hBoxParent) {
			hBoxParent.getChildren().remove(myTasksPanel);
		} else if (parent instanceof VBox vBoxParent) {
			vBoxParent.getChildren().remove(myTasksPanel);
		}
		if (!host.getChildren().contains(myTasksPanel)) {
			host.getChildren().add(myTasksPanel);
		}
		if (host instanceof VBox) {
			VBox.setVgrow(myTasksPanel, Priority.ALWAYS);
			myTasksPanel.setPrefHeight(Region.USE_COMPUTED_SIZE);
		}
		if (host instanceof HBox) {
			HBox.setHgrow(myTasksPanel, Priority.ALWAYS);
		}
		myTasksPanel.setMaxHeight(Double.MAX_VALUE);
		myTasksPanel.setMaxWidth(Double.MAX_VALUE);
	}

	private void subscribeLiveCaseUpdates() {
		if (dedicatedTasksMode) {
			return;
		}
		if (runtimeBridge == null) {
			log.debug("My Cases live subscribe skipped: runtimeBridge is null");
			return;
		}
		if (liveSubscribed) {
			log.debug("My Cases live subscribe skipped: already subscribed");
			return;
		}

		liveCaseUpdatedHandler = this::handleLiveCaseUpdatedEvent;
		runtimeBridge.subscribeCaseUpdated(liveCaseUpdatedHandler);
		casePresentationUpdatedHandler = event -> {
			if (event != null && appState != null && LiveUpdateEvents.ENTITY_CASE_DATE_PRESENTATION.equals(event.entityType())
					&& java.util.Objects.equals(appState.getShaleClientId(), event.shaleClientId())) {
				Object purpose=event.patch()==null?null:event.patch().get("purpose");
				if (com.shale.core.model.CaseDatePresentationPurpose.CASE_CARD.name().equals(String.valueOf(purpose))) Platform.runLater(this::refreshMyCasesBoard);
			}
		};
		runtimeBridge.subscribeEntityUpdated(casePresentationUpdatedHandler);
		liveSubscribed = true;
		log.debug("My Cases live subscribed to case updates");
	}

	private void unsubscribeLiveCaseUpdates() {
		if (!liveSubscribed || runtimeBridge == null || liveCaseUpdatedHandler == null) {
			return;
		}
		runtimeBridge.unsubscribeCaseUpdated(liveCaseUpdatedHandler);
		if (casePresentationUpdatedHandler != null) runtimeBridge.unsubscribeEntityUpdated(casePresentationUpdatedHandler);
		liveSubscribed = false;
		log.debug("My Cases live unsubscribed from case updates");
	}

	private void handleLiveCaseUpdatedEvent(UiRuntimeBridge.CaseUpdatedEvent event) {
		String mine = runtimeBridge == null ? "" : runtimeBridge.getClientInstanceId();
		log.debug("My Cases live event received caseId={} updatedByUserId={} ownInstance={} eventInstancePresent={} patchPresent={}",
				event.caseId(), event.updatedByUserId(), !mine.isBlank(),
				event.clientInstanceId() != null && !event.clientInstanceId().isBlank(),
				event.rawPatchJson() != null && !event.rawPatchJson().isBlank());

		if (!mine.isBlank() && mine.equals(event.clientInstanceId())) {
			log.debug("My Cases live event ignored: own echo");
			return;
		}

		log.debug("My Cases live event accepted; invalidating assigned-case snapshot");
		myCasesDirty = true;
		refreshMyCasesBoard(true);
		refreshRecentCaseActivity();
	}

	private void reloadStatusFilterOptionsAndThen(Runnable onLoaded) {
		Integer tenantId = appState == null ? null : appState.getShaleClientId();
		if (tenantId == null || tenantId <= 0 || caseDao == null) {
			statusFilterOptions = List.of();
			onLoaded.run();
			return;
		}

		casesDbExec.submit(() ->
		{
			long statusStartNanos = PerfLog.start();
			PerfLog.log("DAO", "start", "method=listStatusesForTenant page=my_shale organizationId=" + tenantId);
			List<CaseRecords.StatusRow> statuses = caseDao.listStatusesForTenant(tenantId);
			PerfLog.logDone("DAO", "method=listStatusesForTenant page=my_shale organizationId=" + tenantId + " rows=" + (statuses == null ? 0 : statuses.size()), statusStartNanos);
			List<CaseListUiSupport.StatusFilterOption> options = statuses == null
					? List.of()
					: statuses.stream()
							.filter(Objects::nonNull)
							.map(status -> new CaseListUiSupport.StatusFilterOption(
									status.id(),
									safe(status.name()).isBlank() ? ("Status #" + status.id()) : safe(status.name()),
									CaseRecords.isTerminalStatus(status)))
							.toList();

			Platform.runLater(() ->
			{
				statusFilterOptions = options;
				onLoaded.run();
				syncMyCasesBoardStatusFilterOptions();
				applyPendingMyCaseSummaryStatusFilter();
				renderOverviewWidgets();
			});
		});
	}

	private Node buildCaseCard(CaseCardVm vm) {
		return caseCardFactory.create(new CaseCardModel(
				vm.id,
				vm.name,
				vm.responsibleAttorney,
				vm.responsibleAttorneyColor,
				vm.nonEngagementLetterSent,
				vm.primaryStatusName,
				vm.primaryStatusColor,
				vm.practiceAreaColor,
				CaseCardFactory.toPresentationDates(myCaseCardDates.getOrDefault(vm.id, List.of()))));
	}

	private void refreshMyTasks() {
		refreshMyTasks(true);
	}

	private void ensureMyTasksFresh(boolean force) {
		invalidateTaskCacheIfContextChanged();
		if (!force && myTasksLoadedOnce && !myTasksDirty && !loadingMyTasks) {
			PerfLog.log("CTRL", "cache_hit", "panel=my_tasks page=my_shale");
			return;
		}
		refreshMyTasks(force);
	}

	private void invalidateTaskCacheIfContextChanged() {
		Integer currentUserId = appState == null ? null : appState.getUserId();
		Integer currentTenantId = appState == null ? null : appState.getShaleClientId();
		if (!Objects.equals(cachedTasksUserId, currentUserId) || !Objects.equals(cachedTasksTenantId, currentTenantId)) {
			myTasksLoadedOnce = false;
			myTasksDirty = true;
			cachedPriorityTenantId = null;
			cachedPriorityNamesById = java.util.Map.of();
			cachedPriorityLoadedAtNanos = 0L;
		}
	}

	private void renderActiveTaskViews() {
		if (SECTION_OVERVIEW.equals(activeSection)) {
			renderMyOverview();
			return;
		}
		if (SECTION_TASKS.equals(activeSection)) {
			renderMyTasks();
		}
	}

	private java.util.Map<Integer, String> loadMyShalePriorityNames(int shaleClientId) {
		long now = System.nanoTime();
		if (Objects.equals(cachedPriorityTenantId, shaleClientId)
				&& cachedPriorityLoadedAtNanos > 0L
				&& now - cachedPriorityLoadedAtNanos < MY_SHALE_PRIORITY_CACHE_TTL_NANOS) {
			PerfLog.log("DAO", "cache_hit", "method=loadActivePriorities page=my_shale organizationId=" + shaleClientId + " rows=" + cachedPriorityNamesById.size());
			return cachedPriorityNamesById;
		}

		long prioritiesLoadStartNanos = PerfLog.start();
		PerfLog.log("DAO", "start", "method=loadActivePriorities page=my_shale organizationId=" + shaleClientId);
		java.util.Map<Integer, String> prioritiesById = caseTaskService.loadActivePriorities(shaleClientId).stream()
				.filter(Objects::nonNull)
				.collect(java.util.stream.Collectors.toMap(
						TaskPriorityOptionDto::id,
						option -> safe(option.name()).isBlank() ? ("Priority #" + option.id()) : option.name().trim(),
						(existing, replacement) -> existing,
						java.util.LinkedHashMap::new));
		cachedPriorityTenantId = shaleClientId;
		cachedPriorityNamesById = prioritiesById;
		cachedPriorityLoadedAtNanos = System.nanoTime();
		PerfLog.logDone("DAO", "method=loadActivePriorities page=my_shale organizationId=" + shaleClientId + " rows=" + prioritiesById.size(), prioritiesLoadStartNanos);
		return prioritiesById;
	}

	private void refreshMyTasks(boolean force) {
        if (api != null) {
            if (force) api.request(myTasksSource == MyTasksSource.CREATED_BY_ME,
                    selectedMyTaskSort() == CaseTaskService.MyTasksSortOption.DUE_DATE_DESC, showCompletedMyTasks);
            return;
        }
		if (caseTaskService == null || appState == null) return;
		if (loadingMyTasks && !force) return;
		loadingOverview = true;
		loadingMyTasks = true;
		myTasksLoadFailed = false;
		renderActiveTaskViews();
		Integer tenant = appState.getShaleClientId();
		Integer user = appState.getUserId();
		if (tenant == null || tenant <= 0 || user == null || user <= 0) {
			myTasks = List.of();
			loadingOverview = loadingMyTasks = false;
			myTasksLoadedOnce = true;
			myTasksDirty = false;
			renderActiveTaskViews();
			return;
		}

		final int tenantAtSubmit = tenant;
		final int userAtSubmit = user;
		final int generation = ++taskLoadGeneration;
		final long initializationNanos = PerfLog.start();
		final CaseTaskService.MyTasksSortOption sort = selectedMyTaskSort();
		final boolean includeCompleted = showCompletedMyTasks;
		final MyTasksSource source = myTasksSource;
		taskPrioritiesHydrated = taskStatusesHydrated = taskAssignedUsersHydrated = false;
		PerfLog.log("STARTUP", "start", "page=my_shale phase=initialization generation=" + generation);

		// Lookup metadata has no dependency on the task query. Submit it immediately on a
		// multi-thread executor; every DAO call obtains its own tenant-scoped connection.
		submitTaskMetadataLoad("priorities", generation, tenantAtSubmit, userAtSubmit, () -> {
			Map<Integer, String> result = loadMyShalePriorityNames(tenantAtSubmit);
			runOnFx(() -> applyPriorities(generation, tenantAtSubmit, userAtSubmit, result));
		});
		submitTaskMetadataLoad("statuses", generation, tenantAtSubmit, userAtSubmit, () -> {
			List<TaskStatusOptionDto> result = caseTaskService.loadActiveTaskStatuses(tenantAtSubmit);
			runOnFx(() -> applyStatuses(generation, tenantAtSubmit, userAtSubmit, result));
		});

		long submitted = System.nanoTime();
		PerfLog.log("STARTUP", "submitted", "page=my_shale load=tasks generation=" + generation);
		tasksDbExec.submit(() -> {
			long started = System.nanoTime();
			PerfLog.log("EXECUTOR", "start", "page=my_shale load=tasks queueMs=" + nanosToMillis(started - submitted));
			try {
				List<CaseTaskListItemDto> result = source == MyTasksSource.CREATED_BY_ME
						? caseTaskService.loadTasksCreatedByUser(tenantAtSubmit, userAtSubmit, sort, includeCompleted)
						: caseTaskService.loadMyTasks(tenantAtSubmit, userAtSubmit, sort, includeCompleted);
				List<CaseTaskListItemDto> tasks = result == null ? List.of() : List.copyOf(result);
				var cardDates = caseSummaryDao.resolveCardDates(tasks.stream().map(CaseTaskListItemDto::caseId)
						.filter(id -> id > 0).distinct().toList(), tenantAtSubmit, userAtSubmit);
				taskCaseCardDates = cardDates;
				runOnFx(() -> applyTasks(generation, tenantAtSubmit, userAtSubmit, tasks, initializationNanos));

				// Assignees depend only on task ids, not on priorities/statuses or FX rendering.
				List<Long> ids = tasks.stream().map(CaseTaskListItemDto::id).toList();
				submitTaskMetadataLoad("assigned_users", generation, tenantAtSubmit, userAtSubmit, () -> {
					Map<Long, List<TaskCardFactory.AssignedUserModel>> assigned = ids.isEmpty() ? Map.of()
							: caseTaskService.loadAssignedUsersForTasks(ids, tenantAtSubmit).stream().collect(
									java.util.stream.Collectors.groupingBy(CaseTaskService.TaskAssignedUsersByTask::taskId,
											java.util.stream.Collectors.mapping(row -> new TaskCardFactory.AssignedUserModel(
													row.userId(), row.displayName(), row.color()), java.util.stream.Collectors.toList())));
					runOnFx(() -> applyAssignedUsers(generation, tenantAtSubmit, userAtSubmit, assigned));
				});
			} catch (Exception ex) {
				log.warn("My tasks load failed: {}", ex.getMessage());
				runOnFx(() -> {
					if (!isCurrentTaskLoad(generation, tenantAtSubmit, userAtSubmit)) return;
					loadingOverview = loadingMyTasks = false;
					myTasksLoadFailed = true;
					myTasksDirty = true;
					renderActiveTaskViews();
					showTaskActionError("Failed to load your tasks.");
				});
			}
		});
	}

	private void submitTaskMetadataLoad(String load, int generation, int tenant, int user, Runnable operation) {
		long submitted = System.nanoTime();
		PerfLog.log("STARTUP", "submitted", "page=my_shale load=" + load + " generation=" + generation);
		taskMetadataDbExec.submit(() -> {
			long started = System.nanoTime();
			PerfLog.log("EXECUTOR", "start", "page=my_shale load=" + load + " queueMs=" + nanosToMillis(started - submitted));
			try {
				operation.run();
				PerfLog.log("STARTUP", "completed", "page=my_shale load=" + load + " generation=" + generation);
			} catch (Exception ex) {
				log.warn("My Shale {} load failed: {}", load, ex.getMessage());
				// A metadata failure is deliberately section-local; task/case content remains visible.
			}
		});
	}

	private void applyTasks(int generation, int tenant, int user, List<CaseTaskListItemDto> tasks, long initializationNanos) {
		if (!isCurrentTaskLoad(generation, tenant, user)) return;
		myTasks = tasks;
		cachedTasksUserId = user;
		cachedTasksTenantId = tenant;
		myTasksLoadedOnce = true;
		myTasksDirty = false;
		myTasksLoadFailed = false;
		loadingOverview = loadingMyTasks = false;
		syncMyTaskCaseFilterOptions();
		renderActiveTaskViews();
		PerfLog.logDone("STARTUP", "page=my_shale phase=first_meaningful_content generation=" + generation, initializationNanos);
		refreshRecentCaseActivity();
	}

	private void applyPriorities(
	        int generation,
	        int tenant,
	        int user,
	        Map<Integer, String> priorities) {

	    if (!isCurrentTaskLoad(generation, tenant, user)) {
	        return;
	    }

	    myTaskPrioritiesById =
	            priorities == null ? Map.of() : Map.copyOf(priorities);
	    taskPrioritiesHydrated = true;

	    syncMyTaskPriorityFilterOptions();
	    renderActiveTaskViews();

	    logHydrationIfComplete(generation);
	}

	private void applyStatuses(int generation, int tenant, int user, List<TaskStatusOptionDto> statuses) {
		if (!isCurrentTaskLoad(generation, tenant, user)) return;
		myTaskStatusOptions = statuses == null ? List.of() : List.copyOf(statuses);
		taskStatusesHydrated = true;
		syncMyTaskStatusFilterOptions();
		logHydrationIfComplete(generation);
	}

	private void applyAssignedUsers(int generation, int tenant, int user, Map<Long, List<TaskCardFactory.AssignedUserModel>> users) {
		if (!isCurrentTaskLoad(generation, tenant, user)) return;
		myTaskAssignedUsers = users == null ? Map.of() : Map.copyOf(users);
		taskAssignedUsersHydrated = true;
		// Only card decoration changes; never reset task/case data or loading state.
		renderActiveTaskViews();
		logHydrationIfComplete(generation);
	}

	private boolean isCurrentTaskLoad(int generation, int tenant, int user) {
		boolean current = generation == taskLoadGeneration && appState != null
				&& Objects.equals(appState.getShaleClientId(), tenant) && Objects.equals(appState.getUserId(), user);
		if (!current) PerfLog.log("CTRL", "stale", "panel=my_tasks page=my_shale generation=" + generation);
		return current;
	}

	private void logHydrationIfComplete(int generation) {
		if (myTasksLoadedOnce && taskPrioritiesHydrated && taskStatusesHydrated && taskAssignedUsersHydrated) {
			PerfLog.log("STARTUP", "completed", "page=my_shale phase=fully_hydrated generation=" + generation);
		}
	}

	private static long nanosToMillis(long nanos) { return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(nanos); }

	private void refreshMyCasesBoard() {
		refreshMyCasesBoard(true);
	}

	private void ensureMyCasesFresh(boolean force) {
		if (!caseStatusOptionsInitialized) {
			PerfLog.log("CTRL", "gated", "panel=my_cases_board reason=status_options_initializing");
			return;
		}
		invalidateMyCasesCacheIfContextChanged();
		if (!force && myCasesLoadedOnce && !myCasesDirty && !loadingMyCases) {
			PerfLog.log("CTRL", "cache_hit", "panel=my_cases_board page=my_shale");
			return;
		}
		refreshMyCasesBoard(force);
	}

	private void invalidateMyCasesCacheIfContextChanged() {
		Integer currentUserId = appState == null ? null : appState.getUserId();
		Integer currentTenantId = appState == null ? null : appState.getShaleClientId();
		if (!Objects.equals(cachedCasesUserId, currentUserId) || !Objects.equals(cachedCasesTenantId, currentTenantId)) {
			myCasesLoadedOnce = false;
			myCasesDirty = true;
		}
	}

	private void refreshMyCasesBoard(boolean force) {
		if (caseSummaryDao == null || appState == null) {
			return;
		}
		if (!force && loadingMyCases) {
			return;
		}
		loadingMyCases = true;
		Integer userId = appState.getUserId();
		Integer shaleClientId = appState.getShaleClientId();
		log.debug("My Cases board load started userId={}", userId);
		myCasesLoadFailed = false;
		renderMyCasesBoard();
		renderOverviewWidgets();
			if (userId == null || userId <= 0 || shaleClientId == null || shaleClientId <= 0) {
				myAssignedCasesBoard = List.of();
				recentCaseActivities = List.of();
				loadingRecentCaseActivity = false;
				loadingMyCases = false;
				myCasesLoadFailed = false;
				cachedCasesUserId = userId;
				cachedCasesTenantId = shaleClientId;
				myCasesLoadedOnce = true;
				myCasesDirty = false;
			renderMyCasesBoard();
			renderOverviewWidgets();
			return;
		}
		final int userIdValue = userId;
		final int generationAtSubmit = ++myCasesBoardLoadGeneration;
		casesDbExec.submit(() -> {
			try {
				long daoStartNanos = PerfLog.start();
				PerfLog.log("DAO", "start", "method=listActiveAssignedBoard page=my_shale userId=" + userIdValue);
				List<CaseBoardRow> rows = caseSummaryDao.listActiveAssignedBoard(shaleClientId, userIdValue);
				var loadedCardDates = caseSummaryDao.resolveCardDates((rows == null ? List.<CaseBoardRow>of() : rows).stream()
						.map(row -> row.summary().caseId()).toList(), shaleClientId, userIdValue);
				PerfLog.logDone("DAO", "method=listActiveAssignedBoard page=my_shale userId=" + userIdValue + " rows=" + (rows == null ? 0 : rows.size()), daoStartNanos);
				int rowCount = rows == null ? 0 : rows.size();
				log.debug("My Cases board DAO returned rowCount={} userId={}", rowCount, userIdValue);
				List<CaseCardVm> cases = (rows == null ? List.<CaseBoardRow>of() : rows).stream()
						.filter(Objects::nonNull)
						.map(this::toVm)
						.toList();
				runOnFx(() -> {
					if (generationAtSubmit != myCasesBoardLoadGeneration || appState == null
							|| !Objects.equals(appState.getUserId(), userIdValue)
							|| !Objects.equals(appState.getShaleClientId(), shaleClientId)) {
						PerfLog.log("CTRL", "stale", "panel=my_cases_board page=my_shale generation=" + generationAtSubmit);
						return;
					}
						loadingMyCases = false;
						myCasesLoadFailed = false;
						myAssignedCasesBoard = cases;
						myCaseCardDates = loadedCardDates;
						cachedCasesUserId = userIdValue;
						cachedCasesTenantId = shaleClientId;
						myCasesLoadedOnce = true;
						myCasesDirty = false;
					syncMyCasesBoardStatusFilterOptions();
					applyPendingMyCaseSummaryStatusFilter();
					renderMyCasesBoard();
					renderOverviewWidgets();
					refreshRecentCaseActivity();
				});
			} catch (Exception ex) {
				log.warn("My cases board load failed userId={}: {}", userIdValue, ex.getMessage());
				runOnFx(() -> {
					if (generationAtSubmit != myCasesBoardLoadGeneration
							|| appState == null || !Objects.equals(appState.getUserId(), userIdValue)
							|| !Objects.equals(appState.getShaleClientId(), shaleClientId)) return;
					loadingMyCases = false;
					myCasesLoadFailed = true;
					myCasesDirty = true;
					myAssignedCasesBoard = List.of();
					renderMyCasesBoard();
					renderOverviewWidgets();
				});
			}
		});
	}

	private CaseCardVm toVm(CaseBoardRow row) {
		var summary = row.summary();
		return new CaseCardVm(summary.caseId(), safe(summary.caseName()), row.intakeDate(),
				row.statuteOfLimitationsDate(), row.tortClaimsNoticeDeadline(), summary.primaryStatusId(),
				safe(summary.responsibleAttorneyName()), safe(summary.responsibleAttorneyColor()),
				row.nonEngagementLetterSent(), safe(summary.primaryStatusName()), safe(summary.primaryStatusColor()),
				safe(row.practiceAreaColor()), summary.updatedAt());
	}

	private void renderMyCasesBoard() {
		if (myCasesBoardList == null || myCasesBoardEmptyLabel == null || myCasesBoardScroll == null || myCasesLoadingLabel == null) {
			return;
		}
		long renderStartNanos = PerfLog.start();
		PerfLog.log("RENDER", "start", "panel=my_cases_board page=my_shale userId=" + (appState == null ? null : appState.getUserId()));
		if (loadingMyCases) {
			myCasesBoardList.getChildren().clear();
			setVisibleManaged(myCasesBoardEmptyLabel, false);
			setVisibleManaged(myCasesErrorLabel, false);
			setVisibleManaged(myCasesBoardScroll, false);
			setVisibleManaged(myCasesLoadingLabel, true);
			updateResultCount(myCasesResultCount, 0);
			PerfLog.logDone("RENDER", "panel=my_cases_board page=my_shale state=loading childCount=0", renderStartNanos);
			return;
		}
		myCasesBoardList.getChildren().clear();
		setVisibleManaged(myCasesLoadingLabel, false);
		if (myCasesLoadFailed) {
			setVisibleManaged(myCasesBoardEmptyLabel, false);
			setVisibleManaged(myCasesErrorLabel, true);
			setVisibleManaged(myCasesBoardScroll, false);
			updateResultCount(myCasesResultCount, 0);
			log.debug("My Cases board rendered state=error");
			lastMyCasesBoardRenderSignature = "error";
			PerfLog.logDone("RENDER", "panel=my_cases_board page=my_shale state=error childCount=0", renderStartNanos);
			return;
		}

		LaneBoardLayout.configureBoardRow(myCasesBoardList);
		String searchQuery = normalizeSearchQuery(myCasesBoardSearchField == null ? null : myCasesBoardSearchField.getText());
		Comparator<CaseCardVm> laneSort = myCasesLaneComparator(myCasesBoardSortChoice == null ? SORT_NAME : myCasesBoardSortChoice.getValue());
		Integer selectedStatusId = selectedMyCasesBoardStatusId();

		Map<Integer, List<CaseCardVm>> byStatus = new LinkedHashMap<>();
		for (CaseListUiSupport.StatusFilterOption status : statusFilterOptions) {
			if (status != null) {
				byStatus.putIfAbsent(status.id(), new ArrayList<>());
			}
		}
		List<CaseCardVm> noStatus = new ArrayList<>();
		for (CaseCardVm vm : myAssignedCasesBoard) {
			if (vm == null || vm.id <= 0) {
				continue;
			}
			if (!matchesMyCasesBoardSearch(vm, searchQuery)) {
				continue;
			}
			if (selectedStatusId != null && !Objects.equals(selectedStatusId, vm.primaryStatusId)) {
				continue;
			}
			Integer statusId = vm.primaryStatusId;
			if (statusId == null) {
				noStatus.add(vm);
				continue;
			}
			byStatus.computeIfAbsent(statusId, ignored -> new ArrayList<>()).add(vm);
		}

		int laneCount = 0;
		int cardCount = 0;
		Set<Integer> configuredStatusIds = new LinkedHashSet<>();
		for (CaseListUiSupport.StatusFilterOption status : statusFilterOptions) {
			if (status == null) {
				continue;
			}
			configuredStatusIds.add(status.id());
			String statusName = safe(status.label()).isBlank() ? ("Status #" + status.id()) : safe(status.label()).trim();
			List<CaseCardVm> laneCases = byStatus.getOrDefault(status.id(), List.of()).stream()
					.sorted(laneSort)
					.toList();
			if (laneCases.isEmpty()) {
				continue;
			}
			myCasesBoardList.getChildren().add(createMyCasesStatusLane(statusName, laneCases));
			laneCount++;
			cardCount += laneCases.size();
		}
		for (Map.Entry<Integer,List<CaseCardVm>> entry : byStatus.entrySet()) {
			if (configuredStatusIds.contains(entry.getKey()) || entry.getValue().isEmpty()) continue;
			List<CaseCardVm> laneCases=entry.getValue().stream().sorted(laneSort).toList();
			String label=laneCases.stream().map(vm -> safe(vm.primaryStatusName)).filter(name -> !name.isBlank())
					.findFirst().orElse("Status #" + entry.getKey());
			myCasesBoardList.getChildren().add(createMyCasesStatusLane(label, laneCases));
			laneCount++;
			cardCount+=laneCases.size();
		}
		if (!noStatus.isEmpty()) {
			List<CaseCardVm> sortedNoStatus = noStatus.stream()
					.sorted(laneSort)
					.toList();
			myCasesBoardList.getChildren().add(createMyCasesStatusLane("No Status", sortedNoStatus));
			laneCount++;
			cardCount += sortedNoStatus.size();
		}

		boolean hasAnyCards = cardCount > 0;
		updateResultCount(myCasesResultCount, cardCount);
		if (!hasAnyCards) {
			boolean filtered = (searchQuery != null && !searchQuery.isBlank()) || selectedStatusId != null;
			myCasesBoardEmptyLabel.setText(filtered ? "No cases match the selected filters." : "No cases assigned to you yet.");
			setVisibleManaged(myCasesErrorLabel, false);
			setVisibleManaged(myCasesBoardEmptyLabel, true);
			setVisibleManaged(myCasesBoardScroll, false);
			log.debug("My Cases board rendered state=empty");
			lastMyCasesBoardRenderSignature = renderSignature("empty", laneCount, cardCount, searchQuery, selectedStatusId);
			PerfLog.logDone("RENDER", "panel=my_cases_board page=my_shale state=empty childCount=0", renderStartNanos);
			return;
		}

		setVisibleManaged(myCasesBoardEmptyLabel, false);
		setVisibleManaged(myCasesErrorLabel, false);
		setVisibleManaged(myCasesBoardScroll, true);
		String renderSignature = renderSignature("board", laneCount, cardCount, searchQuery, selectedStatusId);
		if (Objects.equals(lastMyCasesBoardRenderSignature, renderSignature)
				&& myCasesBoardList.getChildren().size() == laneCount) {
			log.trace("My Cases board render skipped because state is unchanged");
			PerfLog.logDone("RENDER", "panel=my_cases_board page=my_shale state=unchanged", renderStartNanos);
			return;
		}
		lastMyCasesBoardRenderSignature = renderSignature;
		log.debug("My Cases board rendered laneCount={} cardCount={}", laneCount, cardCount);
		PerfLog.logDone("RENDER", "panel=my_cases_board page=my_shale laneCount=" + laneCount + " childCount=" + cardCount, renderStartNanos);
	}

	private String renderSignature(String state, int laneCount, int cardCount, String searchQuery, Integer selectedStatusId) {
		return state + "|" + laneCount + "|" + cardCount + "|" + safe(searchQuery) + "|" + selectedStatusId + "|"
				+ myAssignedCasesBoard.stream()
						.filter(Objects::nonNull)
						.map(vm -> vm.id + ":" + vm.primaryStatusId)
						.collect(java.util.stream.Collectors.joining(","));
	}

	private void syncMyCasesBoardStatusFilterOptions() {
		if (myCasesBoardStatusFilterChoice == null) {
			return;
		}
		BoardStatusFilterOption previouslySelected = myCasesBoardStatusFilterChoice.getValue();
		Integer previousStatusId = pendingMyCaseSummaryStatusFilterId != null
				? pendingMyCaseSummaryStatusFilterId
				: (previouslySelected == null ? null : previouslySelected.statusId());
		List<BoardStatusFilterOption> options = new ArrayList<>();
		options.add(ALL_BOARD_STATUSES_OPTION);
		Set<Integer> addedStatusIds = new LinkedHashSet<>();
		for (CaseListUiSupport.StatusFilterOption status : statusFilterOptions) {
			if (status == null) {
				continue;
			}
			String label = safe(status.label()).isBlank() ? ("Status #" + status.id()) : safe(status.label()).trim();
			options.add(new BoardStatusFilterOption(status.id(), label));
			addedStatusIds.add(status.id());
		}
		for (MyCaseSummaryRow row : buildMyCaseSummaryRows()) {
			if (row == null || row.statusId() == null || addedStatusIds.contains(row.statusId())) {
				continue;
			}
			options.add(new BoardStatusFilterOption(row.statusId(), row.statusName()));
			addedStatusIds.add(row.statusId());
		}
		myCasesBoardStatusFilterChoice.getItems().setAll(options);
		if (previousStatusId == null) {
			myCasesBoardStatusFilterChoice.getSelectionModel().select(ALL_BOARD_STATUSES_OPTION);
			return;
		}
		Optional<BoardStatusFilterOption> matching = options.stream()
				.filter(option -> Objects.equals(option.statusId(), previousStatusId))
				.findFirst();
		myCasesBoardStatusFilterChoice.getSelectionModel().select(matching.orElse(ALL_BOARD_STATUSES_OPTION));
		if (matching.isPresent()) {
			pendingMyCaseSummaryStatusFilterId = null;
		}
	}

	private Integer selectedMyCasesBoardStatusId() {
		if (myCasesBoardStatusFilterChoice == null) {
			return null;
		}
		BoardStatusFilterOption selected = myCasesBoardStatusFilterChoice.getValue();
		return selected == null ? null : selected.statusId();
	}

	private VBox createMyCasesStatusLane(String statusName, List<CaseCardVm> laneCases) {
		int caseCount = laneCases == null ? 0 : laneCases.size();
		HBox header = new HBox(8);
		header.setAlignment(Pos.CENTER_LEFT);
		header.getStyleClass().add("lane-header-top-row");
		Label titleLabel = new Label(statusName);
		titleLabel.getStyleClass().add("my-cases-lane-title");
		Label countLabel = new Label("(" + caseCount + ")");
		countLabel.getStyleClass().add("my-cases-lane-count");
		header.getChildren().addAll(titleLabel, countLabel);

		VBox body = new VBox(10);
		body.setFillWidth(true);
		for (CaseCardVm vm : laneCases) {
			body.getChildren().add(buildMyCasesBoardCard(vm));
		}
		return LaneBoardLayout.createLane(
				header,
				body,
				new LaneBoardLayout.LaneWidth(
						MY_CASES_STATUS_COLUMN_MIN_WIDTH,
						MY_CASES_STATUS_COLUMN_PREF_WIDTH,
						MY_CASES_STATUS_COLUMN_MAX_WIDTH));
	}

	private Node buildMyCasesBoardCard(CaseCardVm vm) {
		Node card = buildCaseCard(vm);
		if (card instanceof Region region) {
			region.setMaxWidth(Double.MAX_VALUE);
		}
		return card;
	}

	private Comparator<CaseCardVm> myCasesLaneComparator(String sortOption) {
		if (SORT_INTAKE.equals(sortOption)) {
			return Comparator.comparing((CaseCardVm vm) -> vm.intakeDate, Comparator.nullsLast(Comparator.reverseOrder()))
					.thenComparing(vm -> normalizeCaseName(vm.name), Comparator.nullsLast(String::compareToIgnoreCase))
					.thenComparingLong(vm -> vm.id);
		}
		if (SORT_SOL.equals(sortOption)) {
			return Comparator.comparing((CaseCardVm vm) -> vm.solDate, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(vm -> normalizeCaseName(vm.name), Comparator.nullsLast(String::compareToIgnoreCase))
					.thenComparingLong(vm -> vm.id);
		}
		if (SORT_TORT_NOTICE.equals(sortOption)) {
			return Comparator.comparing((CaseCardVm vm) -> vm.tortNoticeDate, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(vm -> normalizeCaseName(vm.name), Comparator.nullsLast(String::compareToIgnoreCase))
					.thenComparingLong(vm -> vm.id);
		}
		if (SORT_UPDATED_OLDEST.equals(sortOption)) {
			return Comparator.comparing((CaseCardVm vm) -> vm.updatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(vm -> normalizeCaseName(vm.name), Comparator.nullsLast(String::compareToIgnoreCase))
					.thenComparingLong(vm -> vm.id);
		}
		if (SORT_UPDATED_NEWEST.equals(sortOption)) {
			return Comparator.comparing((CaseCardVm vm) -> vm.updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
					.thenComparing(vm -> normalizeCaseName(vm.name), Comparator.nullsLast(String::compareToIgnoreCase))
					.thenComparingLong(vm -> vm.id);
		}
		return Comparator.comparing((CaseCardVm vm) -> normalizeCaseName(vm.name), Comparator.nullsLast(String::compareToIgnoreCase))
				.thenComparingLong(vm -> vm.id);
	}

	private boolean matchesMyCasesBoardSearch(CaseCardVm vm, String query) {
		if (vm == null) {
			return false;
		}
		if (query == null || query.isBlank()) {
			return true;
		}
		String normalized = query.toLowerCase(Locale.ROOT);
		return safe(vm.name).toLowerCase(Locale.ROOT).contains(normalized)
				|| String.valueOf(vm.id).contains(normalized);
	}

	private void renderMyTasks() {
		if (myTasksList == null || myTasksEmptyLabel == null || myTasksScroll == null || myTasksLoadingLabel == null) {
			return;
		}
		updateMyTasksViewToggleStyles();
		if (loadingMyTasks) {
			myTasksList.getChildren().clear();
			FlowPane grid = myTasksGrid;
			if (grid != null) {
				grid.getChildren().clear();
			}
			setVisibleManaged(myTasksEmptyLabel, false);
			setVisibleManaged(myTasksErrorLabel, false);
			setVisibleManaged(myTasksLoadingLabel, true);
			setVisibleManaged(myTasksScroll, false);
			updateResultCount(myTasksResultCount, 0);
			suppressMyTasksScrollTopRightCornerOverlay();
			return;
		}
		long renderStartNanos = PerfLog.start();
		PerfLog.log("RENDER", "start", "panel=my_tasks page=my_shale userId=" + (appState == null ? null : appState.getUserId()));
		myTasksList.getChildren().clear();
		setVisibleManaged(myTasksLoadingLabel, false);
		if (myTasksLoadFailed) {
			setVisibleManaged(myTasksEmptyLabel, false);
			setVisibleManaged(myTasksErrorLabel, true);
			setVisibleManaged(myTasksScroll, false);
			updateResultCount(myTasksResultCount, 0);
			return;
		}
		setVisibleManaged(myTasksErrorLabel, false);

		String searchQuery = normalizeSearchQuery(myTasksSearchField == null ? null : myTasksSearchField.getText());
		List<CaseTaskListItemDto> taskFiltered = filterAndRankMyTasks(myTasks, selectedPriorityFilterId(), searchQuery).stream()
				.filter(task -> matchesSelectedMyTaskStatus(task, selectedMyTaskStatusFilter()))
				.toList();
		List<CaseTaskListItemDto> filteredTasks = applyCaseColumnFilter(taskFiltered, selectedCaseFilterId());
		updateResultCount(myTasksResultCount, filteredTasks.size());
		if (myTasks == null || myTasks.isEmpty()) {
			setVisibleManaged(myTasksEmptyLabel, true);
			setVisibleManaged(myTasksScroll, false);
			myTasksEmptyLabel.setText(myTasksSource == MyTasksSource.CREATED_BY_ME
					? "No tasks created by you found."
					: "No assigned tasks found.");
			suppressMyTasksScrollTopRightCornerOverlay();
			PerfLog.logDone("RENDER", "panel=my_tasks page=my_shale userId=" + (appState == null ? null : appState.getUserId()) + " childCount=0", renderStartNanos);
			return;
		}
		if (filteredTasks.isEmpty()) {
			setVisibleManaged(myTasksEmptyLabel, true);
			setVisibleManaged(myTasksScroll, false);
			myTasksEmptyLabel.setText("No tasks match the selected filters.");
			suppressMyTasksScrollTopRightCornerOverlay();
			PerfLog.logDone("RENDER", "panel=my_tasks page=my_shale userId=" + (appState == null ? null : appState.getUserId()) + " childCount=0", renderStartNanos);
			return;
		}
		if (myTasksViewMode == MyTasksViewMode.BOARD) {
			renderMyTasksBoard(filteredTasks);
		} else {
			renderMyTasksGrid(filteredTasks);
		}
		setVisibleManaged(myTasksEmptyLabel, false);
		setVisibleManaged(myTasksScroll, true);
		int childCount = myTasksViewMode == MyTasksViewMode.BOARD ? myTasksList.getChildren().size() : ensureMyTasksGrid().getChildren().size();
		PerfLog.logDone("RENDER", "panel=my_tasks page=my_shale userId=" + (appState == null ? null : appState.getUserId()) + " childCount=" + childCount,
				renderStartNanos);
	}

	private void renderMyTasksBoard(List<CaseTaskListItemDto> filteredTasks) {
		LaneBoardLayout.configureBoardRow(myTasksList);
		myTasksScroll.setFitToHeight(true);
		myTasksScroll.setFitToWidth(false);
		myTasksScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
		myTasksScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		if (myTasksScroll.getContent() != myTasksList) {
			myTasksScroll.setContent(myTasksList);
		}
		boolean fullVariant = SECTION_TASKS.equals(activeSection);
		Map<TaskLaneKey, List<CaseTaskListItemDto>> tasksByLane = groupTasksByLane(filteredTasks);
		List<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> orderedLanes = orderTaskLanes(tasksByLane);
		boolean hasSingleExpandedLane = orderedLanes.size() == 1 && !isCollapsedLane(orderedLanes.getFirst().getKey());
		for (Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>> entry : orderedLanes) {
			Node laneHeader = buildTaskLaneHeader(entry.getKey(), entry.getValue());
			Node laneBody = buildTaskLaneBody(entry.getValue(), fullVariant);
			VBox lane = LaneBoardLayout.createLane(
					laneHeader,
					laneBody,
					new LaneBoardLayout.LaneWidth(
							TASKS_CASE_COLUMN_MIN_WIDTH,
							TASKS_CASE_COLUMN_PREF_WIDTH,
							TASKS_CASE_COLUMN_MAX_WIDTH));
			if (hasSingleExpandedLane) {
				lane.setMaxWidth(TASKS_SINGLE_LANE_MAX_WIDTH);
				lane.prefWidthProperty().bind(Bindings.createDoubleBinding(
						() -> responsiveSingleTaskLaneWidth(myTasksScroll.getViewportBounds().getWidth()),
						myTasksScroll.viewportBoundsProperty()));
			}
			if (isCollapsedLane(entry.getKey())) {
				if (lane.getChildren().size() > 1) {
					Node laneBodyScroll = lane.getChildren().get(1);
					laneBodyScroll.setVisible(false);
					laneBodyScroll.setManaged(false);
				}
				lane.setMinHeight(Region.USE_PREF_SIZE);
			}
			myTasksList.getChildren().add(lane);
		}
	}

	static double responsiveSingleTaskLaneWidth(double viewportWidth) {
		if (!Double.isFinite(viewportWidth) || viewportWidth <= 0) {
			return TASKS_CASE_COLUMN_PREF_WIDTH;
		}
		return Math.max(TASKS_CASE_COLUMN_MIN_WIDTH,
				Math.min(TASKS_SINGLE_LANE_MAX_WIDTH, viewportWidth));
	}

    // Limit JavaFX node creation, never the rows used by filters, badges or lane totals.
    private void renderTaskPage(javafx.scene.layout.Pane pane, List<CaseTaskListItemDto> tasks, int start,
                                Consumer<CaseTaskListItemDto> render) {
        pane.getChildren().clear();
        int end = api == null ? tasks.size() : Math.min(start + 32, tasks.size());
        if (api != null && tasks.size() > 32) {
            Button previous = new Button("Previous");
            Button next = new Button("Next");
            ControlStyles.apply(previous, ControlStyles.Purpose.SECONDARY);
            ControlStyles.apply(next, ControlStyles.Purpose.SECONDARY);
            previous.setDisable(start == 0);
            next.setDisable(end == tasks.size());
            previous.setOnAction(event -> renderTaskPage(pane, tasks, start - 32, render));
            next.setOnAction(event -> renderTaskPage(pane, tasks, end, render));
            var controls = new HBox(8, previous, new Label((start + 1) + "–" + end + " of " + tasks.size()), next);
            controls.setAlignment(Pos.CENTER_LEFT);
            pane.getChildren().add(controls);
        }
        tasks.subList(start, end).forEach(render);
    }

    private void renderMyTasksGrid(List<CaseTaskListItemDto> filteredTasks) {
		FlowPane grid = ensureMyTasksGrid();
		grid.getChildren().clear();
		myTasksScroll.setFitToHeight(false);
		myTasksScroll.setFitToWidth(true);
		myTasksScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		myTasksScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
		if (myTasksScroll.getContent() != grid) {
			myTasksScroll.setContent(grid);
		}
		renderTaskPage(grid, filteredTasks, 0, task -> {
			TaskCardFactory.TaskCardModel model = new TaskCardFactory.TaskCardModel(
					task.id(),
					task.caseId(),
					task.caseName(),
					task.casePrimaryStatusName(),
					task.casePrimaryStatusColor(),
					task.casePracticeAreaColor(),
					task.caseResponsibleAttorney(),
					task.caseResponsibleAttorneyColor(),
					task.caseNonEngagementLetterSent(),
					resolveMyTaskCardTitle(task),
					task.description(),
					task.createdByDisplayName(),
					task.taskStatusName(),
					task.taskStatusColorHex(),
					task.priorityColorHex(),
					task.dueAt(),
					task.completedAt(),
					myTaskAssignedUsers.getOrDefault(task.id(), List.of()),
					CaseCardFactory.toPresentationDates(taskCaseCardDates.getOrDefault(task.caseId(), List.of())));
			var taskCard = taskCardFactory.create(model, TaskCardFactory.Variant.MY_TASKS, true);
			taskCard.getStyleClass().add("my-tasks-grid-card");
			taskCard.setMinWidth(TASKS_CASE_COLUMN_PREF_WIDTH);
			taskCard.setPrefWidth(TASKS_CASE_COLUMN_PREF_WIDTH);
			taskCard.setMaxWidth(TASKS_CASE_COLUMN_PREF_WIDTH);
			grid.getChildren().add(taskCard);
		});
	}

	private FlowPane ensureMyTasksGrid() {
		if (myTasksGrid == null) {
			myTasksGrid = new FlowPane();
			myTasksGrid.setHgap(MY_TASKS_GRID_HGAP);
			myTasksGrid.setVgap(MY_TASKS_GRID_VGAP);
			myTasksGrid.setPrefWrapLength(900);
			myTasksGrid.getStyleClass().addAll("cases-content-surface", "glass-panel", "my-tasks-grid-container");
			myTasksGrid.setMaxWidth(Double.MAX_VALUE);
			myTasksGrid.prefWrapLengthProperty().bind(Bindings.createDoubleBinding(
					() -> Math.max(320, myTasksScroll.getViewportBounds().getWidth() - 20),
					myTasksScroll.viewportBoundsProperty()));
		}
		return myTasksGrid;
	}

	private void setMyTasksViewMode(MyTasksViewMode viewMode) {
		if (viewMode == null || viewMode == myTasksViewMode) {
			return;
		}
		myTasksViewMode = viewMode;
		renderMyTasks();
	}

	private void updateMyTasksViewToggleStyles() {
		updateViewToggleButtonStyles(myTasksBoardViewButton, myTasksViewMode == MyTasksViewMode.BOARD);
		updateViewToggleButtonStyles(myTasksGridViewButton, myTasksViewMode == MyTasksViewMode.GRID);
	}

	private void updateViewToggleButtonStyles(Button button, boolean selected) {
		if (button == null) {
			return;
		}
		button.getStyleClass().removeAll("my-tasks-view-toggle-selected", "my-tasks-view-toggle-unselected");
		button.getStyleClass().add(selected ? "my-tasks-view-toggle-selected" : "my-tasks-view-toggle-unselected");
	}

	private void renderMyOverview() {
		if (overviewMainRow == null) {
			return;
		}
		long renderStartNanos = PerfLog.start();
		PerfLog.log("RENDER", "start", "panel=overview page=my_shale userId=" + (appState == null ? null : appState.getUserId()));
		if (loadingOverview) {
			Label loadingLabel = new Label("Loading your overview...");
			loadingLabel.getStyleClass().add("shale-loading-placeholder");
			overviewMainRow.getChildren().setAll(loadingLabel);
			PerfLog.logDone("RENDER", "panel=overview page=my_shale state=loading childCount=1", renderStartNanos);
			return;
		}
		if (myTasksLoadFailed) {
			Label errorLabel = new Label("Unable to load your task overview.");
			errorLabel.getStyleClass().add("shale-error-state");
			overviewMainRow.getChildren().setAll(errorLabel);
			PerfLog.logDone("RENDER", "panel=overview page=my_shale state=error childCount=1", renderStartNanos);
			return;
		}
		ensureOverviewContentShell();
		List<CaseTaskListItemDto> overviewSource = overviewEligibleTasks(myTasks);
		syncOverviewControlOptions(overviewSource);
		renderOverviewSections(overviewSource);
		PerfLog.logDone("RENDER", "panel=overview page=my_shale sourceRows=" + (overviewSource == null ? 0 : overviewSource.size()) + " childCount=" + overviewMainRow.getChildren().size(), renderStartNanos);
	}

	private void ensureOverviewContentShell() {
		if (overviewSectionsContainer != null
				&& overviewWidgetsContainer != null
				&& overviewSearchFieldControl != null) {
			return;
		}
		GridPane dashboard = new GridPane();
		dashboard.getStyleClass().add("my-shale-overview-dashboard");
		dashboard.setAlignment(Pos.TOP_LEFT);
		dashboard.setHgap(OVERVIEW_COLUMN_GAP);
		dashboard.setVgap(12);
		dashboard.setMinWidth(0);
		dashboard.setMaxWidth(Double.MAX_VALUE);

		VBox sections = new VBox(10);
		sections.getStyleClass().add("my-shale-overview-primary-column");
		sections.setFillWidth(true);
		sections.setMinWidth(0);
		sections.setMaxWidth(Double.MAX_VALUE);

		VBox widgets = new VBox(10);
		widgets.getStyleClass().add("my-shale-overview-briefing-column");
		widgets.setFillWidth(true);
		widgets.setMinWidth(0);
		widgets.setMaxWidth(Double.MAX_VALUE);

		GridPane.setHgrow(sections, Priority.ALWAYS);
		GridPane.setHgrow(widgets, Priority.ALWAYS);
		GridPane.setFillWidth(sections, true);
		GridPane.setFillWidth(widgets, true);
		GridPane.setColumnIndex(sections, 0);
		GridPane.setRowIndex(sections, 0);
		GridPane.setColumnIndex(widgets, 1);
		GridPane.setRowIndex(widgets, 0);

		ColumnConstraints primary = new ColumnConstraints();
		primary.setPercentWidth(OVERVIEW_PRIMARY_SHARE * 100);
		primary.setHgrow(Priority.ALWAYS);
		primary.setFillWidth(true);
		ColumnConstraints briefing = new ColumnConstraints();
		briefing.setPercentWidth((1 - OVERVIEW_PRIMARY_SHARE) * 100);
		briefing.setHgrow(Priority.ALWAYS);
		briefing.setFillWidth(true);
		dashboard.getColumnConstraints().setAll(primary, briefing);

		sections.getChildren().add(buildOverviewControlBar());
		widgets.getChildren().setAll(buildOverviewDashboardWidgets());
		overviewDashboard = dashboard;
		overviewPrimaryColumnConstraint = primary;
		overviewBriefingColumnConstraint = briefing;
		overviewSectionsContainer = sections;
		overviewWidgetsContainer = widgets;
		dashboard.getChildren().setAll(sections, widgets);
		overviewMainRow.getChildren().setAll(dashboard);
		overviewScroll.viewportBoundsProperty().addListener((observable, oldBounds, newBounds) ->
				updateOverviewColumnLayout(newBounds.getWidth()));
		updateOverviewColumnLayout(overviewScroll.getViewportBounds().getWidth());
	}

	private void updateOverviewColumnLayout(double viewportWidth) {
		if (overviewDashboard == null || overviewSectionsContainer == null || overviewWidgetsContainer == null) {
			return;
		}
		boolean stackColumns = viewportWidth < OVERVIEW_TWO_COLUMN_BREAKPOINT;
		if (stackColumns == overviewColumnsStacked) {
			return;
		}
		overviewColumnsStacked = stackColumns;
		GridPane.setColumnIndex(overviewSectionsContainer, 0);
		GridPane.setRowIndex(overviewSectionsContainer, 0);
		if (stackColumns) {
			GridPane.setColumnIndex(overviewWidgetsContainer, 0);
			GridPane.setRowIndex(overviewWidgetsContainer, 1);
			overviewPrimaryColumnConstraint.setPercentWidth(100);
			overviewDashboard.getColumnConstraints().setAll(overviewPrimaryColumnConstraint);
		} else {
			GridPane.setColumnIndex(overviewWidgetsContainer, 1);
			GridPane.setRowIndex(overviewWidgetsContainer, 0);
			overviewPrimaryColumnConstraint.setPercentWidth(OVERVIEW_PRIMARY_SHARE * 100);
			overviewBriefingColumnConstraint.setPercentWidth((1 - OVERVIEW_PRIMARY_SHARE) * 100);
			overviewDashboard.getColumnConstraints().setAll(
					overviewPrimaryColumnConstraint,
					overviewBriefingColumnConstraint);
		}
	}

	static double[] overviewColumnWidths(double viewportWidth) {
		double available = Double.isFinite(viewportWidth) ? Math.max(0, viewportWidth) : 0;
		if (available < OVERVIEW_TWO_COLUMN_BREAKPOINT) {
			return new double[] {available, available};
		}
		double distributable = Math.max(0, available - OVERVIEW_COLUMN_GAP);
		double primary = distributable * OVERVIEW_PRIMARY_SHARE;
		return new double[] {primary, distributable - primary};
	}

	private void renderOverviewSections(List<CaseTaskListItemDto> overviewSource) {
		if (overviewSectionsContainer == null) {
			return;
		}
		LocalDate today = LocalDate.now();
		List<CaseTaskListItemDto> filteredOverviewTasks = applyOverviewFilters(overviewSource, today);
		Map<String, List<CaseTaskListItemDto>> buckets = bucketOverviewTasksByDueWindow(filteredOverviewTasks, today);
		List<CaseTaskListItemDto> todayTasks = sortOverviewTasks(buckets.getOrDefault("today", List.of()));
		List<CaseTaskListItemDto> upcomingTasks = sortOverviewTasks(buckets.getOrDefault("upcoming", List.of()));
		List<CaseTaskListItemDto> laterTasks = sortOverviewTasks(buckets.getOrDefault("later", List.of()));

		List<Node> sectionNodes = new ArrayList<>();
		if (overviewSectionsContainer.getChildren().isEmpty()) {
			sectionNodes.add(buildOverviewControlBar());
		} else {
			sectionNodes.add(overviewSectionsContainer.getChildren().get(0));
		}
		sectionNodes.add(buildOverviewTaskSection(
				"Today’s Tasks",
				todayTasks,
				"Nothing due today",
				true));
		sectionNodes.add(buildOverviewTaskSection(
				"Upcoming",
				upcomingTasks,
				"No tasks due in the next 7 days",
				false));
		sectionNodes.add(buildOverviewTaskSection(
				"Later",
				laterTasks,
				"No tasks due later this month",
				false));
		overviewSectionsContainer.getChildren().setAll(sectionNodes);
		if (overviewWidgetsContainer != null) {
			overviewWidgetsContainer.getChildren().setAll(buildOverviewDashboardWidgets());
		}
	}

	private List<Node> buildOverviewDashboardWidgets() {
		return List.of(
				buildCaseRadarWidget(),
				buildImportantDatesWidget(),
				buildRecentCaseActivityWidget(),
				buildNotificationsWidget(),
				buildMyCaseSummaryWidget());
	}

	private void renderOverviewWidgets() {
		if (overviewWidgetsContainer == null) {
			return;
		}
		overviewWidgetsContainer.getChildren().setAll(buildOverviewDashboardWidgets());
	}

	private void requestOverviewWidgetRefresh() {
		if (overviewWidgetsContainer == null || overviewWidgetRenderQueued) {
			return;
		}
		overviewWidgetRenderQueued = true;
		runOnFx(() -> {
			overviewWidgetRenderQueued = false;
			renderOverviewWidgets();
		});
	}

	private void attachNotificationWidgetRefreshListener() {
		if (notificationCenterService == null || notificationWidgetRefreshListenerAttached) {
			return;
		}
		notificationWidgetRefreshListenerAttached = true;
		notificationCenterService.getNotificationsNewestFirst().addListener((javafx.collections.ListChangeListener<AppNotification>) change -> requestOverviewWidgetRefresh());
		notificationCenterService.unreadCountProperty().addListener((obs, oldValue, newValue) -> requestOverviewWidgetRefresh());
	}


	private Node buildRecentCaseActivityWidget() {
		if (loadingMyCases || loadingRecentCaseActivity) {
			return DashboardWidgetFactory.widget("Recent Case Activity", null, null, null, true, false);
		}
		if (myCasesLoadFailed || recentCaseActivityLoadFailed) {
			return DashboardWidgetFactory.widget(
					"Recent Case Activity",
					null,
					null,
					DashboardWidgetFactory.errorState("Unable to load recent case activity."),
					false,
					false);
		}
		List<RecentCaseActivityItem> visibleActivities = sortRecentCaseActivities(recentCaseActivities).stream()
				.limit(RECENT_CASE_ACTIVITY_ROW_LIMIT)
				.toList();
		if (visibleActivities.isEmpty()) {
			return DashboardWidgetFactory.widget(
					"Recent Case Activity",
					null,
					null,
					DashboardWidgetFactory.emptyState("No recent case activity."),
					false,
					true);
		}
		VBox content = new VBox(6);
		content.getStyleClass().add("recent-case-activity-list");
		content.setFillWidth(true);
		visibleActivities.stream()
				.map(this::buildRecentCaseActivityRow)
				.forEach(content.getChildren()::add);
		return DashboardWidgetFactory.widget(
				"Recent Case Activity",
				String.valueOf(visibleActivities.size()),
				null,
				content,
				false,
				false);
	}

	private void refreshRecentCaseActivity() {
        if (snapshot != null) {
            var names = activeAssignedCaseRadarSource().stream().collect(java.util.stream.Collectors.toMap(
                    item -> item.id, item -> safe(item.name).isBlank() ? "Case #" + item.id : item.name.trim(), (x,y) -> x));
            var items = new ArrayList<RecentCaseActivityItem>();
            snapshot.updates().forEach(update -> items.add(RecentCaseActivityItem.caseUpdate(update)));
            items.addAll(taskActivitiesForAssignedCases(myTasks, names));
            recentCaseActivities = sortRecentCaseActivities(items).stream().limit(RECENT_CASE_ACTIVITY_ROW_LIMIT).toList();
            loadingRecentCaseActivity = recentCaseActivityLoadFailed = false;
            renderOverviewWidgets();
            return;
        }
		if (caseDao == null || appState == null || loadingMyCases) {
			return;
		}
		Integer shaleClientId = appState.getShaleClientId();
		Integer userId = appState.getUserId();
		if (shaleClientId == null || shaleClientId <= 0 || userId == null || userId <= 0 || myAssignedCasesBoard == null || myAssignedCasesBoard.isEmpty()) {
			recentCaseActivities = List.of();
			loadingRecentCaseActivity = false;
			recentCaseActivityLoadFailed = false;
			renderOverviewWidgets();
			return;
		}
		List<CaseCardVm> assignedCases = activeAssignedCaseRadarSource();
		Map<Long, String> caseNamesById = assignedCases.stream()
				.filter(Objects::nonNull)
				.collect(java.util.stream.Collectors.toMap(
						caseVm -> caseVm.id,
						caseVm -> safe(caseVm.name).isBlank() ? ("Case #" + caseVm.id) : safe(caseVm.name).trim(),
						(first, second) -> first,
						LinkedHashMap::new));
		final int tenantId = shaleClientId;
		final int assignedUserId = userId;
		final int generationAtSubmit = ++recentCaseActivityLoadGeneration;
		loadingRecentCaseActivity = true;
		recentCaseActivityLoadFailed = false;
		renderOverviewWidgets();
		casesDbExec.submit(() -> {
			try {
				List<RecentCaseActivityItem> loadedActivities = new ArrayList<>();
				List<RecentCaseUpdateActivityDto> updates = caseDao.listRecentCaseUpdatesForAssignedCases(
						assignedUserId,
						tenantId,
						RECENT_CASE_ACTIVITY_ROW_LIMIT);
				for (RecentCaseUpdateActivityDto update : updates == null ? List.<RecentCaseUpdateActivityDto>of() : updates) {
					if (update == null) {
						continue;
					}
					loadedActivities.add(RecentCaseActivityItem.caseUpdate(update));
				}
				loadedActivities.addAll(taskActivitiesForAssignedCases(myTasks, caseNamesById));
				List<RecentCaseActivityItem> sorted = sortRecentCaseActivities(loadedActivities).stream()
						.limit(RECENT_CASE_ACTIVITY_ROW_LIMIT)
						.toList();
				runOnFx(() -> {
					if (generationAtSubmit != recentCaseActivityLoadGeneration) {
						return;
					}
					loadingRecentCaseActivity = false;
					recentCaseActivityLoadFailed = false;
					recentCaseActivities = sorted;
					renderOverviewWidgets();
				});
			} catch (Exception ex) {
				log.warn("Recent case activity load failed: {}", ex.getMessage());
				runOnFx(() -> {
					if (generationAtSubmit != recentCaseActivityLoadGeneration) {
						return;
					}
					loadingRecentCaseActivity = false;
					recentCaseActivityLoadFailed = true;
					renderOverviewWidgets();
				});
			}
		});
	}

	static List<RecentCaseActivityItem> taskActivitiesForAssignedCases(List<CaseTaskListItemDto> tasks, Map<Long, String> caseNamesById) {
		if (tasks == null || tasks.isEmpty() || caseNamesById == null || caseNamesById.isEmpty()) {
			return List.of();
		}
		List<RecentCaseActivityItem> activities = new ArrayList<>();
		for (CaseTaskListItemDto task : tasks) {
			if (task == null || task.deleted() || !caseNamesById.containsKey(task.caseId())) {
				continue;
			}
			String caseName = caseNamesById.get(task.caseId());
			if (task.completedAt() != null) {
				activities.add(new RecentCaseActivityItem(RecentCaseActivityType.TASK_COMPLETED, "✓", "Task completed: " + safeTaskTitle(task), caseName, task.completedAt(), task.caseId(), task.id()));
			} else if (task.createdAt() != null) {
				activities.add(new RecentCaseActivityItem(RecentCaseActivityType.TASK_CREATED, "+", "Task assigned: " + safeTaskTitle(task), caseName, task.createdAt(), task.caseId(), task.id()));
			}
		}
		return activities;
	}

	static List<RecentCaseActivityItem> sortRecentCaseActivities(List<RecentCaseActivityItem> activities) {
		if (activities == null || activities.isEmpty()) {
			return List.of();
		}
		return activities.stream()
				.filter(Objects::nonNull)
				.sorted(Comparator
						.comparing(RecentCaseActivityItem::occurredAt, Comparator.nullsLast(Comparator.reverseOrder()))
						.thenComparing(item -> item.type().priority())
						.thenComparing(RecentCaseActivityItem::caseName, String.CASE_INSENSITIVE_ORDER)
						.thenComparing(RecentCaseActivityItem::summary, String.CASE_INSENSITIVE_ORDER))
				.toList();
	}

	private Node buildRecentCaseActivityRow(RecentCaseActivityItem item) {
		Label icon = new Label(item.icon());
		icon.getStyleClass().addAll("recent-case-activity-icon", "recent-case-activity-icon-" + item.type().styleSuffix());

		Label summary = new Label(item.summary());
		summary.getStyleClass().add("recent-case-activity-summary");
		summary.setTextOverrun(OverrunStyle.ELLIPSIS);
		summary.setWrapText(false);
		summary.setMaxWidth(Double.MAX_VALUE);
		Label meta = new Label(activityMeta(item));
		meta.getStyleClass().add("recent-case-activity-meta");
		meta.setWrapText(true);
		VBox text = new VBox(2, summary, meta);
		text.setFillWidth(true);
		HBox.setHgrow(text, Priority.ALWAYS);

		HBox row = new HBox(7, icon, text);
		row.getStyleClass().add("recent-case-activity-row");
		row.setAlignment(Pos.TOP_LEFT);
		row.setMaxWidth(Double.MAX_VALUE);
		row.setOnMouseClicked(event -> onRecentCaseActivityClicked(item));
		return row;
	}

	private static String activityMeta(RecentCaseActivityItem item) {
		List<String> parts = new ArrayList<>();
		if (!safe(item.caseName()).isBlank()) {
			parts.add(item.caseName().trim());
		}
		String relative = shortRelativeTime(toInstant(item.occurredAt()));
		if (!relative.isBlank()) {
			parts.add(relative);
		}
		return String.join(" • ", parts);
	}

	private void onRecentCaseActivityClicked(RecentCaseActivityItem item) {
		// TODO: Navigate to the case detail activity/update/task anchor when dashboard deep links are available.
		if (item != null && item.caseId() != null && item.caseId() > 0 && onOpenCase != null) {
			onOpenCase.accept(item.caseId().intValue());
		}
	}

	private static Instant toInstant(LocalDateTime dateTime) {
		return dateTime == null ? null : dateTime.atZone(java.time.ZoneId.systemDefault()).toInstant();
	}

	private static String safeTaskTitle(CaseTaskListItemDto task) {
		return task == null || safe(task.title()).isBlank() ? "Untitled task" : safe(task.title()).trim();
	}


	private Node buildNotificationsWidget() {
		if (notificationCenterService == null) {
			return DashboardWidgetFactory.widget(
					"Notifications",
					null,
					null,
					DashboardWidgetFactory.errorState("Notifications are unavailable."),
					false,
					false);
		}
		List<AppNotification> visibleNotifications = notificationCenterService.getNotificationsNewestFirst().stream()
				.filter(Objects::nonNull)
				// TODO: Add recent-read durable notifications if the existing notification service exposes a recent-read path.
				.sorted(Comparator.comparing(AppNotification::isUnread).reversed()
						.thenComparing(AppNotification::getCreatedAt, Comparator.reverseOrder()))
				.limit(NOTIFICATIONS_ROW_LIMIT)
				.toList();
		if (visibleNotifications.isEmpty()) {
			return DashboardWidgetFactory.widget(
					"Notifications",
					notificationBadgeText(),
					onOpenNotificationCenter,
					DashboardWidgetFactory.emptyState("You’re all caught up."),
					false,
					false);
		}
		VBox content = new VBox(6);
		content.getStyleClass().add("dashboard-notification-list");
		content.setFillWidth(true);
		visibleNotifications.forEach(notification -> content.getChildren().add(buildNotificationBriefingRow(notification)));
		return DashboardWidgetFactory.widget(
				"Notifications",
				notificationBadgeText(),
				onOpenNotificationCenter,
				content,
				false,
				false);
	}

	private String notificationBadgeText() {
		if (notificationCenterService == null || notificationCenterService.getUnreadCount() <= 0) {
			return null;
		}
		return Integer.toString(notificationCenterService.getUnreadCount());
	}

	private Node buildNotificationBriefingRow(AppNotification notification) {
		Region unreadDot = new Region();
		unreadDot.getStyleClass().addAll("dashboard-notification-dot", notification.isUnread() ? "dashboard-notification-dot-unread" : "dashboard-notification-dot-read");

		Label title = new Label(notificationTitle(notification));
		title.getStyleClass().add("dashboard-notification-title");
		title.setTextOverrun(OverrunStyle.ELLIPSIS);
		title.setWrapText(false);
		title.setMaxWidth(Double.MAX_VALUE);
		Label meta = new Label(notificationMeta(notification));
		meta.getStyleClass().add("dashboard-notification-meta");
		meta.setWrapText(true);
		VBox text = new VBox(2, title, meta);
		text.setFillWidth(true);
		HBox.setHgrow(text, Priority.ALWAYS);
		HBox row = new HBox(7, unreadDot, text);
		row.getStyleClass().add("dashboard-notification-row");
		if (notification.isUnread()) {
			row.getStyleClass().add("dashboard-notification-row-unread");
		}
		row.setAlignment(Pos.TOP_LEFT);
		row.setOnMouseClicked(event -> handleNotificationBriefingRowClicked(notification));
		return row;
	}

	private void handleNotificationBriefingRowClicked(AppNotification notification) {
        if (api != null) { onOpenNotificationCenter.run(); return; }
		if (notification == null || notificationCenterService == null) {
			return;
		}
		notificationCenterService.markRead(notification);
		if ("Task".equalsIgnoreCase(Objects.toString(notification.getEntityType(), ""))
				&& notification.getEntityId() != null && notification.getEntityId() > 0) {
			openTask(notification.getEntityId());
		}
		// TODO: Reuse additional notification-center activation routes here if they become available outside MainController.
	}

	private static String notificationTitle(AppNotification notification) {
		String title = notification.getTitle();
		if (title != null && !title.isBlank()) {
			return title.trim();
		}
		String message = notification.getMessage();
		return message == null || message.isBlank() ? "Notification" : message.trim();
	}

	private static String notificationMeta(AppNotification notification) {
		List<String> parts = new ArrayList<>();
		String relative = shortRelativeTime(notification.getCreatedAt());
		if (!relative.isBlank()) {
			parts.add(relative);
		}
		String caseName = notification.getCaseName();
		if (caseName != null && !caseName.isBlank()) {
			parts.add(caseName.trim());
		} else if (notification.getEntityTitle() != null && !notification.getEntityTitle().isBlank()) {
			parts.add(notification.getEntityTitle().trim());
		}
		return String.join(" • ", parts);
	}

	private static String shortRelativeTime(Instant createdAt) {
		if (createdAt == null) {
			return "";
		}
		Duration age = Duration.between(createdAt, Instant.now());
		if (age.isNegative()) {
			age = Duration.ZERO;
		}
		long minutes = age.toMinutes();
		if (minutes < 1) {
			return "now";
		}
		if (minutes < 60) {
			return minutes + "m";
		}
		long hours = age.toHours();
		if (hours < 24) {
			return hours + "h";
		}
		long days = age.toDays();
		return days + "d";
	}

	private Node buildCaseRadarWidget() {
		if (loadingMyTasks || loadingMyCases) {
			return DashboardWidgetFactory.widget("Case Radar", null, null, null, true, false);
		}
		if (myCasesLoadFailed) {
			return DashboardWidgetFactory.widget(
					"Case Radar",
					null,
					null,
					DashboardWidgetFactory.errorState("Unable to load case radar."),
					false,
					false);
		}
		List<CaseRadarRow> rows = buildCaseRadarRows(LocalDate.now());
		if (rows.isEmpty()) {
			return DashboardWidgetFactory.widget(
					"Case Radar",
					null,
					null,
					DashboardWidgetFactory.emptyState("No urgent items."),
					false,
					true);
		}
		VBox content = new VBox(6);
		content.getStyleClass().add("case-radar-list");
		content.setFillWidth(true);
		for (CaseRadarRow row : rows) {
			content.getChildren().add(buildCaseRadarRow(row));
		}
		long attentionCount = rows.stream()
				.filter(row -> row.severity() == CaseRadarSeverity.CRITICAL || row.severity() == CaseRadarSeverity.WARNING)
				.mapToLong(CaseRadarRow::count)
				.sum();
		return DashboardWidgetFactory.widget(
				"Case Radar",
				attentionCount > 0 ? String.valueOf(attentionCount) : null,
				null,
				content,
				false,
				false);
	}

	private List<CaseRadarRow> buildCaseRadarRows(LocalDate today) {
		LocalDate effectiveToday = today == null ? LocalDate.now() : today;
		LocalDate soon = effectiveToday.plusDays(14);
		LocalDate month = effectiveToday.plusDays(30);
		long overdueTasks = overviewEligibleTasks(myTasks).stream()
				.filter(task -> task != null && !task.deleted() && task.completedAt() == null)
				.filter(task -> task.dueAt() != null && task.dueAt().toLocalDate().isBefore(effectiveToday))
				.count();

		List<CaseCardVm> activeCases = activeAssignedCaseRadarSource();
		long solCritical = countCasesInDateWindow(activeCases, effectiveToday, soon, caseVm -> caseVm.solDate);
		long solWarning = countCasesInDateWindow(activeCases, soon.plusDays(1), month, caseVm -> caseVm.solDate);
		long tortCritical = countCasesInDateWindow(activeCases, effectiveToday, soon, caseVm -> caseVm.tortNoticeDate);
		long tortWarning = countCasesInDateWindow(activeCases, soon.plusDays(1), month, caseVm -> caseVm.tortNoticeDate);
		LocalDate inactiveBefore = effectiveToday.minusDays(INACTIVE_CASE_DAYS);
		LocalDate recentSince = effectiveToday.minusDays(RECENTLY_UPDATED_CASE_DAYS);
		long inactiveCases = activeCases.stream()
				.filter(caseVm -> caseVm.updatedAt != null && caseVm.updatedAt.toLocalDate().isBefore(inactiveBefore))
				.count();
		long recentlyUpdatedCases = activeCases.stream()
				.filter(caseVm -> caseVm.updatedAt != null)
				.map(caseVm -> caseVm.updatedAt.toLocalDate())
				.filter(date -> !date.isBefore(recentSince) && !date.isAfter(effectiveToday))
				.count();

		List<CaseRadarRow> rows = new ArrayList<>();
		if (overdueTasks > 0) {
			rows.add(new CaseRadarRow(CaseRadarSeverity.CRITICAL, "Overdue tasks", overdueTasks, "Assigned to you and past due.", CaseRadarAction.OVERDUE_TASKS));
		}
		if (solCritical > 0) {
			rows.add(new CaseRadarRow(CaseRadarSeverity.CRITICAL, "SOL due ≤ 14 days", solCritical, "Assigned active cases.", CaseRadarAction.SOL_DUE_14_DAYS));
		}
		if (tortCritical > 0) {
			rows.add(new CaseRadarRow(CaseRadarSeverity.CRITICAL, "Tort notice due ≤ 14 days", tortCritical, "Assigned active cases.", CaseRadarAction.TORT_NOTICE_DUE_14_DAYS));
		}
		if (solWarning > 0) {
			rows.add(new CaseRadarRow(CaseRadarSeverity.WARNING, "SOL due in 15–30 days", solWarning, "Assigned active cases.", CaseRadarAction.SOL_DUE_15_TO_30_DAYS));
		}
		if (tortWarning > 0) {
			rows.add(new CaseRadarRow(CaseRadarSeverity.WARNING, "Tort notice due in 15–30 days", tortWarning, "Assigned active cases.", CaseRadarAction.TORT_NOTICE_DUE_15_TO_30_DAYS));
		}
		if (inactiveCases > 0) {
			rows.add(new CaseRadarRow(CaseRadarSeverity.WARNING, "Inactive assigned cases", inactiveCases, "No case update in 45+ days.", CaseRadarAction.INACTIVE_ASSIGNED_CASES));
		}
		if (recentlyUpdatedCases > 0) {
			rows.add(new CaseRadarRow(CaseRadarSeverity.POSITIVE, "Recently updated cases", recentlyUpdatedCases, "Updated in the last 7 days.", CaseRadarAction.RECENTLY_UPDATED_ASSIGNED_CASES));
		}
		rows.sort(Comparator.comparingInt(row -> row.severity().sortOrder()));
		return rows;
	}

	private List<CaseCardVm> activeAssignedCaseRadarSource() {
		if (myAssignedCasesBoard == null || myAssignedCasesBoard.isEmpty()) {
			return List.of();
		}
		Set<Integer> terminalStatusIds = statusFilterOptions.stream()
				.filter(Objects::nonNull)
				.filter(CaseListUiSupport.StatusFilterOption::terminal)
				.map(CaseListUiSupport.StatusFilterOption::id)
				.collect(java.util.stream.Collectors.toSet());
		return myAssignedCasesBoard.stream()
				.filter(Objects::nonNull)
				.filter(caseVm -> caseVm.id > 0)
				.filter(caseVm -> caseVm.primaryStatusId == null || !terminalStatusIds.contains(caseVm.primaryStatusId))
				.toList();
	}

	private long countCasesInDateWindow(List<CaseCardVm> cases, LocalDate start, LocalDate end, java.util.function.Function<CaseCardVm, LocalDate> dateExtractor) {
		if (cases == null || cases.isEmpty() || start == null || end == null || dateExtractor == null) {
			return 0;
		}
		return cases.stream()
				.map(dateExtractor)
				.filter(Objects::nonNull)
				.filter(date -> !date.isBefore(start) && !date.isAfter(end))
				.count();
	}

	Node buildCaseRadarRow(CaseRadarRow row) {
		HBox radarRow = new HBox(8);
		radarRow.getStyleClass().addAll("case-radar-row", "case-radar-row-" + row.severity().styleSuffix());
		if (isCaseRadarRowActionable(row)) {
			radarRow.getStyleClass().add("case-radar-row-actionable");
			configureActionableRow(
					radarRow,
					caseRadarAccessibleName(row),
					caseRadarTooltip(row),
					() -> onCaseRadarRowClicked(row));
		}
		radarRow.setAlignment(Pos.CENTER_LEFT);
		radarRow.setMaxWidth(Double.MAX_VALUE);

		Region indicator = new Region();
		indicator.getStyleClass().addAll("case-radar-severity-dot", "case-radar-severity-" + row.severity().styleSuffix());

		VBox text = new VBox(1);
		text.setFillWidth(true);
		Label label = new Label(row.label());
		label.getStyleClass().add("case-radar-label");
		label.setTextOverrun(OverrunStyle.ELLIPSIS);
		label.setWrapText(false);
		label.setMaxWidth(Double.MAX_VALUE);
		text.getChildren().add(label);
		if (!safe(row.helperText()).isBlank()) {
			Label helper = new Label(row.helperText());
			helper.getStyleClass().add("case-radar-helper");
			helper.setWrapText(true);
			text.getChildren().add(helper);
		}
		HBox.setHgrow(text, Priority.ALWAYS);

		Label count = new Label(String.valueOf(row.count()));
		count.getStyleClass().add("case-radar-count");
		radarRow.getChildren().addAll(indicator, text, count);
		return radarRow;
	}

	private static String caseRadarAccessibleName(CaseRadarRow row) {
		String item = row.label() + ", " + row.count();
		return switch (row.action()) {
			case OVERDUE_TASKS -> "Show " + item + " in My Tasks";
			case SOL_DUE_14_DAYS, SOL_DUE_15_TO_30_DAYS,
					TORT_NOTICE_DUE_14_DAYS, TORT_NOTICE_DUE_15_TO_30_DAYS,
					INACTIVE_ASSIGNED_CASES, RECENTLY_UPDATED_ASSIGNED_CASES -> "Show " + item + " in My Cases";
			case NONE -> item;
		};
	}

	private static String caseRadarTooltip(CaseRadarRow row) {
		return row.action() == CaseRadarAction.OVERDUE_TASKS
				? "Open overdue work in My Tasks"
				: "Open matching cases in My Cases";
	}

	private boolean isCaseRadarRowActionable(CaseRadarRow row) {
		return row != null && row.action() != null && row.action() != CaseRadarAction.NONE;
	}

	private void onCaseRadarRowClicked(CaseRadarRow row) {
		if (!isCaseRadarRowActionable(row)) {
			return;
		}
		switch (row.action()) {
			case OVERDUE_TASKS -> showOverdueTasksInMyTasks();
			case SOL_DUE_14_DAYS -> showDeadlineCasesInMyCases(SORT_SOL, CaseDeadlineWindow.DUE_WITHIN_14_DAYS);
			case SOL_DUE_15_TO_30_DAYS -> showDeadlineCasesInMyCases(SORT_SOL, CaseDeadlineWindow.DUE_15_TO_30_DAYS);
			case TORT_NOTICE_DUE_14_DAYS -> showDeadlineCasesInMyCases(SORT_TORT_NOTICE, CaseDeadlineWindow.DUE_WITHIN_14_DAYS);
			case TORT_NOTICE_DUE_15_TO_30_DAYS -> showDeadlineCasesInMyCases(SORT_TORT_NOTICE, CaseDeadlineWindow.DUE_15_TO_30_DAYS);
			case INACTIVE_ASSIGNED_CASES -> showUpdatedAtCasesInMyCases(SORT_UPDATED_OLDEST);
			case RECENTLY_UPDATED_ASSIGNED_CASES -> showUpdatedAtCasesInMyCases(SORT_UPDATED_NEWEST);
			case NONE -> {
			}
		}
	}

	void showOverdueTasksInMyTasks() {
		if (myTasksSourceChoice != null) {
			myTasksSourceChoice.getSelectionModel().select(MyTasksSource.ASSIGNED_TO_ME);
		} else {
			myTasksSource = MyTasksSource.ASSIGNED_TO_ME;
		}
		if (myTasksSortChoice != null) {
			myTasksSortChoice.getSelectionModel().select(MY_TASKS_SORT_DUE_ASC);
		}
		if (myTasksSearchField != null) {
			myTasksSearchField.clear();
		}
		if (myTasksPriorityFilterChoice != null) {
			myTasksPriorityFilterChoice.getSelectionModel().select(ALL_PRIORITIES_OPTION);
		}
		if (myTasksCaseFilterChoice != null) {
			myTasksCaseFilterChoice.getSelectionModel().select(ALL_CASES_OPTION);
		}
		if (myTasksStatusFilterChoice != null) {
			myTasksStatusFilterChoice.getSelectionModel().select(ALL_ACTIVE_TASK_STATUSES_OPTION);
		}
		if (showCompletedMyTasks) {
			showCompletedMyTasks = false;
			persistMyTasksShowCompletedPreference(false);
			updateMyTasksCompletionToggleLabel();
			refreshMyTasks(true);
		}
		onSectionSelected(SECTION_TASKS);
		// My Tasks does not currently expose an overdue-only filter, so due-date ascending sorting makes overdue work appear first.
	}

	@FXML
	private void clearAllMyTasksFilters() {
		boolean sourceChanged = myTasksSource != MyTasksSource.ASSIGNED_TO_ME;
		boolean completedChanged = showCompletedMyTasks;
		suppressMyTasksFilterEvents = true;
		try {
			if (myTasksSearchField != null) {
				myTasksSearchField.clear();
			}
			if (myTasksSourceChoice != null) {
				myTasksSourceChoice.getSelectionModel().select(MyTasksSource.ASSIGNED_TO_ME);
			}
			myTasksSource = MyTasksSource.ASSIGNED_TO_ME;
			if (myTasksPriorityFilterChoice != null) {
				myTasksPriorityFilterChoice.getSelectionModel().select(ALL_PRIORITIES_OPTION);
			}
			if (myTasksStatusFilterChoice != null) {
				myTasksStatusFilterChoice.getSelectionModel().select(ALL_ACTIVE_TASK_STATUSES_OPTION);
			}
			if (myTasksCaseFilterChoice != null) {
				myTasksCaseFilterChoice.getSelectionModel().select(ALL_CASES_OPTION);
			}
			if (showCompletedMyTasks) {
				showCompletedMyTasks = false;
				persistMyTasksShowCompletedPreference(false);
				updateMyTasksCompletionToggleLabel();
			}
		} finally {
			suppressMyTasksFilterEvents = false;
		}
		if (sourceChanged || completedChanged) {
			refreshMyTasks(true);
		} else {
			renderMyTasks();
		}
	}

	private boolean hasActiveMyTasksFilters() {
		return !normalizeSearchQuery(myTasksSearchField == null ? null : myTasksSearchField.getText()).isEmpty()
				|| myTasksSource != MyTasksSource.ASSIGNED_TO_ME
				|| selectedPriorityFilterId() != null
				|| !Objects.equals(selectedMyTaskStatusFilter(), ALL_ACTIVE_TASK_STATUSES_OPTION)
				|| selectedCaseFilterId() != null
				|| showCompletedMyTasks;
	}

	@FXML
	private void clearAllMyCasesFilters() {
		suppressMyCasesFilterEvents = true;
		try {
			if (myCasesBoardSearchField != null) {
				myCasesBoardSearchField.clear();
			}
			if (myCasesBoardStatusFilterChoice != null) {
				myCasesBoardStatusFilterChoice.getSelectionModel().select(ALL_BOARD_STATUSES_OPTION);
			}
		} finally {
			suppressMyCasesFilterEvents = false;
		}
		renderMyCasesBoard();
		ensureMyCasesFresh(false);
	}

	private boolean hasActiveMyCasesFilters() {
		return !normalizeSearchQuery(myCasesBoardSearchField == null ? null : myCasesBoardSearchField.getText()).isEmpty()
				|| selectedMyCasesBoardStatusId() != null;
	}

	private void showDeadlineCasesInMyCases(String sortOption, CaseDeadlineWindow deadlineWindow) {
		if (myCasesBoardSearchField != null) {
			myCasesBoardSearchField.clear();
		}
		if (myCasesBoardStatusFilterChoice != null) {
			myCasesBoardStatusFilterChoice.getSelectionModel().select(ALL_BOARD_STATUSES_OPTION);
		}
		if (myCasesBoardSortChoice != null) {
			myCasesBoardSortChoice.getSelectionModel().select(sortOption);
		}
		onSectionSelected(SECTION_MY_CASES);
		// TODO: Apply an existing My Cases deadline/window filter for deadlineWindow when the assigned-case board exposes one.
		renderMyCasesBoard();
		ensureMyCasesFresh(false);
	}

	private void showUpdatedAtCasesInMyCases(String sortOption) {
		if (myCasesBoardSearchField != null) {
			myCasesBoardSearchField.clear();
		}
		if (myCasesBoardStatusFilterChoice != null) {
			myCasesBoardStatusFilterChoice.getSelectionModel().select(ALL_BOARD_STATUSES_OPTION);
		}
		if (myCasesBoardSortChoice != null) {
			myCasesBoardSortChoice.getSelectionModel().select(sortOption);
		}
		onSectionSelected(SECTION_MY_CASES);
		renderMyCasesBoard();
		ensureMyCasesFresh(false);
	}

	private Node buildImportantDatesWidget() {
		if (loadingMyTasks || loadingMyCases) {
			return DashboardWidgetFactory.widget("Important Dates", null, null, null, true, false);
		}
		if (myCasesLoadFailed) {
			return DashboardWidgetFactory.widget(
					"Important Dates",
					null,
					null,
					DashboardWidgetFactory.errorState("Unable to load important dates."),
					false,
					false);
		}
		List<ImportantDateItem> items = buildImportantDateItems(LocalDate.now());
		if (items.isEmpty()) {
			return DashboardWidgetFactory.widget(
					"Important Dates",
					null,
					null,
					DashboardWidgetFactory.emptyState("No upcoming important dates."),
					false,
					true);
		}
		VBox content = new VBox(6);
		content.getStyleClass().add("important-dates-list");
		content.setFillWidth(true);
		items.stream()
				.limit(IMPORTANT_DATES_ROW_LIMIT)
				.map(this::buildImportantDateRow)
				.forEach(content.getChildren()::add);
		return DashboardWidgetFactory.widget(
				"Important Dates",
				String.valueOf(items.size()),
				null,
				content,
				false,
				false);
	}

	private List<ImportantDateItem> buildImportantDateItems(LocalDate today) {
		LocalDate effectiveToday = today == null ? LocalDate.now() : today;
		LocalDate end = effectiveToday.plusDays(IMPORTANT_DATES_WINDOW_DAYS);
		List<ImportantDateItem> items = new ArrayList<>();
		for (CaseTaskListItemDto task : overviewEligibleTasks(myTasks)) {
			if (task == null || task.deleted() || task.completedAt() != null || task.dueAt() == null) {
				continue;
			}
			LocalDate dueDate = task.dueAt().toLocalDate();
			if (!isDateInWindow(dueDate, effectiveToday, end)) {
				continue;
			}
			items.add(new ImportantDateItem(
					dueDate,
					ImportantDateType.TASK,
					ImportantDateSeverity.fromDate(dueDate, effectiveToday),
					resolveMyTaskCardTitle(task),
					task.caseId(),
					task.id()));
		}

		for (CaseCardVm caseVm : activeAssignedCaseRadarSource()) {
			if (caseVm == null || caseVm.id <= 0) {
				continue;
			}
			if (isDateInWindow(caseVm.solDate, effectiveToday, end)) {
				items.add(new ImportantDateItem(
						caseVm.solDate,
						ImportantDateType.SOL,
						ImportantDateSeverity.fromDate(caseVm.solDate, effectiveToday),
						caseVm.name,
						caseVm.id,
						null));
			}
			if (isDateInWindow(caseVm.tortNoticeDate, effectiveToday, end)) {
				items.add(new ImportantDateItem(
						caseVm.tortNoticeDate,
						ImportantDateType.TORT_NOTICE,
						ImportantDateSeverity.fromDate(caseVm.tortNoticeDate, effectiveToday),
						caseVm.name,
						caseVm.id,
						null));
			}
		}
		if (snapshot != null) {
            for (var event : snapshot.events()) {
                LocalDate date = event.startsAt().toLocalDate();
                if (isDateInWindow(date, effectiveToday, end)) {
                    String title = event.allDay() ? event.title() : event.startsAt().toLocalTime()
                            .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a")) + " " + event.title();
                    items.add(new ImportantDateItem(date, ImportantDateType.CALENDAR,
                            ImportantDateSeverity.fromDate(date, effectiveToday), title, null, null));
                }
            }
        }
		return sortImportantDateItems(items);
	}

	static List<ImportantDateItem> sortImportantDateItems(List<ImportantDateItem> items) {
		if (items == null || items.isEmpty()) {
			return List.of();
		}
		return items.stream()
				.filter(Objects::nonNull)
				.sorted(Comparator
						.comparing(ImportantDateItem::date)
						.thenComparing(ImportantDateItem::severity)
						.thenComparing(item -> safe(item.title()), String.CASE_INSENSITIVE_ORDER)
						.thenComparing(ImportantDateItem::type))
				.toList();
	}

	static boolean isDateInWindow(LocalDate date, LocalDate start, LocalDate end) {
		return date != null && start != null && end != null && !date.isBefore(start) && !date.isAfter(end);
	}

	Node buildImportantDateRow(ImportantDateItem item) {
		HBox row = new HBox(8);
		row.getStyleClass().addAll("important-date-row", "important-date-row-" + item.severity().styleSuffix());
		if (isImportantDateActionable(item)) {
			row.getStyleClass().add("important-date-row-actionable");
			configureActionableRow(
					row,
					importantDateAccessibleName(item),
					importantDateTooltip(item),
					() -> onImportantDateClicked(item));
		}
		row.setAlignment(Pos.CENTER_LEFT);
		row.setMaxWidth(Double.MAX_VALUE);

		Label date = new Label(formatImportantDateLabel(item.date()));
		date.getStyleClass().add("important-date-date");

		Label type = new Label(item.type().label());
		type.getStyleClass().addAll("important-date-type", "important-date-type-" + item.type().styleSuffix());

		Label title = new Label(safe(item.title()).isBlank() ? "Untitled" : safe(item.title()).trim());
		title.getStyleClass().add("important-date-title");
		title.setTextOverrun(OverrunStyle.ELLIPSIS);
		title.setMaxWidth(Double.MAX_VALUE);
		title.setWrapText(false);
		HBox.setHgrow(title, Priority.ALWAYS);

		row.getChildren().addAll(date, type, title);
		return row;
	}

	private static String importantDateAccessibleName(ImportantDateItem item) {
		String title = safe(item.title()).isBlank() ? "Untitled" : safe(item.title()).trim();
		String date = item.date() == null ? "date unavailable" : IMPORTANT_DATE_LABEL_FORMATTER.format(item.date());
		return switch (item.type()) {
			case TASK -> "Open Task Details for " + title + ", due " + date;
			case SOL -> "Open case " + title + " for statute of limitations deadline " + date;
			case TORT_NOTICE -> "Open case " + title + " for tort notice deadline " + date;
			case CALENDAR -> title;
		};
	}

	private static String importantDateTooltip(ImportantDateItem item) {
		return item.type() == ImportantDateType.TASK ? "Open Task Details" : "Open Case";
	}

	/**
	 * Applies the same semantic mouse and keyboard activation contract used by Shale's
	 * entity cards while leaving destination ownership with this controller.
	 */
	private static void configureActionableRow(HBox row, String accessibleName, String tooltip, Runnable action) {
		row.getStyleClass().add("shale-actionable-row");
		row.setFocusTraversable(true);
		row.setAccessibleRole(AccessibleRole.BUTTON);
		row.setAccessibleText(accessibleName);
		if (tooltip != null && !tooltip.isBlank()) {
			Tooltip.install(row, new Tooltip(tooltip));
		}
		row.setOnMouseClicked(event -> {
			if (!event.isConsumed() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1) {
				action.run();
				event.consume();
			}
		});
		row.setOnKeyPressed(event -> {
			if (!event.isConsumed() && (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)) {
				action.run();
				event.consume();
			}
		});
	}

	private String formatImportantDateLabel(LocalDate date) {
		if (date == null) {
			return "—";
		}
		LocalDate today = LocalDate.now();
		if (date.isEqual(today)) {
			return "Today";
		}
		if (date.isEqual(today.plusDays(1))) {
			return "Tomorrow";
		}
		return IMPORTANT_DATE_LABEL_FORMATTER.format(date);
	}

	private boolean isImportantDateActionable(ImportantDateItem item) {
		if (item == null) {
			return false;
		}
		return switch (item.type()) {
			case TASK -> item.taskId() != null && item.taskId() > 0;
			case SOL, TORT_NOTICE -> item.caseId() != null && item.caseId() > 0 && onOpenCase != null;
			case CALENDAR -> false;
		};
	}

	private void onImportantDateClicked(ImportantDateItem item) {
		if (!isImportantDateActionable(item)) {
			return;
		}
		switch (item.type()) {
			case TASK -> openTask(item.taskId());
			case SOL, TORT_NOTICE -> onOpenCase.accept(item.caseId().intValue());
			case CALENDAR -> {
				// TODO: Wire calendar important-date rows when calendar integration is available in My Shale.
			}
		}
	}

	private Node buildMyCaseSummaryWidget() {
		if (loadingMyCases) {
			return DashboardWidgetFactory.widget("My Case Summary", null, null, null, true, false);
		}
		if (myCasesLoadFailed) {
			return DashboardWidgetFactory.widget(
					"My Case Summary",
					null,
					null,
					DashboardWidgetFactory.errorState("Unable to load case summary."),
					false,
					false);
		}
		List<MyCaseSummaryRow> rows = buildMyCaseSummaryRows();
		if (rows.isEmpty()) {
			return DashboardWidgetFactory.widget(
					"My Case Summary",
					null,
					null,
					DashboardWidgetFactory.emptyState("No case summary available."),
					false,
					false);
		}
		VBox content = new VBox(6);
		content.getStyleClass().add("my-case-summary-list");
		content.setFillWidth(true);
		for (MyCaseSummaryRow row : rows) {
			content.getChildren().add(buildMyCaseSummaryRow(row));
		}
		return DashboardWidgetFactory.widget(
				"My Case Summary",
				String.valueOf(rows.stream().mapToLong(MyCaseSummaryRow::count).sum()),
				null,
				content,
				false,
				false);
	}

	private List<MyCaseSummaryRow> buildMyCaseSummaryRows() {
		if (myAssignedCasesBoard == null || myAssignedCasesBoard.isEmpty()) {
			return List.of();
		}
		Map<Integer, Long> countsByStatusId = myAssignedCasesBoard.stream()
				.filter(Objects::nonNull)
				.map(vm -> vm.primaryStatusId)
				.filter(Objects::nonNull)
				.collect(java.util.stream.Collectors.groupingBy(
						statusId -> statusId,
						LinkedHashMap::new,
						java.util.stream.Collectors.counting()));
		if (countsByStatusId.isEmpty()) {
			return List.of();
		}
		List<MyCaseSummaryRow> rows = new ArrayList<>();
		Set<Integer> knownStatusIds = new LinkedHashSet<>();
		for (CaseListUiSupport.StatusFilterOption status : statusFilterOptions) {
			if (status == null || !countsByStatusId.containsKey(status.id())) {
				continue;
			}
			knownStatusIds.add(status.id());
			CaseCardVm representative = firstCaseWithStatus(status.id());
			rows.add(new MyCaseSummaryRow(
					status.id(),
					safe(status.label()).isBlank() ? ("Status #" + status.id()) : safe(status.label()).trim(),
					representative == null ? "" : representative.primaryStatusColor,
					countsByStatusId.getOrDefault(status.id(), 0L)));
		}
		for (Map.Entry<Integer, Long> entry : countsByStatusId.entrySet()) {
			if (knownStatusIds.contains(entry.getKey())) {
				continue;
			}
			CaseCardVm representative = firstCaseWithStatus(entry.getKey());
			rows.add(new MyCaseSummaryRow(
					entry.getKey(),
					representative == null || safe(representative.primaryStatusName).isBlank()
							? ("Status #" + entry.getKey())
							: safe(representative.primaryStatusName).trim(),
					representative == null ? "" : representative.primaryStatusColor,
					entry.getValue()));
		}
		return rows;
	}

	private CaseCardVm firstCaseWithStatus(Integer statusId) {
		if (statusId == null || myAssignedCasesBoard == null) {
			return null;
		}
		return myAssignedCasesBoard.stream()
				.filter(vm -> vm != null && Objects.equals(statusId, vm.primaryStatusId))
				.findFirst()
				.orElse(null);
	}

	private Node buildMyCaseSummaryRow(MyCaseSummaryRow row) {
		HBox summaryRow = new HBox(8);
		summaryRow.getStyleClass().add("my-case-summary-row");
		summaryRow.setAlignment(Pos.CENTER_LEFT);
		summaryRow.setMaxWidth(Double.MAX_VALUE);
		if (isMyCaseSummaryRowActionable(row)) {
			summaryRow.getStyleClass().add("my-case-summary-row-actionable");
			summaryRow.setOnMouseClicked(event -> onMyCaseSummaryStatusClicked(row));
		}

		Node statusBadge = StatusIndicatorFactory.createStatusBadge(row.statusName(), row.statusColor());
		HBox.setHgrow(statusBadge, Priority.ALWAYS);

		Label count = new Label(String.valueOf(row.count()));
		count.getStyleClass().add("my-case-summary-count");

		summaryRow.getChildren().addAll(statusBadge, count);
		return summaryRow;
	}

	private boolean isMyCaseSummaryRowActionable(MyCaseSummaryRow row) {
		return row != null && row.statusId() != null && row.statusId() > 0;
	}

	private void onMyCaseSummaryStatusClicked(MyCaseSummaryRow row) {
		if (!isMyCaseSummaryRowActionable(row)) {
			return;
		}
		pendingMyCaseSummaryStatusFilterId = row.statusId();
		onSectionSelected(SECTION_MY_CASES);
		applyPendingMyCaseSummaryStatusFilter();
		ensureMyCasesFresh(false);
	}

	private void applyPendingMyCaseSummaryStatusFilter() {
		if (pendingMyCaseSummaryStatusFilterId == null || myCasesBoardStatusFilterChoice == null) {
			return;
		}
		Integer statusId = pendingMyCaseSummaryStatusFilterId;
		syncMyCasesBoardStatusFilterOptions();
		Optional<BoardStatusFilterOption> matching = myCasesBoardStatusFilterChoice.getItems().stream()
				.filter(option -> option != null && Objects.equals(option.statusId(), statusId))
				.findFirst();
		if (matching.isEmpty()) {
			return;
		}
		myCasesBoardStatusFilterChoice.getSelectionModel().select(matching.get());
		pendingMyCaseSummaryStatusFilterId = null;
		renderMyCasesBoard();
	}

	private Node buildOverviewControlBar() {
		FlowPane controls = new FlowPane(8, 8);
		controls.setAlignment(Pos.CENTER_LEFT);
		controls.getStyleClass().addAll("shale-toolbar", "my-shale-toolbar");
		controls.setMaxWidth(Double.MAX_VALUE);

		overviewSearchFieldControl = new TextField(safe(overviewSearchText));
		ControlStyles.formControl(overviewSearchFieldControl);
		overviewSearchFieldControl.setPromptText("Search title, case, or creator…");
		overviewSearchFieldControl.setPrefWidth(280);
		overviewSearchFieldControl.textProperty().addListener((obs, oldV, newV) -> {
			if (suppressOverviewControlEvents) {
				return;
			}
			overviewSearchText = safe(newV);
			renderOverviewSections(overviewEligibleTasks(myTasks));
		});

		overviewPriorityChoiceControl = new ChoiceBox<>();
		ControlStyles.formControl(overviewPriorityChoiceControl);
		overviewPriorityChoiceControl.getStyleClass().add("app-toolbar-select");
		overviewPriorityChoiceControl.setPrefWidth(190);
		overviewPriorityChoiceControl.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
			if (suppressOverviewControlEvents) {
				return;
			}
			overviewPriorityFilterId = newV == null ? null : newV.priorityId();
			renderOverviewSections(overviewEligibleTasks(myTasks));
		});

		overviewCaseChoiceControl = new ChoiceBox<>();
		ControlStyles.formControl(overviewCaseChoiceControl);
		overviewCaseChoiceControl.getStyleClass().add("app-toolbar-select");
		overviewCaseChoiceControl.setPrefWidth(200);
		overviewCaseChoiceControl.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
			if (suppressOverviewControlEvents) {
				return;
			}
			overviewCaseFilterId = newV == null ? null : newV.caseId();
			renderOverviewSections(overviewEligibleTasks(myTasks));
		});

		overviewOverdueOnlyCheckControl = new CheckBox("Overdue only");
		overviewOverdueOnlyCheckControl.setSelected(overviewOverdueOnly);
		overviewOverdueOnlyCheckControl.selectedProperty().addListener((obs, oldV, newV) -> {
			if (suppressOverviewControlEvents) {
				return;
			}
			overviewOverdueOnly = Boolean.TRUE.equals(newV);
			renderOverviewSections(overviewEligibleTasks(myTasks));
		});

		overviewSortChoiceControl = new ChoiceBox<>();
		ControlStyles.formControl(overviewSortChoiceControl);
		overviewSortChoiceControl.getStyleClass().add("app-toolbar-select");
		overviewSortChoiceControl.setPrefWidth(210);
		overviewSortChoiceControl.getItems().setAll(
				OVERVIEW_SORT_DUE_ASC,
				OVERVIEW_SORT_DUE_DESC,
				OVERVIEW_SORT_PRIORITY,
				OVERVIEW_SORT_CASE_NAME,
				OVERVIEW_SORT_TITLE);
		overviewSortChoiceControl.getSelectionModel().select(
				overviewSortChoiceControl.getItems().contains(overviewSortMode) ? overviewSortMode : OVERVIEW_SORT_DUE_ASC);
		overviewSortChoiceControl.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
			if (suppressOverviewControlEvents) {
				return;
			}
			overviewSortMode = safe(newV).isBlank() ? OVERVIEW_SORT_DUE_ASC : newV;
			renderOverviewSections(overviewEligibleTasks(myTasks));
		});

		controls.getChildren().addAll(
				overviewSearchFieldControl,
				overviewPriorityChoiceControl,
				overviewCaseChoiceControl,
				overviewOverdueOnlyCheckControl,
				overviewSortChoiceControl);
		return controls;
	}

	private void syncOverviewControlOptions(List<CaseTaskListItemDto> overviewSource) {
		if (overviewPriorityChoiceControl == null
				|| overviewCaseChoiceControl == null
				|| overviewSearchFieldControl == null
				|| overviewSortChoiceControl == null
				|| overviewOverdueOnlyCheckControl == null) {
			return;
		}
		suppressOverviewControlEvents = true;
		try {
			overviewSearchFieldControl.setText(safe(overviewSearchText));
			overviewOverdueOnlyCheckControl.setSelected(overviewOverdueOnly);
			overviewSortChoiceControl.getSelectionModel().select(
					overviewSortChoiceControl.getItems().contains(overviewSortMode) ? overviewSortMode : OVERVIEW_SORT_DUE_ASC);

			List<PriorityFilterOption> priorityOptions = new ArrayList<>();
			priorityOptions.add(ALL_PRIORITIES_OPTION);
			overviewSource.stream()
					.filter(Objects::nonNull)
					.map(CaseTaskListItemDto::priorityId)
					.filter(Objects::nonNull)
					.distinct()
					.sorted(Comparator.naturalOrder())
					.forEach(priorityId -> priorityOptions.add(new PriorityFilterOption(priorityId, resolvePriorityName(priorityId))));
			overviewPriorityChoiceControl.getItems().setAll(priorityOptions);
			PriorityFilterOption selectedPriority = priorityOptions.stream()
					.filter(option -> Objects.equals(option.priorityId(), overviewPriorityFilterId))
					.findFirst()
					.orElse(ALL_PRIORITIES_OPTION);
			overviewPriorityChoiceControl.getSelectionModel().select(selectedPriority);

			List<CaseFilterOption> caseOptions = new ArrayList<>();
			caseOptions.add(ALL_CASES_OPTION);
			overviewSource.stream()
					.filter(Objects::nonNull)
					.filter(task -> task.caseId() > 0)
					.collect(java.util.stream.Collectors.toMap(
							CaseTaskListItemDto::caseId,
							task -> normalizeOverviewCaseName(task.caseName(), task.caseId()),
							(existing, ignored) -> existing,
							LinkedHashMap::new))
					.entrySet().stream()
					.sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
					.forEach(entry -> caseOptions.add(new CaseFilterOption(entry.getKey(), entry.getValue())));
			overviewCaseChoiceControl.getItems().setAll(caseOptions);
			CaseFilterOption selectedCase = caseOptions.stream()
					.filter(option -> Objects.equals(option.caseId(), overviewCaseFilterId))
					.findFirst()
					.orElse(ALL_CASES_OPTION);
			overviewCaseChoiceControl.getSelectionModel().select(selectedCase);
		} finally {
			suppressOverviewControlEvents = false;
		}
	}

	private List<CaseTaskListItemDto> overviewEligibleTasks(List<CaseTaskListItemDto> tasks) {
		if (tasks == null || tasks.isEmpty()) {
			return List.of();
		}
		return tasks.stream()
				.filter(Objects::nonNull)
				.filter(task -> task.completedAt() == null)
				.filter(task -> task.dueAt() != null)
				.toList();
	}

	private List<CaseTaskListItemDto> applyOverviewFilters(List<CaseTaskListItemDto> tasks, LocalDate today) {
		if (tasks == null || tasks.isEmpty()) {
			return List.of();
		}
		String normalizedQuery = safe(overviewSearchText).trim().toLowerCase(Locale.ROOT);
		return tasks.stream()
				.filter(task -> matchesOverviewSearch(task, normalizedQuery))
				.filter(this::matchesOverviewPriorityFilter)
				.filter(this::matchesOverviewCaseFilter)
				.filter(task -> matchesOverviewOverdueOnly(task, today))
				.toList();
	}

	private boolean matchesOverviewSearch(CaseTaskListItemDto task, String normalizedQuery) {
		if (task == null) {
			return false;
		}
		if (normalizedQuery == null || normalizedQuery.isBlank()) {
			return true;
		}
		return safe(task.title()).toLowerCase(Locale.ROOT).contains(normalizedQuery)
				|| safe(task.caseName()).toLowerCase(Locale.ROOT).contains(normalizedQuery)
				|| safe(task.createdByDisplayName()).toLowerCase(Locale.ROOT).contains(normalizedQuery);
	}

	private boolean matchesOverviewPriorityFilter(CaseTaskListItemDto task) {
		return overviewPriorityFilterId == null || Objects.equals(task.priorityId(), overviewPriorityFilterId);
	}

	private boolean matchesOverviewCaseFilter(CaseTaskListItemDto task) {
		return overviewCaseFilterId == null || Objects.equals(task.caseId(), overviewCaseFilterId);
	}

	private boolean matchesOverviewOverdueOnly(CaseTaskListItemDto task, LocalDate today) {
		if (!overviewOverdueOnly) {
			return true;
		}
		LocalDate dueDate = task == null || task.dueAt() == null ? null : task.dueAt().toLocalDate();
		return dueDate != null && dueDate.isBefore(today);
	}

	private Map<String, List<CaseTaskListItemDto>> bucketOverviewTasksByDueWindow(List<CaseTaskListItemDto> tasks, LocalDate today) {
		List<CaseTaskListItemDto> todayTasks = new ArrayList<>();
		List<CaseTaskListItemDto> upcomingTasks = new ArrayList<>();
		List<CaseTaskListItemDto> laterTasks = new ArrayList<>();
		if (tasks != null) {
			for (CaseTaskListItemDto task : tasks) {
				if (task == null || task.dueAt() == null) {
					continue;
				}
				if (isTaskInTodayBucket(task, today)) {
					todayTasks.add(task);
				} else if (isTaskInUpcomingBucket(task, today)) {
					upcomingTasks.add(task);
				} else if (isTaskInLaterBucket(task, today)) {
					laterTasks.add(task);
				}
			}
		}
		Map<String, List<CaseTaskListItemDto>> buckets = new LinkedHashMap<>();
		buckets.put("today", todayTasks);
		buckets.put("upcoming", upcomingTasks);
		buckets.put("later", laterTasks);
		return buckets;
	}

	private List<CaseTaskListItemDto> sortOverviewTasks(List<CaseTaskListItemDto> tasks) {
		if (tasks == null || tasks.isEmpty()) {
			return List.of();
		}
		Comparator<CaseTaskListItemDto> dueAscThenTitle = Comparator
				.comparing(CaseTaskListItemDto::dueAt)
				.thenComparing(task -> safe(resolveMyTaskCardTitle(task)), String.CASE_INSENSITIVE_ORDER);
		Comparator<CaseTaskListItemDto> comparator = switch (safe(overviewSortMode)) {
			case OVERVIEW_SORT_DUE_DESC -> Comparator
					.comparing(CaseTaskListItemDto::dueAt, Comparator.reverseOrder())
					.thenComparing(task -> safe(resolveMyTaskCardTitle(task)), String.CASE_INSENSITIVE_ORDER);
			case OVERVIEW_SORT_PRIORITY -> Comparator
					.comparing((CaseTaskListItemDto task) -> resolvePriorityName(task.priorityId()), String.CASE_INSENSITIVE_ORDER)
					.thenComparing(CaseTaskListItemDto::dueAt)
					.thenComparing(task -> safe(resolveMyTaskCardTitle(task)), String.CASE_INSENSITIVE_ORDER);
			case OVERVIEW_SORT_CASE_NAME -> Comparator
					.comparing((CaseTaskListItemDto task) -> normalizeOverviewCaseName(task.caseName(), task.caseId()), String.CASE_INSENSITIVE_ORDER)
					.thenComparing(CaseTaskListItemDto::dueAt)
					.thenComparing(task -> safe(resolveMyTaskCardTitle(task)), String.CASE_INSENSITIVE_ORDER);
			case OVERVIEW_SORT_TITLE -> Comparator
					.comparing((CaseTaskListItemDto task) -> safe(resolveMyTaskCardTitle(task)), String.CASE_INSENSITIVE_ORDER)
					.thenComparing(CaseTaskListItemDto::dueAt);
			default -> dueAscThenTitle;
		};
		return tasks.stream()
				.sorted(comparator)
				.toList();
	}

	private String resolvePriorityName(Integer priorityId) {
		if (priorityId == null) {
			return "zzzzzz";
		}
		String name = myTaskPrioritiesById.get(priorityId);
		if (safe(name).isBlank()) {
			return "Priority #" + priorityId;
		}
		return safe(name).trim();
	}

	private String normalizeOverviewCaseName(String caseName, long caseId) {
		String normalized = safe(caseName).trim();
		return normalized.isBlank() ? ("Case #" + caseId) : normalized;
	}

	private boolean isTaskInTodayBucket(CaseTaskListItemDto task, LocalDate today) {
		LocalDate dueDate = task == null || task.dueAt() == null ? null : task.dueAt().toLocalDate();
		return dueDate != null && (dueDate.isBefore(today) || dueDate.isEqual(today));
	}

	private boolean isTaskInUpcomingBucket(CaseTaskListItemDto task, LocalDate today) {
		LocalDate dueDate = task == null || task.dueAt() == null ? null : task.dueAt().toLocalDate();
		if (dueDate == null) {
			return false;
		}
		LocalDate start = today.plusDays(1);
		LocalDate end = today.plusDays(7);
		return !dueDate.isBefore(start) && !dueDate.isAfter(end);
	}

	private boolean isTaskInLaterBucket(CaseTaskListItemDto task, LocalDate today) {
		LocalDate dueDate = task == null || task.dueAt() == null ? null : task.dueAt().toLocalDate();
		if (dueDate == null) {
			return false;
		}
		LocalDate start = today.plusDays(8);
		LocalDate end = today.plusDays(30);
		return !dueDate.isBefore(start) && !dueDate.isAfter(end);
	}

	private Node buildOverviewTaskSection(String title, List<CaseTaskListItemDto> tasks, String emptyState, boolean prominent) {
		VBox section = new VBox(8);
		section.setFillWidth(true);
		section.setMaxWidth(Double.MAX_VALUE);
		section.getStyleClass().addAll("shale-section-card", "my-shale-overview-task-section");
		if (prominent) {
			section.getStyleClass().add("my-shale-overview-task-section-prominent");
		}

		Label header = new Label(title + " (" + (tasks == null ? 0 : tasks.size()) + ")");
		header.getStyleClass().add(prominent ? "shale-section-title" : "shale-subsection-title");
		section.getChildren().add(header);

		FlowPane taskCards = new FlowPane();
		taskCards.setHgap(OVERVIEW_CARD_GAP);
		taskCards.setVgap(OVERVIEW_CARD_GAP);
		taskCards.setPrefWrapLength(700);
		taskCards.setMaxWidth(Double.MAX_VALUE);
		taskCards.prefWrapLengthProperty().bind(section.widthProperty()
				.subtract((OVERVIEW_SECTION_HORIZONTAL_PADDING * 2) + 2));
		if (tasks == null || tasks.isEmpty()) {
			Label emptyLabel = new Label(emptyState);
			emptyLabel.getStyleClass().add("shale-empty-state");
			taskCards.getChildren().add(emptyLabel);
		} else {
			for (CaseTaskListItemDto task : tasks) {
				TaskCardFactory.TaskCardModel model = new TaskCardFactory.TaskCardModel(
						task.id(),
						task.caseId(),
						task.caseName(),
						task.casePrimaryStatusName(),
						task.casePrimaryStatusColor(),
						task.casePracticeAreaColor(),
						task.caseResponsibleAttorney(),
						task.caseResponsibleAttorneyColor(),
						task.caseNonEngagementLetterSent(),
						resolveMyTaskCardTitle(task),
						task.description(),
						task.createdByDisplayName(),
						task.taskStatusName(),
						task.taskStatusColorHex(),
						task.priorityColorHex(),
						task.dueAt(),
						task.completedAt(),
						myTaskAssignedUsers.getOrDefault(task.id(), List.of()),
						CaseCardFactory.toPresentationDates(taskCaseCardDates.getOrDefault(task.caseId(), List.of())));
				taskCards.getChildren().add(taskCardFactory.create(model, TaskCardFactory.Variant.COMPACT, true));
			}
		}
		section.getChildren().add(taskCards);
		return section;
	}

	private Map<TaskLaneKey, List<CaseTaskListItemDto>> groupTasksByLane(List<CaseTaskListItemDto> tasks) {
		Map<TaskLaneKey, List<CaseTaskListItemDto>> grouped = new LinkedHashMap<>();
		if (tasks == null || tasks.isEmpty()) {
			return grouped;
		}
		for (CaseTaskListItemDto task : tasks) {
			TaskLaneKey key = taskLaneKey(task);
			grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(task);
		}
		return grouped;
	}

	private List<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> orderTaskLanes(Map<TaskLaneKey, List<CaseTaskListItemDto>> tasksByLane) {
		if (tasksByLane == null || tasksByLane.isEmpty()) {
			return List.of();
		}
		List<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> entries = new ArrayList<>(tasksByLane.entrySet());
		Map<TaskLaneKey, Integer> originalIndexes = new LinkedHashMap<>();
		for (int i = 0; i < entries.size(); i++) {
			originalIndexes.put(entries.get(i).getKey(), i);
		}

		boolean sortByDueDate = MY_TASKS_COLUMN_ORDER_OLDEST_INCOMPLETE_DUE.equals(
				myTasksColumnOrderChoice == null ? null : myTasksColumnOrderChoice.getValue());
		Comparator<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> comparator = taskLaneComparator(originalIndexes, sortByDueDate);
		List<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> noCase = new ArrayList<>();
		List<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> pinnedLanes = new ArrayList<>();
		List<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> unpinnedLanes = new ArrayList<>();

		for (Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>> entry : entries) {
			TaskLaneKey key = entry.getKey();
			if (isUnassignedLane(key)) {
				noCase.add(entry);
			} else if (isPinnedLane(key)) {
				pinnedLanes.add(entry);
			} else {
				unpinnedLanes.add(entry);
			}
		}

		pinnedLanes.sort(comparator);
		unpinnedLanes.sort(comparator);

		List<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> ordered = new ArrayList<>(entries.size());
		ordered.addAll(pinnedLanes);
		ordered.addAll(unpinnedLanes);
		ordered.addAll(noCase);
		return ordered;
	}

	private Comparator<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>> taskLaneComparator(
			Map<TaskLaneKey, Integer> originalIndexes,
			boolean sortByDueDate) {
		if (sortByDueDate) {
			return Comparator.<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>, java.time.LocalDateTime>comparing(
					entry -> oldestIncompleteDueDate(entry.getValue()),
					Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(entry -> normalizeCaseName(entry.getKey().displayName()), Comparator.nullsLast(String::compareToIgnoreCase))
					.thenComparingInt(entry -> originalIndexes.getOrDefault(entry.getKey(), Integer.MAX_VALUE));
		}
		return Comparator.<Map.Entry<TaskLaneKey, List<CaseTaskListItemDto>>, String>comparing(
				entry -> normalizeCaseName(entry.getKey().displayName()),
				Comparator.nullsLast(String::compareToIgnoreCase))
				.thenComparingInt(entry -> originalIndexes.getOrDefault(entry.getKey(), Integer.MAX_VALUE));
	}

	private java.time.LocalDateTime oldestIncompleteDueDate(List<CaseTaskListItemDto> tasks) {
		if (tasks == null || tasks.isEmpty()) {
			return null;
		}
		return tasks.stream()
				.filter(task -> task != null && task.completedAt() == null && task.dueAt() != null)
				.map(CaseTaskListItemDto::dueAt)
				.min(Comparator.naturalOrder())
				.orElse(null);
	}

	private boolean isUnassignedLane(TaskLaneKey key) {
		return key == null || key.caseId() == null || key.caseId() <= 0;
	}

	private String normalizeCaseName(String caseName) {
		String normalized = safe(caseName).trim();
		return normalized.isEmpty() ? null : normalized;
	}

	private TaskLaneKey taskLaneKey(CaseTaskListItemDto task) {
		if (task == null || task.caseId() <= 0) {
			return new TaskLaneKey(null, NO_CASE_COLUMN_TITLE, "", "", false);
		}
		String caseName = safe(task.caseName()).trim();
		if (caseName.isEmpty()) {
			caseName = "Case #" + task.caseId();
		}
		return new TaskLaneKey(
				task.caseId(),
				caseName,
				safe(task.caseResponsibleAttorney()),
				safe(task.caseResponsibleAttorneyColor()),
				Boolean.TRUE.equals(task.caseNonEngagementLetterSent()));
	}

	private Node buildTaskLaneHeader(TaskLaneKey key, List<CaseTaskListItemDto> tasksInLane) {
		int taskCount = tasksInLane == null ? 0 : tasksInLane.size();
		LaneUrgency laneUrgency = resolveLaneUrgency(tasksInLane);
		boolean laneCollapsed = isCollapsedLane(key);
		Node caseCard = caseCardFactory.create(new CaseCardModel(
				key == null || key.caseId() == null ? 0L : key.caseId(),
				key == null ? NO_CASE_COLUMN_TITLE : key.displayName(),
				key == null ? "" : key.responsibleAttorney(),
				key == null ? "" : key.responsibleAttorneyColor(),
				key != null && key.nonEngagementLetterSent(), "", "", "",
				CaseCardFactory.toPresentationDates(taskCaseCardDates.getOrDefault(
						key == null || key.caseId() == null ? 0L : key.caseId(), List.of()))), CaseCardFactory.Variant.EMBEDDED);
		VBox header = new VBox(6);
		HBox headerTopRow = new HBox(8);
		headerTopRow.setAlignment(Pos.CENTER_LEFT);
		headerTopRow.getStyleClass().add("lane-header-top-row");
		headerTopRow.getChildren().add(caseCard);
		Label inlineCountLabel = new Label("(" + taskCount + ")");
		inlineCountLabel.getStyleClass().add("lane-task-count-inline");
		headerTopRow.getChildren().add(inlineCountLabel);
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		headerTopRow.getChildren().add(spacer);
		if (key != null && key.caseId() != null && key.caseId() > 0) {
			Button collapseButton = new Button(laneCollapsed ? "▸" : "▾");
			ControlStyles.apply(collapseButton, ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL);
			ControlStyles.iconOnly(collapseButton);
			collapseButton.setFocusTraversable(false);
			collapseButton.getStyleClass().add("lane-collapse-button");
			collapseButton.setTooltip(new Tooltip(laneCollapsed ? "Expand lane" : "Collapse lane"));
			collapseButton.setOnAction(event -> {
				boolean collapsedNow = toggleLaneCollapsed(key);
				persistLaneCollapseState(key, collapsedNow);
				renderMyTasks();
			});
			headerTopRow.getChildren().add(collapseButton);

			boolean pinned = isPinnedLane(key);
			Button pinButton = new Button("📌");
			ControlStyles.apply(pinButton, ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL);
			ControlStyles.iconOnly(pinButton);
			pinButton.setFocusTraversable(false);
			pinButton.getStyleClass().addAll(
					"lane-pin-button",
					pinned ? "lane-pin-button-pinned" : "lane-pin-button-unpinned");
			pinButton.setTooltip(new Tooltip(pinned ? "Unpin lane" : "Pin lane"));
			pinButton.setOnAction(event -> {
				boolean pinnedNow = toggleLanePinned(key);
				persistLanePinnedState(key, pinnedNow);
				renderMyTasks();
			});
			headerTopRow.getChildren().add(pinButton);
		}

		header.getChildren().add(headerTopRow);
		return header;
	}

	private LaneUrgency resolveLaneUrgency(List<CaseTaskListItemDto> tasksInLane) {
		if (tasksInLane == null || tasksInLane.isEmpty()) {
			return LaneUrgency.NONE;
		}
		LocalDateTime now = LocalDateTime.now();
		boolean hasDueSoon = false;
		for (CaseTaskListItemDto task : tasksInLane) {
			if (task == null || task.completedAt() != null || task.dueAt() == null) {
				continue;
			}
			if (task.dueAt().isBefore(now)) {
				return LaneUrgency.OVERDUE;
			}
			if (!task.dueAt().isAfter(now.plusWeeks(1))) {
				hasDueSoon = true;
			}
		}
		return hasDueSoon ? LaneUrgency.DUE_SOON : LaneUrgency.NONE;
	}

	private boolean isPinnedLane(TaskLaneKey key) {
		return key != null
				&& key.caseId() != null
				&& key.caseId() > 0
				&& pinnedTaskLaneCaseIds.contains(key.caseId());
	}

	private boolean isCollapsedLane(TaskLaneKey key) {
		return key != null
				&& key.caseId() != null
				&& key.caseId() > 0
				&& collapsedTaskLaneCaseIds.contains(key.caseId());
	}

	private boolean toggleLanePinned(TaskLaneKey key) {
		if (key == null || key.caseId() == null || key.caseId() <= 0) {
			return false;
		}
		Long laneId = key.caseId();
		if (pinnedTaskLaneCaseIds.add(laneId)) {
			return true;
		}
		if (pinnedTaskLaneCaseIds.contains(laneId)) {
			pinnedTaskLaneCaseIds.remove(laneId);
		}
		return false;
	}

	private boolean toggleLaneCollapsed(TaskLaneKey key) {
		if (key == null || key.caseId() == null || key.caseId() <= 0) {
			return false;
		}
		Long laneId = key.caseId();
		if (collapsedTaskLaneCaseIds.add(laneId)) {
			return true;
		}
		if (collapsedTaskLaneCaseIds.contains(laneId)) {
			collapsedTaskLaneCaseIds.remove(laneId);
		}
		return false;
	}

	private Set<Long> loadPinnedTaskLaneCaseIds(int shaleClientId, int userId) {
		if (userBoardLanePreferencesDao == null || shaleClientId <= 0 || userId <= 0) {
			return Set.of();
		}
		Set<String> laneKeys = userBoardLanePreferencesDao.listPinnedLaneKeys(
				shaleClientId,
				userId,
				MY_TASKS_BOARD_KEY,
				MY_TASKS_LANE_TYPE_CASE);
		if (laneKeys.isEmpty()) {
			return Set.of();
		}
		Set<Long> pinnedLaneIds = new LinkedHashSet<>();
		for (String laneKey : laneKeys) {
			if (laneKey == null || laneKey.isBlank()) {
				continue;
			}
			try {
				long laneId = Long.parseLong(laneKey.trim());
				if (laneId > 0) {
					pinnedLaneIds.add(laneId);
				}
			} catch (NumberFormatException ignored) {
			}
		}
		return pinnedLaneIds;
	}

	private Set<Long> loadCollapsedTaskLaneCaseIds(int shaleClientId, int userId) {
		if (userBoardLanePreferencesDao == null || shaleClientId <= 0 || userId <= 0) {
			return Set.of();
		}
		Set<String> laneKeys = userBoardLanePreferencesDao.listCollapsedLaneKeys(
				shaleClientId,
				userId,
				MY_TASKS_BOARD_KEY,
				MY_TASKS_LANE_TYPE_CASE);
		if (laneKeys.isEmpty()) {
			return Set.of();
		}
		Set<Long> collapsedLaneIds = new LinkedHashSet<>();
		for (String laneKey : laneKeys) {
			if (laneKey == null || laneKey.isBlank()) {
				continue;
			}
			try {
				long laneId = Long.parseLong(laneKey.trim());
				if (laneId > 0) {
					collapsedLaneIds.add(laneId);
				}
			} catch (NumberFormatException ignored) {
			}
		}
		return collapsedLaneIds;
	}

	private void persistLanePinnedState(TaskLaneKey key, boolean isPinned) {
        if (api != null && key != null && key.caseId() != null) {
            api.lane(key.caseId(), isPinned, isCollapsedLane(key));
            return;
        }
		if (key == null || key.caseId() == null || key.caseId() <= 0 || userBoardLanePreferencesDao == null || appState == null) {
			return;
		}
		Integer shaleClientId = appState.getShaleClientId();
		Integer userId = appState.getUserId();
		if (shaleClientId == null || shaleClientId <= 0 || userId == null || userId <= 0) {
			return;
		}
		String laneKey = String.valueOf(key.caseId());
		final int shaleClientIdValue = shaleClientId;
		final int userIdValue = userId;
		final boolean collapsed = isCollapsedLane(key);
		prefsDbExec.submit(() -> userBoardLanePreferencesDao.upsertLanePreference(
				shaleClientIdValue,
				userIdValue,
				MY_TASKS_BOARD_KEY,
				MY_TASKS_LANE_TYPE_CASE,
				laneKey,
				isPinned,
				null,
				collapsed,
				userIdValue));
	}

	private void persistLaneCollapseState(TaskLaneKey key, boolean isCollapsed) {
        if (api != null && key != null && key.caseId() != null) {
            api.lane(key.caseId(), isPinnedLane(key), isCollapsed);
            return;
        }
		if (key == null || key.caseId() == null || key.caseId() <= 0 || userBoardLanePreferencesDao == null || appState == null) {
			return;
		}
		Integer shaleClientId = appState.getShaleClientId();
		Integer userId = appState.getUserId();
		if (shaleClientId == null || shaleClientId <= 0 || userId == null || userId <= 0) {
			return;
		}
		String laneKey = String.valueOf(key.caseId());
		final int shaleClientIdValue = shaleClientId;
		final int userIdValue = userId;
		final boolean pinned = isPinnedLane(key);
		prefsDbExec.submit(() -> userBoardLanePreferencesDao.upsertLanePreference(
				shaleClientIdValue,
				userIdValue,
				MY_TASKS_BOARD_KEY,
				MY_TASKS_LANE_TYPE_CASE,
				laneKey,
				pinned,
				null,
				isCollapsed,
				userIdValue));
	}

	private Node buildTaskLaneBody(List<CaseTaskListItemDto> tasksInLane, boolean fullVariant) {
		VBox taskCards = new VBox(10);
		taskCards.setFillWidth(true);
		if (tasksInLane == null || tasksInLane.isEmpty()) {
			Label emptyLabel = new Label("No tasks");
			emptyLabel.getStyleClass().add("lane-empty-state");
			taskCards.setAlignment(Pos.TOP_LEFT);
			taskCards.getChildren().add(emptyLabel);
			return taskCards;
		}
		renderTaskPage(taskCards, tasksInLane, 0, task -> {
			TaskCardFactory.TaskCardModel model = new TaskCardFactory.TaskCardModel(
					task.id(),
					task.caseId(),
					task.caseName(),
					task.casePrimaryStatusName(),
					task.casePrimaryStatusColor(),
					task.casePracticeAreaColor(),
					task.caseResponsibleAttorney(),
					task.caseResponsibleAttorneyColor(),
					task.caseNonEngagementLetterSent(),
					resolveMyTaskCardTitle(task),
					task.description(),
					task.createdByDisplayName(),
					task.taskStatusName(),
					task.taskStatusColorHex(),
					task.priorityColorHex(),
					task.dueAt(),
					task.completedAt(),
					myTaskAssignedUsers.getOrDefault(task.id(), List.of()),
					CaseCardFactory.toPresentationDates(taskCaseCardDates.getOrDefault(task.caseId(), List.of())));
			if (fullVariant) {
				taskCards.getChildren().add(taskCardFactory.create(model, TaskCardFactory.Variant.MY_TASKS, true));
			} else {
				taskCards.getChildren().add(taskCardFactory.create(model, TaskCardFactory.Variant.COMPACT, true));
			}
		});
		return taskCards;
	}

	private String resolveMyTaskCardTitle(CaseTaskListItemDto task) {
		if (task == null) {
			return null;
		}
		String title = safe(task.title()).trim();
		return title.isBlank() ? "Task #" + task.id() : title;
	}

	private List<CaseTaskListItemDto> filterAndRankMyTasks(List<CaseTaskListItemDto> tasks, Integer selectedPriorityId, String normalizedQuery) {
		if (tasks == null || tasks.isEmpty()) {
			return List.of();
		}
		List<CaseTaskListItemDto> priorityFiltered = tasks.stream()
				.filter(task -> selectedPriorityId == null || Objects.equals(task.priorityId(), selectedPriorityId))
				.toList();
		if (normalizedQuery.isEmpty()) {
			return priorityFiltered;
		}
		record RankedTask(CaseTaskListItemDto task, int score, int originalIndex) {
		}
		List<RankedTask> ranked = new ArrayList<>();
		for (int i = 0; i < priorityFiltered.size(); i++) {
			CaseTaskListItemDto task = priorityFiltered.get(i);
			int score = myTaskSearchScore(task, normalizedQuery);
			if (score > 0) {
				ranked.add(new RankedTask(task, score, i));
			}
		}
		ranked.sort(Comparator
				.comparingInt(RankedTask::score).reversed()
				.thenComparingInt(RankedTask::originalIndex));
		return ranked.stream().map(RankedTask::task).toList();
	}

	private List<CaseTaskListItemDto> applyCaseColumnFilter(List<CaseTaskListItemDto> tasks, Long selectedCaseId) {
		if (tasks == null || tasks.isEmpty()) {
			return List.of();
		}
		if (selectedCaseId == null) {
			return tasks;
		}
		return tasks.stream()
				.filter(task -> task.caseId() == selectedCaseId.longValue())
				.toList();
	}

	private void syncMyTaskStatusFilterOptions() {
		if (myTasksStatusFilterChoice == null) {
			return;
		}
		MyTasksStatusFilterOption selected = myTasksStatusFilterChoice.getSelectionModel().getSelectedItem();
		String selectedKey = selected == null ? null : selected.systemKey();
		String selectedName = selected == null ? null : selected.displayName();
		List<MyTasksStatusFilterOption> options = new ArrayList<>();
		options.add(ALL_ACTIVE_TASK_STATUSES_OPTION);
		for (TaskStatusOptionDto status : myTaskStatusOptions == null ? List.<TaskStatusOptionDto>of() : myTaskStatusOptions) {
			String key = normalizeStatusKey(status.systemKey());
			String name = safe(status.name()).trim();
			if ("completed".equals(key) || "complete".equals(key) || "closed".equals(key)) {
				continue;
			}
			if ("open".equals(key) || "waiting".equals(key) || "open".equalsIgnoreCase(name) || "waiting".equalsIgnoreCase(name)) {
				options.add(new MyTasksStatusFilterOption(MyTasksStatusFilterKind.STATUS, key, name, name.isBlank() ? status.systemKey() : name));
			}
		}
		options.add(COMPLETED_TASK_STATUS_OPTION);
		options.add(ALL_TASK_STATUSES_OPTION);
		myTasksStatusFilterChoice.getItems().setAll(options);
		MyTasksStatusFilterOption toSelect = options.stream()
				.filter(option -> selectedKey != null && Objects.equals(selectedKey, option.systemKey()))
				.findFirst()
				.or(() -> options.stream().filter(option -> selectedName != null && Objects.equals(selectedName, option.displayName())).findFirst())
				.orElse(ALL_ACTIVE_TASK_STATUSES_OPTION);
		myTasksStatusFilterChoice.getSelectionModel().select(toSelect);
	}

	private MyTasksStatusFilterOption selectedMyTaskStatusFilter() {
		if (myTasksStatusFilterChoice == null || myTasksStatusFilterChoice.getSelectionModel().getSelectedItem() == null) {
			return ALL_ACTIVE_TASK_STATUSES_OPTION;
		}
		return myTasksStatusFilterChoice.getSelectionModel().getSelectedItem();
	}

	private boolean matchesSelectedMyTaskStatus(CaseTaskListItemDto task, MyTasksStatusFilterOption option) {
		MyTasksStatusFilterOption resolved = option == null ? ALL_ACTIVE_TASK_STATUSES_OPTION : option;
		boolean completed = task != null && task.completedAt() != null;
		return switch (resolved.kind()) {
			case ALL -> true;
			case COMPLETED -> completed;
			case ALL_ACTIVE -> showCompletedMyTasks || !completed;
			case STATUS -> !completed && matchesTaskStatus(task, resolved);
		};
	}

	private boolean matchesTaskStatus(CaseTaskListItemDto task, MyTasksStatusFilterOption option) {
		String taskName = safe(task == null ? null : task.taskStatusName()).trim();
		String selectedKey = normalizeStatusKey(option == null ? null : option.systemKey());
		if (!selectedKey.isBlank()) {
			return selectedKey.equals(normalizeStatusKey(taskName));
		}
		return taskName.equalsIgnoreCase(safe(option == null ? null : option.displayName()).trim());
	}

	private static String normalizeStatusKey(String value) {
		return safe(value).trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
	}

	private void syncMyTaskPriorityFilterOptions() {
		if (myTasksPriorityFilterChoice == null) {
			return;
		}
		PriorityFilterOption selectedOption = myTasksPriorityFilterChoice.getSelectionModel().getSelectedItem();
		Integer selectedId = selectedOption == null ? null : selectedOption.priorityId();
		java.util.Map<Integer, String> priorities = myTaskPrioritiesById == null ? java.util.Map.of() : myTaskPrioritiesById;
		List<PriorityFilterOption> options = new ArrayList<>();
		options.add(ALL_PRIORITIES_OPTION);
		priorities.entrySet().stream()
				.map(entry -> new PriorityFilterOption(entry.getKey(), entry.getValue()))
				.sorted(Comparator.comparing(
						(PriorityFilterOption option) -> safe(option.displayName()).toLowerCase(Locale.ROOT),
						Comparator.nullsLast(String::compareToIgnoreCase)))
				.forEach(options::add);
		myTasksPriorityFilterChoice.getItems().setAll(options);
		Integer priorityIdToApply = selectedId != null ? selectedId : preferredMyTasksPriorityFilterId;
		if (priorityIdToApply != null && priorities.containsKey(priorityIdToApply)) {
			final Integer targetPriorityId = priorityIdToApply;
			myTasksPriorityFilterChoice.getSelectionModel().select(
					options.stream()
							.filter(option -> targetPriorityId.equals(option.priorityId()))
							.findFirst()
							.orElse(ALL_PRIORITIES_OPTION));
		} else {
			myTasksPriorityFilterChoice.getSelectionModel().select(ALL_PRIORITIES_OPTION);
		}
		preferredMyTasksPriorityFilterId = null;
	}

	private Integer selectedPriorityFilterId() {
		if (myTasksPriorityFilterChoice == null) {
			return null;
		}
		PriorityFilterOption option = myTasksPriorityFilterChoice.getSelectionModel().getSelectedItem();
		return option == null ? null : option.priorityId();
	}

	private void syncMyTaskCaseFilterOptions() {
		if (myTasksCaseFilterChoice == null) {
			return;
		}
		CaseFilterOption selectedOption = myTasksCaseFilterChoice.getSelectionModel().getSelectedItem();
		Long selectedId = selectedOption == null ? null : selectedOption.caseId();

		java.util.Map<Long, String> caseById = new java.util.LinkedHashMap<>();
		for (CaseTaskListItemDto task : myTasks) {
			if (task == null || task.caseId() <= 0) {
				continue;
			}
			caseById.putIfAbsent(task.caseId(), safe(task.caseName()));
		}

		List<CaseFilterOption> options = new ArrayList<>();
		options.add(ALL_CASES_OPTION);
		caseById.entrySet().stream()
				.map(entry -> new CaseFilterOption(entry.getKey(), entry.getValue()))
				.sorted(Comparator.comparing(
						(CaseFilterOption option) -> normalizeCaseFilterSortKey(option.displayName()),
						Comparator.nullsLast(String::compareToIgnoreCase)))
				.forEach(options::add);

		myTasksCaseFilterChoice.getItems().setAll(options);
		Long caseIdToApply = selectedId != null ? selectedId : preferredMyTasksCaseFilterId;
		if (caseIdToApply != null && caseById.containsKey(caseIdToApply)) {
			final Long targetCaseId = caseIdToApply;
			myTasksCaseFilterChoice.getSelectionModel().select(
					options.stream()
							.filter(option -> targetCaseId.equals(option.caseId()))
							.findFirst()
							.orElse(ALL_CASES_OPTION));
		} else {
			myTasksCaseFilterChoice.getSelectionModel().select(ALL_CASES_OPTION);
		}
		preferredMyTasksCaseFilterId = null;
	}

	private String restoreMyTasksSortPreference() {
		String value = userPreferencesService == null ? null : userPreferencesService.getString(PREF_MY_TASKS_SORT, MY_TASKS_SORT_DUE_ASC);
		return MY_TASKS_SORT_DUE_DESC.equals(value) ? MY_TASKS_SORT_DUE_DESC : MY_TASKS_SORT_DUE_ASC;
	}

	private boolean restoreMyTasksShowCompletedPreference() {
		return userPreferencesService != null && userPreferencesService.getBoolean(PREF_MY_TASKS_SHOW_COMPLETED, false);
	}

	private Integer restoreMyTasksPriorityFilterPreference() {
		String value = userPreferencesService == null ? null : userPreferencesService.getString(PREF_MY_TASKS_PRIORITY_FILTER, "");
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			int parsed = Integer.parseInt(value.trim());
			return parsed > 0 ? parsed : null;
		} catch (NumberFormatException ignored) {
			return null;
		}
	}

	private String restoreMyTasksLaneOrderPreference() {
		String value = userPreferencesService == null ? null : userPreferencesService.getString(PREF_MY_TASKS_LANE_ORDER, MY_TASKS_COLUMN_ORDER_CASE_NAME);
		return MY_TASKS_COLUMN_ORDER_OLDEST_INCOMPLETE_DUE.equals(value)
				? MY_TASKS_COLUMN_ORDER_OLDEST_INCOMPLETE_DUE
				: MY_TASKS_COLUMN_ORDER_CASE_NAME;
	}

	private Long restoreMyTasksCaseFilterPreference() {
		String value = userPreferencesService == null ? null : userPreferencesService.getString(PREF_MY_TASKS_CASE_FILTER, "");
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			long parsed = Long.parseLong(value.trim());
			return parsed > 0 ? parsed : null;
		} catch (NumberFormatException ignored) {
			return null;
		}
	}

	private void persistMyTasksSortPreference(String value) {
		if (suppressMyTaskPreferenceWrites || userPreferencesService == null) {
			return;
		}
		userPreferencesService.putString(PREF_MY_TASKS_SORT, MY_TASKS_SORT_DUE_DESC.equals(value) ? MY_TASKS_SORT_DUE_DESC : MY_TASKS_SORT_DUE_ASC);
	}

	private void persistMyTasksShowCompletedPreference(boolean value) {
		if (suppressMyTaskPreferenceWrites || userPreferencesService == null) {
			return;
		}
		userPreferencesService.putBoolean(PREF_MY_TASKS_SHOW_COMPLETED, value);
	}

	private void persistMyTasksPriorityFilterPreference(PriorityFilterOption option) {
		if (suppressMyTaskPreferenceWrites || userPreferencesService == null) {
			return;
		}
		Integer priorityId = option == null ? null : option.priorityId();
		userPreferencesService.putString(PREF_MY_TASKS_PRIORITY_FILTER, priorityId == null ? "" : String.valueOf(priorityId));
	}

	private void persistMyTasksLaneOrderPreference(String value) {
		if (suppressMyTaskPreferenceWrites || userPreferencesService == null) {
			return;
		}
		userPreferencesService.putString(
				PREF_MY_TASKS_LANE_ORDER,
				MY_TASKS_COLUMN_ORDER_OLDEST_INCOMPLETE_DUE.equals(value)
						? MY_TASKS_COLUMN_ORDER_OLDEST_INCOMPLETE_DUE
						: MY_TASKS_COLUMN_ORDER_CASE_NAME);
	}

	private void persistMyTasksCaseFilterPreference(CaseFilterOption option) {
		if (suppressMyTaskPreferenceWrites || userPreferencesService == null) {
			return;
		}
		Long caseId = option == null ? null : option.caseId();
		userPreferencesService.putString(PREF_MY_TASKS_CASE_FILTER, caseId == null ? "" : String.valueOf(caseId));
	}

	private Long selectedCaseFilterId() {
		if (myTasksCaseFilterChoice == null) {
			return null;
		}
		CaseFilterOption option = myTasksCaseFilterChoice.getSelectionModel().getSelectedItem();
		return option == null ? null : option.caseId();
	}

	private String normalizeCaseFilterSortKey(String caseName) {
		String trimmed = safe(caseName).trim();
		if (trimmed.isEmpty()) {
			return null;
		}
		return trimmed.toLowerCase(Locale.ROOT);
	}

	private int myTaskSearchScore(CaseTaskListItemDto task, String normalizedQuery) {
		if (task == null || normalizedQuery == null || normalizedQuery.isEmpty()) {
			return 0;
		}
		if (containsIgnoreCase(task.title(), normalizedQuery)) {
			return 4;
		}
		if (containsIgnoreCase(task.description(), normalizedQuery)) {
			return 3;
		}
		if (containsIgnoreCase(task.caseName(), normalizedQuery)) {
			return 2;
		}
		if (containsIgnoreCase(task.createdByDisplayName(), normalizedQuery)) {
			return 1;
		}
		return 0;
	}

	private String normalizeSearchQuery(String rawQuery) {
		if (rawQuery == null) {
			return "";
		}
		return rawQuery.trim().toLowerCase(Locale.ROOT);
	}

	private boolean containsIgnoreCase(String value, String normalizedQuery) {
		return safe(value).toLowerCase(Locale.ROOT).contains(normalizedQuery);
	}

	private CaseTaskService.MyTasksSortOption selectedMyTaskSort() {
		if (MY_TASKS_SORT_DUE_DESC.equals(myTasksSortChoice == null ? null : myTasksSortChoice.getValue())) {
			return CaseTaskService.MyTasksSortOption.DUE_DATE_DESC;
		}
		return CaseTaskService.MyTasksSortOption.DUE_DATE_ASC;
	}

	private void updateMyTasksCompletionToggleLabel() {
		if (myTasksShowCompletedButton == null) {
			return;
		}
		myTasksShowCompletedButton.setText(showCompletedMyTasks ? "Hide Completed" : "Show Completed");
	}

	private void openTask(Long taskId) {
		if (taskId != null && taskId > 0 && onOpenTask != null) {
			onOpenTask.accept(taskId);
		}
	}

	private void onToggleMyTaskComplete(Long taskId) {
        if (api != null) {
            findMyTaskById(taskId).ifPresent(row -> api.task(taskId, row.completedAt() == null));
            renderMyTasks();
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
		boolean currentlyCompleted = findMyTaskById(taskId)
				.map(task -> task.completedAt() != null)
				.orElse(false);

		new Thread(() ->
		{
			try {
				if (currentlyCompleted) {
					caseTaskService.uncompleteTask(taskId, shaleClientId, appState.getUserId());
				} else {
					caseTaskService.completeTask(taskId, shaleClientId, appState.getUserId());
				}
				runOnFx(() -> {
					myTasksDirty = true;
					refreshMyTasks(true);
				});
			} catch (Exception ex) {
				runOnFx(() -> showTaskActionError("Failed to update task completion. " + rootCauseMessage(ex)));
			}
		}, "my-shale-toggle-task-" + taskId).start();
	}

	private Optional<CaseTaskListItemDto> findMyTaskById(Long taskId) {
		if (taskId == null || myTasks == null) {
			return Optional.empty();
		}
		for (CaseTaskListItemDto task : myTasks) {
			if (task.id() == taskId.longValue()) {
				return Optional.of(task);
			}
		}
		return Optional.empty();
	}

	private void showTaskDetailPopup(Long taskId) {
		long clickReceivedAt = PerfLog.start();
		PerfLog.log("TASK_DETAIL_TIMING", "click_received", "context=MY_TASKS taskId=" + taskId);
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
			PerfLog.log("TASK_DETAIL_TIMING", "open_skipped_in_flight", "context=MY_TASKS taskId=" + taskId);
			return;
		}
		Optional<CaseTaskListItemDto> summary = findMyTaskById(taskId);
		final AtomicBoolean dialogMutatedAssignments = new AtomicBoolean(false);
		TaskDetailDialog.TaskDetailModel model = new TaskDetailDialog.TaskDetailModel(
				taskId,
				summary.map(CaseTaskListItemDto::caseId).orElse(0L),
				summary.map(CaseTaskListItemDto::caseName).orElse(""),
				summary.map(CaseTaskListItemDto::caseResponsibleAttorney).orElse(""),
				summary.map(CaseTaskListItemDto::caseResponsibleAttorneyColor).orElse(""),
				summary.map(CaseTaskListItemDto::caseNonEngagementLetterSent).orElse(null),
				summary.map(CaseTaskListItemDto::casePrimaryStatusName).orElse(""),
				summary.map(CaseTaskListItemDto::casePrimaryStatusColor).orElse(""),
				summary.map(CaseTaskListItemDto::casePracticeAreaColor).orElse(""),
				CaseCardFactory.toPresentationDates(taskCaseCardDates.getOrDefault(
						summary.map(CaseTaskListItemDto::caseId).orElse(0L), List.of())),
				summary.map(CaseTaskListItemDto::title).orElse(""),
				summary.map(CaseTaskListItemDto::description).orElse(""),
				summary.map(CaseTaskListItemDto::dueAt).orElse(null),
				null,
				null,
				summary.map(CaseTaskListItemDto::createdByDisplayName).orElse(""),
				List.of(),
				List.of(),
				List.of(),
				summary.map(item -> item.completedAt() != null).orElse(false));
		PerfLog.logElapsed("TASK_DETAIL_TIMING", "shell_stage_created", "context=MY_TASKS taskId=" + taskId, PerfLog.elapsedMs(clickReceivedAt));
		try {
			auditTaskRead(taskId);
			Optional<TaskDetailDialog.TaskDetailResult> result = TaskDetailDialog.showAndWait(
					"MY_TASKS",
					clickReceivedAt,
					taskDialogOwner(),
					model,
					List.of(),
					List.of(),
					id ->
					{
						TaskDetailDto detail = caseTaskService.loadTaskDetail(id, shaleClientId);
						List<TaskStatusOptionDto> statuses = caseTaskService.loadActiveTaskStatuses(shaleClientId);
						List<TaskPriorityOptionDto> priorities = caseTaskService.loadActivePriorities(shaleClientId);
						if (detail == null) {
							throw new IllegalStateException("Task was not found or may have been deleted.");
						}
						return new TaskDetailDialog.CoreTaskHydration(detail, statuses, priorities);
					},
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
							dialogMutatedAssignments.set(true);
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
							dialogMutatedAssignments.set(true);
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
					onOpenUser,
					onOpenCase,
					caseTaskService.resolveTaskDueDatePolicy(shaleClientId));
			if (result.isEmpty()) {
				if (dialogMutatedAssignments.get()) {
					myTasksDirty = true;
					refreshMyTasks(true);
				}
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
		} catch (Exception ex) {
			showTaskActionError("Failed to load task details. " + rootCauseMessage(ex));
		} finally {
			taskDetailDialogInFlight.set(false);
		}
	}

	private void auditTaskRead(Long taskId) {
		if (phiReadAuditService == null || taskId == null || taskId <= 0) {
			return;
		}
		phiReadAuditService.auditRead("Task.Detail.Read", "Task.Detail", "Task", taskId);
		phiReadAuditService.auditRead("Task.Activity.Read", "Task.Activity", "Task", taskId);
	}

	private void saveTaskFromDetail(
			long taskId,
			int shaleClientId,
			int currentUserId,
			TaskDetailDialog.SaveTaskPayload payload) {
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
				refreshEditedTaskCollectionAfterMutation(taskId, shaleClientId, currentUserId);
			} catch (Exception ex) {
				runOnFx(() -> showTaskActionError("Failed to save task. " + rootCauseMessage(ex)));
			}
		}, "my-shale-task-save-" + taskId).start();
	}

	private void deleteTaskFromDetail(long taskId, int shaleClientId, int currentUserId) {
		new Thread(() ->
		{
			try {
				caseTaskService.deleteTask(taskId, shaleClientId, currentUserId);
				runOnFx(() -> {
					myTasksDirty = true;
					refreshMyTasks(true);
				});
			} catch (Exception ex) {
				runOnFx(() -> showTaskActionError("Failed to delete task. " + rootCauseMessage(ex)));
			}
		}, "my-shale-task-delete-" + taskId).start();
	}

	private void refreshEditedTaskCollectionAfterMutation(long taskId, int shaleClientId, int currentUserId) {
		CaseTaskService.MyTasksSortOption sortOption = selectedMyTaskSort();
		boolean includeCompleted = showCompletedMyTasks || selectedMyTaskStatusFilter().kind() == MyTasksStatusFilterKind.COMPLETED
				|| selectedMyTaskStatusFilter().kind() == MyTasksStatusFilterKind.ALL;
		MyTasksSource sourceAtRefresh = myTasksSource;
		try {
			List<CaseTaskListItemDto> refreshedTasks = sourceAtRefresh == MyTasksSource.CREATED_BY_ME
					? caseTaskService.loadTasksCreatedByUser(shaleClientId, currentUserId, sortOption, includeCompleted)
					: caseTaskService.loadMyTasks(shaleClientId, currentUserId, sortOption, includeCompleted);
			List<Long> taskIds = (refreshedTasks == null ? List.<CaseTaskListItemDto>of() : refreshedTasks).stream()
					.map(CaseTaskListItemDto::id)
					.toList();
			java.util.Map<Long, List<TaskCardFactory.AssignedUserModel>> assignedByTask = taskIds.isEmpty()
					? java.util.Map.of()
					: caseTaskService.loadAssignedUsersForTasks(taskIds, shaleClientId).stream()
						.collect(java.util.stream.Collectors.groupingBy(
								CaseTaskService.TaskAssignedUsersByTask::taskId,
								java.util.stream.Collectors.mapping(
										row -> new TaskCardFactory.AssignedUserModel(row.userId(), row.displayName(), row.color()),
										java.util.stream.Collectors.toList())));
			runOnFx(() -> {
				myTasks = refreshedTasks == null ? List.of() : refreshedTasks;
				myTaskAssignedUsers = assignedByTask;
				myTasksLoadedOnce = true;
				myTasksDirty = false;
				syncMyTaskPriorityFilterOptions();
				syncMyTaskCaseFilterOptions();
				renderActiveTaskViews();
			});
		} catch (Exception ex) {
			runOnFx(() -> showTaskActionError("Task was saved, but the card could not be refreshed. " + rootCauseMessage(ex)));
		}
	}

	private void showTaskActionError(String message) {
		AppDialogs.showError(taskDialogOwner(), "Tasks", message);
	}

	private void suppressMyTasksScrollTopRightCornerOverlay() {
		// no-op: retained to keep existing my-tasks rendering flow stable
	}

	private String rootCauseMessage(Throwable throwable) {
		if (throwable == null) {
			return "";
		}
		Throwable current = throwable;
		while (current.getCause() != null && current.getCause() != current) {
			current = current.getCause();
		}
		String message = current.getMessage();
		return (message == null || message.isBlank()) ? "" : "Details: " + message;
	}

	private Window taskDialogOwner() {
		if (myTasksList != null && myTasksList.getScene() != null) {
			return myTasksList.getScene().getWindow();
		}
		return null;
	}

	private static void setVisibleManaged(Node node, boolean visible) {
		if (node == null) {
			return;
		}
		node.setVisible(visible);
		node.setManaged(visible);
	}

	private static void updateResultCount(Label label, int count) {
		if (label == null) {
			return;
		}
		int safeCount = Math.max(0, count);
		label.setText(safeCount + (safeCount == 1 ? " result" : " results"));
	}

	private static void runOnFx(Runnable runnable) {
		if (Platform.isFxApplicationThread()) {
			runnable.run();
		} else {
			Platform.runLater(runnable);
		}
	}

	private static String safe(String s) {
		return s == null ? "" : s;
	}

	private record CaseFilterOption(Long caseId, String displayName) {
		@Override
		public String toString() {
			return safe(displayName);
		}
	}

	private record PriorityFilterOption(Integer priorityId, String displayName) {
		@Override
		public String toString() {
			String text = safe(displayName).trim();
			return text.isBlank() ? "All Priorities" : text;
		}
	}

	private record MyTasksStatusFilterOption(MyTasksStatusFilterKind kind, String systemKey, String statusName, String displayName) {
		@Override
		public String toString() {
			String text = safe(displayName).trim();
			return text.isBlank() ? "All Active" : text;
		}
	}

	enum CaseRadarSeverity {
		CRITICAL("critical"),
		WARNING("warning"),
		POSITIVE("positive"),
		NEUTRAL("neutral");

		private final String styleSuffix;

		CaseRadarSeverity(String styleSuffix) {
			this.styleSuffix = styleSuffix;
		}

		String styleSuffix() {
			return styleSuffix;
		}

		int sortOrder() {
			return switch (this) {
				case CRITICAL -> 0;
				case WARNING -> 1;
				case POSITIVE -> 2;
				case NEUTRAL -> 3;
			};
		}
	}

	enum CaseRadarAction {
		NONE,
		OVERDUE_TASKS,
		SOL_DUE_14_DAYS,
		SOL_DUE_15_TO_30_DAYS,
		TORT_NOTICE_DUE_14_DAYS,
		TORT_NOTICE_DUE_15_TO_30_DAYS,
		INACTIVE_ASSIGNED_CASES,
		RECENTLY_UPDATED_ASSIGNED_CASES
	}

	private enum CaseDeadlineWindow {
		DUE_WITHIN_14_DAYS,
		DUE_15_TO_30_DAYS
	}

	record CaseRadarRow(CaseRadarSeverity severity, String label, long count, String helperText, CaseRadarAction action) {
	}


	enum ImportantDateType {
		TASK("Task", "task"),
		SOL("SOL", "sol"),
		TORT_NOTICE("Tort Notice", "tort-notice"),
		CALENDAR("Calendar", "calendar");

		private final String label;
		private final String styleSuffix;

		ImportantDateType(String label, String styleSuffix) {
			this.label = label;
			this.styleSuffix = styleSuffix;
		}

		String label() {
			return label;
		}

		String styleSuffix() {
			return styleSuffix;
		}
	}

	enum ImportantDateSeverity {
		CRITICAL("critical"),
		WARNING("warning"),
		NEUTRAL("neutral");

		private final String styleSuffix;

		ImportantDateSeverity(String styleSuffix) {
			this.styleSuffix = styleSuffix;
		}

		String styleSuffix() {
			return styleSuffix;
		}

		static ImportantDateSeverity fromDate(LocalDate date, LocalDate today) {
			if (date == null || today == null) {
				return NEUTRAL;
			}
			if (!date.isAfter(today.plusDays(7))) {
				return CRITICAL;
			}
			if (!date.isAfter(today.plusDays(14))) {
				return WARNING;
			}
			return NEUTRAL;
		}
	}

	record ImportantDateItem(LocalDate date, ImportantDateType type, ImportantDateSeverity severity, String title, Long caseId, Long taskId) {
	}


	enum RecentCaseActivityType {
		CASE_UPDATE("update", 0),
		TASK_COMPLETED("task-completed", 1),
		TASK_CREATED("task-created", 2);

		private final String styleSuffix;
		private final int priority;

		RecentCaseActivityType(String styleSuffix, int priority) {
			this.styleSuffix = styleSuffix;
			this.priority = priority;
		}

		String styleSuffix() {
			return styleSuffix;
		}

		int priority() {
			return priority;
		}
	}

	record RecentCaseActivityItem(
			RecentCaseActivityType type,
			String icon,
			String summary,
			String caseName,
			LocalDateTime occurredAt,
			Long caseId,
			Long sourceId) {
		static RecentCaseActivityItem caseUpdate(CaseUpdateDto update, String caseName) {
			String note = safe(update == null ? null : update.getNoteText()).trim();
			String summary = note.isBlank() ? "Case update added" : "Case update added: " + compactActivityText(note);
			return new RecentCaseActivityItem(
					RecentCaseActivityType.CASE_UPDATE,
					"•",
					summary,
					safe(caseName).isBlank() ? "Case #" + (update == null ? "" : update.getCaseId()) : safe(caseName).trim(),
					update == null ? null : update.getCreatedAt(),
					update == null ? null : update.getCaseId(),
					update == null ? null : update.getId());
		}
		static RecentCaseActivityItem caseUpdate(RecentCaseUpdateActivityDto update) {
			String note = safe(update == null ? null : update.noteText()).trim();
			String summary = note.isBlank() ? "Case update added" : "Case update added: " + compactActivityText(note);
			return new RecentCaseActivityItem(
					RecentCaseActivityType.CASE_UPDATE,
					"•",
					summary,
					safe(update == null ? null : update.caseName()).isBlank() ? "Case #" + (update == null ? "" : update.caseId()) : safe(update.caseName()).trim(),
					update == null ? null : update.createdAt(),
					update == null ? null : update.caseId(),
					update == null ? null : update.id());
		}

	}

	private static String compactActivityText(String text) {
		String normalized = safe(text).replaceAll("\\s+", " ").trim();
		if (normalized.length() <= 80) {
			return normalized;
		}
		return normalized.substring(0, 77).trim() + "…";
	}

	private record MyCaseSummaryRow(Integer statusId, String statusName, String statusColor, long count) {
	}

	private record BoardStatusFilterOption(Integer statusId, String displayName) {
		@Override
		public String toString() {
			String text = safe(displayName).trim();
			return text.isBlank() ? "All Statuses" : text;
		}
	}

	private record TaskLaneKey(
			Long caseId,
			String displayName,
			String responsibleAttorney,
			String responsibleAttorneyColor,
			boolean nonEngagementLetterSent
	) {
	}

	private enum LaneUrgency {
		NONE,
		DUE_SOON,
		OVERDUE
	}

	private static final class CaseCardVm {
		final long id;
		final String name;
		final LocalDate intakeDate;
		final LocalDate solDate;
		final LocalDate tortNoticeDate;
		final Integer primaryStatusId;
		final String responsibleAttorney;
		final String responsibleAttorneyColor;
		final Boolean nonEngagementLetterSent;
		final String primaryStatusName;
		final String primaryStatusColor;
		final String practiceAreaColor;
		final LocalDateTime updatedAt;

		CaseCardVm(long id, String name, LocalDate intakeDate, LocalDate solDate, LocalDate tortNoticeDate, Integer primaryStatusId,
				String responsibleAttorney, String responsibleAttorneyColor, Boolean nonEngagementLetterSent,
				String primaryStatusName, String primaryStatusColor, String practiceAreaColor, LocalDateTime updatedAt) {
			this.id = id;
			this.name = Objects.requireNonNullElse(name, "");
			this.intakeDate = intakeDate;
			this.solDate = solDate;
			this.tortNoticeDate = tortNoticeDate;
			this.primaryStatusId = primaryStatusId;
			this.responsibleAttorney = Objects.requireNonNullElse(responsibleAttorney, "");
			this.responsibleAttorneyColor = Objects.requireNonNullElse(responsibleAttorneyColor, "");
			this.nonEngagementLetterSent = nonEngagementLetterSent;
			this.primaryStatusName = Objects.requireNonNullElse(primaryStatusName, "");
			this.primaryStatusColor = Objects.requireNonNullElse(primaryStatusColor, "");
			this.practiceAreaColor = Objects.requireNonNullElse(practiceAreaColor, "");
			this.updatedAt = updatedAt;
		}

		boolean sameContent(CaseCardVm other) {
			if (other == null) {
				return false;
			}
			return id == other.id
					&& Objects.equals(name, other.name)
					&& Objects.equals(intakeDate, other.intakeDate)
					&& Objects.equals(solDate, other.solDate)
					&& Objects.equals(tortNoticeDate, other.tortNoticeDate)
					&& Objects.equals(primaryStatusId, other.primaryStatusId)
					&& Objects.equals(responsibleAttorney, other.responsibleAttorney)
					&& Objects.equals(responsibleAttorneyColor, other.responsibleAttorneyColor)
					&& Objects.equals(nonEngagementLetterSent, other.nonEngagementLetterSent)
					&& Objects.equals(primaryStatusName, other.primaryStatusName)
					&& Objects.equals(primaryStatusColor, other.primaryStatusColor)
					&& Objects.equals(practiceAreaColor, other.practiceAreaColor)
					&& Objects.equals(updatedAt, other.updatedAt);
		}
	}
}
