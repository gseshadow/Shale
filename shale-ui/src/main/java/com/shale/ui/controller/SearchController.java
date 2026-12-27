package com.shale.ui.controller;

import com.shale.contracts.*;

import com.shale.core.model.Organization;
import com.shale.core.model.CalendarFeedItem;
import com.shale.contracts.CaseSummaryRecords;
import com.shale.contracts.ContactRecords;
import com.shale.contracts.UserRecords;
import com.shale.contracts.TaskRecords;
import com.shale.contracts.CalendarEventRecords;
import com.shale.ui.component.factory.CaseCardFactory;
import com.shale.ui.component.factory.CaseCardFactory.CaseCardModel;
import com.shale.ui.component.factory.ContactCardFactory;
import com.shale.ui.component.factory.ContactCardFactory.ContactCardModel;
import com.shale.ui.component.factory.OrganizationCardFactory;
import com.shale.ui.component.factory.UserCardFactory;
import com.shale.ui.component.factory.UserCardFactory.UserCardModel;
import com.shale.ui.component.factory.TaskCardFactory;
import com.shale.ui.component.factory.CalendarEventCardFactory;
import com.shale.ui.component.dialog.AppDialogs;
import com.shale.ui.util.ActionButtonFactory;
import com.shale.ui.util.ControlStyles;
import com.shale.ui.services.CaseDetailService;
import com.shale.ui.services.LiveUpdateEvents;
import com.shale.ui.services.SearchService;
import com.shale.ui.services.UiRuntimeBridge;
import com.shale.ui.state.AppState;
import com.shale.ui.util.UiStateLabels;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class SearchController {

	private static final double CASE_CARD_WIDTH = 380;
	private static final double CONTACT_CARD_WIDTH = 340;
	private static final double ORGANIZATION_CARD_WIDTH = 340;
	private static final double USER_CARD_WIDTH = 280;
	private static final double TASK_CARD_WIDTH = 340;
	private static final double EVENT_CARD_WIDTH = 340;

	@FXML
	private Label searchSummaryLabel;
	@FXML
	private Label searchLoadingLabel;
	@FXML
	private FlowPane casesFlow;
	@FXML
	private Label casesEmptyLabel;
	@FXML
	private VBox deletedCasesSection;
	@FXML
	private FlowPane deletedCasesFlow;
	@FXML
	private Label deletedCasesEmptyLabel;
	@FXML
	private FlowPane contactsFlow;
	@FXML
	private Label contactsEmptyLabel;
	@FXML
	private FlowPane organizationsFlow;
	@FXML
	private Label organizationsEmptyLabel;
	@FXML
	private FlowPane usersFlow;
	@FXML
	private Label usersEmptyLabel;
	@FXML
	private FlowPane tasksFlow;
	@FXML
	private Label tasksEmptyLabel;
	@FXML
	private FlowPane calendarEventsFlow;
	@FXML
	private Label calendarEventsEmptyLabel;

	private AppState appState;
	private SearchService searchService;
	private CaseDetailService caseDetailService;
	private UiRuntimeBridge runtimeBridge;
	private String query = "";
	private CaseCardFactory caseCardFactory;
	private ContactCardFactory contactCardFactory;
	private OrganizationCardFactory organizationCardFactory;
	private UserCardFactory userCardFactory;
	private TaskCardFactory taskCardFactory;
	private final CalendarEventCardFactory calendarEventCardFactory = new CalendarEventCardFactory();
	private Consumer<Long> onOpenTask = id ->
	{
	};
	private Consumer<Long> onOpenCalendarEvent = id ->
	{
	};
	private int loadGeneration = 0;
	private Consumer<UiRuntimeBridge.CaseUpdatedEvent> liveCaseUpdatedHandler;
	private Consumer<UiRuntimeBridge.EntityUpdatedEvent> liveContactUpdatedHandler;
	private boolean liveSubscribed;

	private final ExecutorService dbExec = Executors.newSingleThreadExecutor(r ->
	{
		Thread t = new Thread(r, "global-search-loader");
		t.setDaemon(true);
		return t;
	});

	private java.util.function.Supplier<SearchService.SearchResults> apiSearch;
    private com.shale.contracts.CaseManagement management;
    public void bindManagement(com.shale.contracts.CaseManagement service) { management=service; }
    public void bindSearch(java.util.function.Supplier<SearchService.SearchResults> search) { apiSearch = search; }

    public void init(AppState appState,
			SearchService searchService,
			CaseDetailService caseDetailService,
			UiRuntimeBridge runtimeBridge,
			String query,
			Consumer<Integer> onOpenCase,
			Consumer<Integer> onOpenContact,
			Consumer<Integer> onOpenOrganization,
			Consumer<Integer> onOpenUser,
			Consumer<Long> onOpenTask,
			Consumer<Long> onOpenCalendarEvent) {
		this.appState = appState;
		this.searchService = searchService;
		this.caseDetailService = caseDetailService;
		this.runtimeBridge = runtimeBridge;
		this.query = query == null ? "" : query.trim();
		this.caseCardFactory = new CaseCardFactory(onOpenCase == null ? id ->
		{
		} : onOpenCase);
		this.contactCardFactory = new ContactCardFactory(onOpenContact == null ? id ->
		{
		} : onOpenContact);
		this.organizationCardFactory = new OrganizationCardFactory(onOpenOrganization == null ? id ->
		{
		} : onOpenOrganization);
		this.userCardFactory = new UserCardFactory(onOpenUser == null ? id ->
		{
		} : onOpenUser);
		this.onOpenTask = onOpenTask == null ? id ->
		{
		} : onOpenTask;
		this.onOpenCalendarEvent = onOpenCalendarEvent == null ? id ->
		{
		} : onOpenCalendarEvent;
		this.taskCardFactory = new TaskCardFactory(this.onOpenTask, id ->
		{
		}, onOpenCase == null ? id ->
		{
		} : onOpenCase, id ->
		{
		});
	}

	@FXML
	private void initialize() {
		configureFlow(casesFlow, 16, 16, 1200);
		configureFlow(deletedCasesFlow, 16, 16, 1200);
		configureFlow(contactsFlow, 16, 16, 1040);
		configureFlow(organizationsFlow, 16, 16, 1040);
		configureFlow(usersFlow, 16, 16, 1040);
		configureFlow(tasksFlow, 16, 16, 1040);
		configureFlow(calendarEventsFlow, 16, 16, 1040);
		Platform.runLater(this::loadResults);
		if (casesFlow != null) {
			casesFlow.sceneProperty().addListener((obs, oldScene, newScene) ->
			{
				if (newScene == null) {
					unsubscribeLiveCaseUpdates();
				} else {
					subscribeLiveCaseUpdates();
				}
			});
		}
		subscribeLiveCaseUpdates();
	}

	private void subscribeLiveCaseUpdates() {
		if (runtimeBridge == null || liveSubscribed) {
			return;
		}
		liveCaseUpdatedHandler = event ->
		{
			String mine = runtimeBridge == null ? "" : runtimeBridge.getClientInstanceId();
			if (!mine.isBlank() && mine.equals(event.clientInstanceId())) {
				return;
			}
			Platform.runLater(this::loadResults);
		};
		runtimeBridge.subscribeCaseUpdated(liveCaseUpdatedHandler);
		liveContactUpdatedHandler = event ->
		{
			if (event != null && (LiveUpdateEvents.ENTITY_CONTACT.equals(event.entityType())
					|| LiveUpdateEvents.ENTITY_CASE_DATE_PRESENTATION.equals(event.entityType())) && appState != null
					&& java.util.Objects.equals(appState.getShaleClientId(), event.shaleClientId()))
				Platform.runLater(this::loadResults);
		};
		runtimeBridge.subscribeEntityUpdated(liveContactUpdatedHandler);
		liveSubscribed = true;
	}

	private void unsubscribeLiveCaseUpdates() {
		if (!liveSubscribed || runtimeBridge == null || liveCaseUpdatedHandler == null) {
			return;
		}
		runtimeBridge.unsubscribeCaseUpdated(liveCaseUpdatedHandler);
		if (liveContactUpdatedHandler != null)
			runtimeBridge.unsubscribeEntityUpdated(liveContactUpdatedHandler);
		liveSubscribed = false;
	}

	private void loadResults() {
        if(directoryDisposed)return;
		loadGeneration++;
		final int generationAtSubmit = loadGeneration;
		String trimmedQuery = query == null ? "" : query.trim();

		if (searchSummaryLabel != null) {
			searchSummaryLabel.setText(trimmedQuery.isBlank() ? "Enter a search term to see results." : "Showing results for \"" + trimmedQuery + "\".");
		}
		if (trimmedQuery.isBlank()) {
			showResults(SearchService.SearchResults.empty(""));
			updateLoadingState(false);
			return;
		}

		Integer tenantId = appState == null ? null : appState.getShaleClientId();
		Integer userId = appState == null ? null : appState.getUserId();
		if (tenantId == null || tenantId <= 0) {
			showResults(SearchService.SearchResults.empty(trimmedQuery));
			if (searchSummaryLabel != null) {
				searchSummaryLabel.setText("Search is unavailable because no tenant is selected.");
			}
			updateLoadingState(false);
			return;
		}

		updateLoadingState(true);
		dbExec.submit(() ->
		{
			try {
				SearchService.SearchResults results = apiSearch != null ? apiSearch.get() : searchService.searchAll(tenantId, userId, trimmedQuery, canViewDeletedCasesInSearch());
				Platform.runLater(() ->
				{ if(directoryDisposed)return;
					if (!isCurrent(generationAtSubmit, tenantId, userId)) {
						return;
					}
					showResults(results);
					updateLoadingState(false);
				});
			} catch (RuntimeException ex) {
				Platform.runLater(() ->
				{ if(directoryDisposed)return;
					if (!isCurrent(generationAtSubmit, tenantId, userId)) {
						return;
					}
					showResults(SearchService.SearchResults.empty(trimmedQuery));
					if (searchSummaryLabel != null) {
						searchSummaryLabel.setText("Unable to load search results right now.");
					}
					updateLoadingState(false);
				});
			}
		});
	}

	private void showResults(SearchService.SearchResults results) {
		renderCases(results.cases(), results.caseCardDates());
		renderDeletedCases(results.deletedCases(), results.caseCardDates());
		renderContacts(results.contacts());
		renderOrganizations(results.organizations());
		renderUsers(results.users());
		renderTasks(results.tasks(), results.caseCardDates());
		renderCalendarEvents(results.calendarEvents());
		if (searchSummaryLabel != null && results.hasFailures()) {
			searchSummaryLabel.setText(results.hasAnyResults() ? "Some search result sections could not be loaded." : "Unable to load search results right now.");
		}
	}

	private void renderDeletedCases(List<CaseSummaryRecords.DeletedCaseRow> deletedCases, java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> dates) {
		boolean authorized = canViewDeletedCasesInSearch();
		if (deletedCasesSection != null) {
			deletedCasesSection.setVisible(authorized);
			deletedCasesSection.setManaged(authorized);
		}
		if (!authorized || deletedCasesFlow == null) {
			return;
		}
		List<Node> cards = new ArrayList<>(deletedCases.size());
		for (CaseSummaryRecords.DeletedCaseRow row : deletedCases) {
			Node card = caseCardFactory.create(toCaseCardModel(row, dates.getOrDefault(row.summary().caseId(), List.of())), CaseCardFactory.Variant.COMPACT);
			if (card instanceof Region region) {
				region.setPrefWidth(CASE_CARD_WIDTH);
				region.setMaxWidth(CASE_CARD_WIDTH);
			}
			var restoreButton = ActionButtonFactory.semantic("Restore Case", e -> onRestoreCase(row),
					ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD);
			Region spacer = new Region();
			HBox.setHgrow(spacer, Priority.ALWAYS);
			HBox actions = new HBox(8, spacer, restoreButton);
			VBox container = new VBox(6, card, actions);
			container.setPrefWidth(CASE_CARD_WIDTH);
			container.setMaxWidth(CASE_CARD_WIDTH);
			cards.add(container);
		}
		deletedCasesFlow.getChildren().setAll(cards);
		updateSectionState(deletedCasesFlow, deletedCasesEmptyLabel, cards.isEmpty());
	}

	private void renderCases(List<CaseSummaryRecords.SearchCaseRow> cases, java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> dates) {
		if (casesFlow == null) {
			return;
		}
		List<Node> cards = new ArrayList<>(cases.size());
		for (CaseSummaryRecords.SearchCaseRow row : cases) {
			Node card = caseCardFactory.create(toCaseCardModel(row, dates.getOrDefault(row.summary().caseId(), List.of())), CaseCardFactory.Variant.COMPACT);
			if (card instanceof Region region) {
				region.setPrefWidth(CASE_CARD_WIDTH);
				region.setMaxWidth(CASE_CARD_WIDTH);
			}
			cards.add(card);
		}
		casesFlow.getChildren().setAll(cards);
		updateSectionState(casesFlow, casesEmptyLabel, cards.isEmpty());
	}

	private boolean isCurrent(int generation, Integer tenantId, Integer userId) {
		return generation == loadGeneration && appState != null
				&& java.util.Objects.equals(tenantId, appState.getShaleClientId())
				&& java.util.Objects.equals(userId, appState.getUserId());
	}

	static CaseCardModel toCaseCardModel(CaseSummaryRecords.SearchCaseRow row) {
		return toCaseCardModel(row, List.of());
	}
	static CaseCardModel toCaseCardModel(CaseSummaryRecords.SearchCaseRow row, List<com.shale.core.dto.SelectedCaseDateOccurrenceDto> dates) {
		var summary = row.summary();
		return new CaseCardModel(summary.caseId(), summary.caseName(),
				summary.responsibleAttorneyName(), summary.responsibleAttorneyColor(),
				row.nonEngagementLetterSent(), summary.primaryStatusName(), summary.primaryStatusColor(),
				row.practiceAreaColor(), CaseCardFactory.toPresentationDates(dates));
	}

	private static CaseCardModel toCaseCardModel(CaseSummaryRecords.DeletedCaseRow row, List<com.shale.core.dto.SelectedCaseDateOccurrenceDto> dates) {
		var summary = row.summary();
		return new CaseCardModel(
				summary.caseId(),
				summary.caseName(),
				summary.responsibleAttorneyName(),
				summary.responsibleAttorneyColor(),
				row.nonEngagementLetterSent(),
				summary.primaryStatusName(),
				summary.primaryStatusColor(),
				row.practiceAreaColor(), CaseCardFactory.toPresentationDates(dates));
	}

	private void renderContacts(List<ContactRecords.DirectoryContactRow> contacts) {
		if (contactsFlow == null) {
			return;
		}
		List<Node> cards = contacts.stream()
				.map(row ->
				{
					var card = contactCardFactory.create(toContactCardModel(row), ContactCardFactory.Variant.FULL);
					card.setPrefWidth(CONTACT_CARD_WIDTH);
					card.setMaxWidth(CONTACT_CARD_WIDTH);
					return (Node) card;
				})
				.toList();
		contactsFlow.getChildren().setAll(cards);
		updateSectionState(contactsFlow, contactsEmptyLabel, cards.isEmpty());
	}

	static ContactCardModel toContactCardModel(ContactRecords.DirectoryContactRow row) {
		return new ContactCardModel(row.id(), row.displayName(), null, row.email(), row.phone(),
				row.classifications().stream().map(value -> new com.shale.core.service.ContactServicePort.ClassificationPresentation(value.category(),
						value.definitionId(), value.label(), value.color(), value.displayOrder())).toList());
	}

	private void renderOrganizations(List<Organization> organizations) {
		if (organizationsFlow == null) {
			return;
		}
		List<Node> cards = organizations.stream()
				.map(organization ->
				{
					var card = organizationCardFactory.create(organization, OrganizationCardFactory.Variant.FULL);
					card.setPrefWidth(ORGANIZATION_CARD_WIDTH);
					card.setMaxWidth(ORGANIZATION_CARD_WIDTH);
					return (Node) card;
				})
				.toList();
		organizationsFlow.getChildren().setAll(cards);
		updateSectionState(organizationsFlow, organizationsEmptyLabel, cards.isEmpty());
	}

	private void renderUsers(List<UserRecords.DirectoryUserRow> users) {
		if (usersFlow == null) {
			return;
		}
		List<Node> cards = users.stream()
				.map(row ->
				{
					var card = userCardFactory.create(new UserCardModel(
							row.id(),
							row.displayName(),
							row.color(),
							row.initials()), UserCardFactory.Variant.FULL);
					card.setPrefWidth(USER_CARD_WIDTH);
					card.setMaxWidth(USER_CARD_WIDTH);
					return (Node) card;
				})
				.toList();
		usersFlow.getChildren().setAll(cards);
		updateSectionState(usersFlow, usersEmptyLabel, cards.isEmpty());
	}

	private void renderTasks(List<TaskRecords.GlobalSearchTaskRow> tasks, java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> caseDates) {
		if (tasksFlow == null)
			return;
		List<Node> cards = tasks.stream().map(row ->
		{
			var assignedUsers = row.assignedUserId() == null
					? List.<TaskCardFactory.AssignedUserModel>of()
					: List.of(new TaskCardFactory.AssignedUserModel(row.assignedUserId(), row.assignedUserDisplayName(), null));
			String description = "Status: " + safe(row.statusName()) + (safe(row.description()).equals("—") ? "" : "\n" + row.description());
			var card = taskCardFactory.create(new TaskCardFactory.TaskCardModel(
					row.taskId(),
					row.caseId() <= 0 ? null : row.caseId(),
					row.caseName(),
					null,
					null,
					null,
					null,
					null,
					null,
					row.title(),
					description,
					null,
					row.statusName(),
					row.statusColorHex(),
					row.priorityColorHex(),
					row.dueAt(),
					row.completedAt(),
					assignedUsers, CaseCardFactory.toPresentationDates(caseDates.getOrDefault(row.caseId(), List.of()))), TaskCardFactory.Variant.FULL, true);
			card.setPrefWidth(TASK_CARD_WIDTH);
			card.setMaxWidth(TASK_CARD_WIDTH);
			return (Node) card;
		}).toList();
		tasksFlow.getChildren().setAll(cards);
		updateSectionState(tasksFlow, tasksEmptyLabel, cards.isEmpty());
	}

	private void renderCalendarEvents(List<CalendarEventRecords.GlobalSearchCalendarEventRow> events) {
		if (calendarEventsFlow == null)
			return;
		List<Node> cards = events.stream().map(row ->
		{
			CalendarFeedItem item = new CalendarFeedItem(
					"EVENT:" + safe(row.calendarEventId()),
					row.title(),
					row.description(),
					row.startsAt(),
					row.endsAt(),
					false,
					"MANUAL",
					null,
					row.caseId(),
					row.caseName(),
					null,
					row.caseName(),
					null,
					"Event",
					null,
					null,
					null,
					null);
			Node eventCard = calendarEventCardFactory.create(item, java.time.LocalDate.now(), java.time.LocalDateTime.now());
			VBox container = new VBox(4, eventCard);
			container.getStyleClass().add("search-calendar-event-result");
			if (!safe(row.location()).equals("—"))
				container.getChildren().add(new Label("Location: " + row.location()));
			container.setOnMouseClicked(e -> onOpenCalendarEvent.accept(row.calendarEventId() == null ? 0L : row.calendarEventId().longValue()));
			container.setPrefWidth(EVENT_CARD_WIDTH);
			container.setMaxWidth(EVENT_CARD_WIDTH);
			return (Node) container;
		}).toList();
		calendarEventsFlow.getChildren().setAll(cards);
		updateSectionState(calendarEventsFlow, calendarEventsEmptyLabel, cards.isEmpty());
	}

	private static String safe(Object value) {
		String text = value == null ? "" : value.toString().trim();
		return text.isBlank() ? "—" : text;
	}

	private void onRestoreCase(CaseSummaryRecords.DeletedCaseRow row) {
		if (row == null || (management==null && caseDetailService == null)) {
			return;
		}
		if (!canRestoreDeletedCases()) {
			AppDialogs.showError(dialogOwner(), "Restore Case", "Only admin and attorney users can restore cases.");
			return;
		}
		Integer tenantId = appState == null ? null : appState.getShaleClientId();
		if (tenantId == null || tenantId <= 0) {
			AppDialogs.showError(dialogOwner(), "Restore Case", "Restore is unavailable because no tenant is selected.");
			return;
		}
		String caseName = row.summary().caseName() == null || row.summary().caseName().isBlank()
				? "This case"
				: "\"" + row.summary().caseName() + "\"";
		boolean confirmed = AppDialogs.showConfirmation(
				dialogOwner(),
				"Restore Case",
				"Restore this case?",
				caseName + " will return to normal active views.",
				"Restore Case",
				AppDialogs.DialogActionKind.PRIMARY);
		if (!confirmed) {
			return;
		}
		loadGeneration++;
		final int restoreGeneration = loadGeneration;
		final Integer userId = appState == null ? null : appState.getUserId();
		dbExec.submit(() ->
		{
			try {
				boolean restored = management!=null ? management.restore(new com.shale.contracts.CaseManagement.Delete(row.summary().caseId(),row.rowVer())) : caseDetailService.restoreCase(row.summary().caseId(), tenantId, row.rowVer());
				Platform.runLater(() ->
				{ if(directoryDisposed)return;
					if (!isCurrent(restoreGeneration, tenantId, userId))
						return;
					if (!restored) {
						AppDialogs.showError(dialogOwner(), "Restore Case", "Case could not be restored.");
						loadResults();
						return;
					}
					publishDeletedStateUpdate(row.summary().caseId(), 0);
					loadResults();
				});
			} catch (RuntimeException ex) {
				Platform.runLater(() ->
				{ if(directoryDisposed)return;
					if (!isCurrent(restoreGeneration, tenantId, userId))
						return;
					AppDialogs.showError(dialogOwner(), "Restore Case", "Failed to restore case.");
					loadResults();
				});
			}
		});
	}

	private boolean canRestoreDeletedCases() {
		return management!=null ? appState.isAdmin() || appState.isAttorney() : caseDetailService != null && caseDetailService.canRestoreCase();
	}

	private boolean canViewDeletedCasesInSearch() {
		return apiSearch != null ? appState.isAdmin() : caseDetailService != null && caseDetailService.canViewDeletedCasesInSearch();
	}

	private void publishDeletedStateUpdate(long caseId, int deletedValue) {
		if (runtimeBridge == null || appState == null || appState.getShaleClientId() == null || appState.getUserId() == null) {
			return;
		}
		runtimeBridge.publishEntityFieldUpdated("Case", caseId, appState.getShaleClientId(), appState.getUserId(), "deleted", deletedValue);
	}

	private javafx.stage.Window dialogOwner() {
		if (searchSummaryLabel != null && searchSummaryLabel.getScene() != null) {
			return searchSummaryLabel.getScene().getWindow();
		}
		return null;
	}

	private void updateSectionState(FlowPane flowPane, Label emptyLabel, boolean empty) {
		if (flowPane != null) {
			flowPane.setVisible(!empty);
			flowPane.setManaged(!empty);
		}
		if (empty) {
			UiStateLabels.showEmpty(emptyLabel);
		} else {
			UiStateLabels.hide(emptyLabel);
		}
	}

	private void updateLoadingState(boolean loading) {
		if (loading) {
			UiStateLabels.showLoading(searchLoadingLabel);
		} else {
			UiStateLabels.hide(searchLoadingLabel);
		}
	}

	private static void configureFlow(FlowPane flowPane, double hgap, double vgap, double wrapLength) {
		if (flowPane == null) {
			return;
		}
		flowPane.setHgap(hgap);
		flowPane.setVgap(vgap);
		flowPane.setPrefWrapLength(wrapLength);
	}
    private boolean directoryDisposed;

    public void disposeDirectory() {
        if(directoryDisposed) return;
        directoryDisposed=true;
        dbExec.shutdown();
    }
}
