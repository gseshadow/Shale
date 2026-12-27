package com.shale.ui.controller;

import com.shale.contracts.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javafx.animation.PauseTransition;
import javafx.util.Duration;

import com.shale.contracts.OrganizationRows.DirectoryOrganizationRow;
import com.shale.contracts.OrganizationRows;
import com.shale.ui.component.ScrollableListRegion;
import com.shale.ui.component.ShaleFilterMenu;
import com.shale.ui.component.factory.OrganizationCardFactory;
import com.shale.ui.services.UiRuntimeBridge;
import com.shale.ui.navigation.SceneManager;
import com.shale.ui.services.UiRuntimeBridge.EntityUpdatedEvent;
import com.shale.ui.state.AppState;
import com.shale.ui.util.PerfLog;
import com.shale.ui.util.UiStateLabels;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import com.shale.ui.component.OrganizationCard;
import com.shale.ui.component.dialog.AppDialogs;
import javafx.scene.layout.FlowPane;

public final class OrganizationsController {

	private static final Duration SEARCH_DEBOUNCE = Duration.millis(300);
	private static final OrganizationCardFactory.Variant ORGANIZATION_CARD_VARIANT = OrganizationCardFactory.Variant.FULL;

	@FXML
	private TextField organizationsSearchField;
	@FXML
	private javafx.scene.control.Button addOrganizationButton;
	@FXML
	private ScrollableListRegion organizationsListRegion;
	@FXML
	private FlowPane organizationsFlow;
	@FXML
	private Label organizationsEmptyStateLabel;
	@FXML
	private Label organizationsLoadingStateLabel;
	@FXML private ShaleFilterMenu organizationTypeFilter;
	@FXML private FlowPane selectedFilterChips;
	@FXML private Label activeFilterCount;
	@FXML private Label organizationsResultCount;
	@FXML private Button clearFiltersButton;
	@FXML private ComboBox<String> organizationSort;
	@FXML private Button showRemovedOrganizationsButton;

	private AppState appState;
	private UiRuntimeBridge runtimeBridge;
	private com.shale.contracts.Directory.OrganizationRecords organizationDao;
	private OrganizationCardFactory organizationCardFactory;
	private Consumer<Integer> onOpenOrganization;
	private SceneManager sceneManager;
    private Runnable createRemote;
    public void setCreateRemote(Runnable create) { createRemote = create; }
	private Consumer<EntityUpdatedEvent> liveOrganizationUpdatedHandler;
	private boolean liveSubscribed;

	private int currentPage = 0;
	private final int pageSize = 100;
	private boolean loading = false;
	private boolean hasMore = true;
	private volatile int loadGeneration = 0;
	private volatile String latestRequestedQuery = "";
	private PauseTransition searchDebounce;
	private long pageLoadStartedNanos;
	private final Set<Integer> selectedTypeIds=new LinkedHashSet<>();
	private List<OrganizationRows.OrganizationTypeDefinitionRow> typeOptions=List.of();
	private OrganizationRows.OrganizationSearchCriteria activeCriteria;
	private OrganizationRows.OrganizationLifecycleMode lifecycleMode=OrganizationRows.OrganizationLifecycleMode.ACTIVE_ONLY;
	private boolean restoreInProgress;
	private long totalResults;

	private final List<DirectoryOrganizationRow> loaded = new ArrayList<>();
	private Map<Integer,OrganizationRows.OrganizationCardPresentation> cardPresentations=Map.of();

	private final ExecutorService dbExec = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "organizations-loader");
		t.setDaemon(true);
		return t;
	});

	public void init(AppState appState, UiRuntimeBridge runtimeBridge, com.shale.contracts.Directory.OrganizationRecords organizationDao, Consumer<Integer> onOpenOrganization, SceneManager sceneManager) {
		this.appState = appState;
		this.runtimeBridge = runtimeBridge;
		this.organizationDao = organizationDao;
		this.onOpenOrganization = onOpenOrganization;
		this.sceneManager = sceneManager;
		this.organizationCardFactory = new OrganizationCardFactory(this::openOrganization);
		setVisibleManaged(showRemovedOrganizationsButton,appState!=null&&appState.isAdmin());
		loadTypeOptions();
	}

	private void loadTypeOptions(){
		Integer tenant=appState==null?null:appState.getShaleClientId();if(organizationDao==null||tenant==null||tenant<=0)return;
		dbExec.submit(()->{try{var values=organizationDao.listEffectiveOrganizationTypeDefinitions(tenant);Platform.runLater(()->{ if(directoryDisposed)return;typeOptions=values;rebuildTypeFilter();});}catch(RuntimeException ex){ex.printStackTrace();}});
	}
	private void rebuildTypeFilter(){if(organizationTypeFilter==null)return;organizationTypeFilter.setCaption("Organization Type");organizationTypeFilter.setOptions(typeOptions.stream().map(t->new ShaleFilterMenu.Option(t.organizationTypeId(),t.name(),t.color())).toList(),selectedTypeIds,this::toggleType);renderFilterState();}
	private void toggleType(int id,boolean selected){if(selected)selectedTypeIds.add(id);else selectedTypeIds.remove(id);renderFilterState();loadFirstPage();}
	@FXML private void clearFilters(){selectedTypeIds.clear();rebuildTypeFilter();loadFirstPage();}
	private void renderFilterState(){int count=selectedTypeIds.size();if(activeFilterCount!=null)activeFilterCount.setText(count+" filter"+(count==1?"":"s"));if(clearFiltersButton!=null)clearFiltersButton.setDisable(count==0);if(selectedFilterChips!=null){selectedFilterChips.getChildren().clear();typeOptions.stream().filter(t->selectedTypeIds.contains(t.organizationTypeId())).forEach(t->{Button b=new Button(t.name()+"  ×");b.getStyleClass().add("contact-filter-chip");if(t.color()!=null&&t.color().matches("#[0-9a-fA-F]{6}"))b.setStyle("-fx-border-color: "+t.color()+"; -fx-background-color: "+t.color()+"22;");b.setOnAction(e->{selectedTypeIds.remove(t.organizationTypeId());rebuildTypeFilter();loadFirstPage();});selectedFilterChips.getChildren().add(b);});}}

	@FXML
	private void initialize() {
		if(organizationSort!=null){organizationSort.getItems().setAll("Name A–Z","Name Z–A");organizationSort.getSelectionModel().selectFirst();organizationSort.valueProperty().addListener((o,a,b)->{if(a!=null)loadFirstPage();});com.shale.ui.util.ControlStyles.formControl(organizationSort);}
		if(clearFiltersButton!=null)com.shale.ui.util.ControlStyles.apply(clearFiltersButton,com.shale.ui.util.ControlStyles.Purpose.GHOST,com.shale.ui.util.ControlStyles.Size.SMALL);
		if(addOrganizationButton!=null)com.shale.ui.util.ControlStyles.apply(addOrganizationButton,com.shale.ui.util.ControlStyles.Purpose.PRIMARY);
		if(showRemovedOrganizationsButton!=null){com.shale.ui.util.ControlStyles.apply(showRemovedOrganizationsButton,com.shale.ui.util.ControlStyles.Purpose.SECONDARY,com.shale.ui.util.ControlStyles.Size.SMALL);setVisibleManaged(showRemovedOrganizationsButton,appState!=null&&appState.isAdmin());}
		if(organizationsSearchField!=null)com.shale.ui.util.ControlStyles.formControl(organizationsSearchField);
		if (organizationsSearchField != null) {
			searchDebounce = new PauseTransition(SEARCH_DEBOUNCE);
			searchDebounce.setOnFinished(e -> {
				latestRequestedQuery = normalizedQuery();
				PerfLog.log("organizations.search.debounce", "fired", "queryLength=" + latestRequestedQuery.length() + " nextGeneration=" + (loadGeneration + 1));
				loadFirstPage();
			});
			organizationsSearchField.textProperty().addListener((obs, oldV, newV) -> scheduleSearchReload());
		}
		if (addOrganizationButton != null) {
			addOrganizationButton.setOnAction(e -> onAddOrganization());
		}

		Platform.runLater(() -> { if(directoryDisposed)return;
			if (organizationDao == null) {
				System.out.println("OrganizationsController: organizationDao is null (not injected).");
				updateEmptyState(true);
				return;
			}
			wireInfiniteScroll();
			loadFirstPage();
		});

		if (organizationsFlow != null) {
			organizationsFlow.sceneProperty().addListener((obs, oldScene, newScene) -> {
				if (newScene == null) {
					unsubscribeLiveOrganizationUpdates();
				} else {
					subscribeLiveOrganizationUpdates();
				}
			});
		}

		subscribeLiveOrganizationUpdates();
	}


	private void subscribeLiveOrganizationUpdates() {
        if(directoryDisposed)return;
		if (runtimeBridge == null || liveSubscribed) {
			return;
		}

		liveOrganizationUpdatedHandler = this::handleLiveOrganizationUpdated;
		runtimeBridge.subscribeEntityUpdated(liveOrganizationUpdatedHandler);
		liveSubscribed = true;
	}

	private void unsubscribeLiveOrganizationUpdates() {
		if (!liveSubscribed || runtimeBridge == null || liveOrganizationUpdatedHandler == null) {
			return;
		}

		runtimeBridge.unsubscribeEntityUpdated(liveOrganizationUpdatedHandler);
		liveSubscribed = false;
	}

	private void handleLiveOrganizationUpdated(EntityUpdatedEvent event) {
		if (event == null || event.entityType() == null) {
			return;
		}
		if (!"Organization".equals(event.entityType())) {
			return;
		}

		String mine = runtimeBridge == null ? "" : runtimeBridge.getClientInstanceId();
		if (!mine.isBlank() && mine.equals(event.clientInstanceId())) {
			return;
		}

		Platform.runLater(this::loadFirstPage);
	}

	private void wireInfiniteScroll() {
		if (organizationsListRegion == null) {
			return;
		}
		organizationsListRegion.getScrollPane().vvalueProperty().addListener((obs, oldV, newV) -> {
			if (newV != null && newV.doubleValue() >= 0.95) {
				loadNextPage();
			}
		});
	}

	private void scheduleSearchReload() {
        if(directoryDisposed)return;
		latestRequestedQuery = normalizedQuery();
		if (searchDebounce == null) {
			loadFirstPage();
			return;
		}
		PerfLog.log("organizations.search.debounce", "scheduled", "queryLength=" + latestRequestedQuery.length() + " delayMs=" + Math.round(SEARCH_DEBOUNCE.toMillis()) + " currentGeneration=" + loadGeneration);
		searchDebounce.playFromStart();
	}

	private void loadFirstPage() {
        if(directoryDisposed)return;
		long started = PerfLog.start();
		if (searchDebounce != null) {
			searchDebounce.stop();
		}
		latestRequestedQuery = normalizedQuery();
		loadGeneration++;
		Integer tenant=appState==null?null:appState.getShaleClientId();
		if(tenant!=null&&tenant>0)activeCriteria=new OrganizationRows.OrganizationSearchCriteria(tenant,latestRequestedQuery,List.copyOf(selectedTypeIds),OrganizationRows.DirectorySort.NAME,organizationSort!=null&&organizationSort.getSelectionModel().getSelectedIndex()==1?OrganizationRows.SortDirection.DESC:OrganizationRows.SortDirection.ASC,lifecycleMode,0,pageSize);
		currentPage = 0;
		loading = false;
		hasMore = true;

		loaded.clear();
		totalResults=0;
		if(organizationsResultCount!=null)organizationsResultCount.setText("0 results");
		cardPresentations=Map.of();
		if (organizationsFlow != null) {
			organizationsFlow.getChildren().clear();
		}

		updateEmptyState(false);
		PerfLog.log("organizations.page", "load.start", "generation=" + loadGeneration + " queryLength=" + latestRequestedQuery.length());
		loadNextPage();
		PerfLog.logDone("organizations.page", "phase=reset generation=" + loadGeneration, started);
	}

	private void loadNextPage() {
        if(directoryDisposed)return;
		if (loading || !hasMore) {
			return;
		}
		if (organizationDao == null) {
			return;
		}

		loading = true;
		final int pageToLoad = currentPage;
		final int generationAtSubmit = loadGeneration;
		final String search = normalizedQuery();
		final OrganizationRows.OrganizationSearchCriteria criteria=activeCriteria==null?null:new OrganizationRows.OrganizationSearchCriteria(activeCriteria.shaleClientId(),activeCriteria.searchText(),activeCriteria.organizationTypeIds(),activeCriteria.sortField(),activeCriteria.sortDirection(),activeCriteria.lifecycleMode(),pageToLoad*pageSize,pageSize);
		latestRequestedQuery = search;
		final long queryStarted = PerfLog.start();
		if (pageToLoad == 0) { pageLoadStartedNanos = queryStarted; }
		PerfLog.log("organizations.search", "queued", "generation=" + generationAtSubmit + " page=" + pageToLoad + " pageSize=" + pageSize + " queryLength=" + search.length());
		if (loaded.isEmpty()) {
			updateLoadingState(true);
		} else {
			rerender();
		}

		dbExec.submit(() -> {
			try {
				if (generationAtSubmit != loadGeneration || !search.equals(latestRequestedQuery)) {
					PerfLog.logDone("organizations.search", "phase=skipBeforeDao generation=" + generationAtSubmit + " page=" + pageToLoad + " reason=staleQueued latestGeneration=" + loadGeneration, queryStarted);
					Platform.runLater(() -> { if(directoryDisposed)return;
						if (generationAtSubmit == loadGeneration) {
							loading = false;
						}
					});
					return;
				}
				long daoStarted = PerfLog.start();
				PerfLog.log("organizations.search.dao", "start", "generation=" + generationAtSubmit + " page=" + pageToLoad + " queryLength=" + search.length() + " fullDetailHydration=false");
				OrganizationRows.PagedResult<DirectoryOrganizationRow> page = criteria==null?organizationDao.findDirectoryPage(pageToLoad,pageSize,search):organizationDao.findDirectoryPage(criteria);
				Integer tenantId=appState==null?null:appState.getShaleClientId();
				Map<Integer,OrganizationRows.OrganizationCardPresentation> pagePresentation=tenantId==null?Map.of():organizationDao.findCardPresentations(tenantId,page.items().stream().map(DirectoryOrganizationRow::id).toList());
				PerfLog.logDone("organizations.search.dao", "generation=" + generationAtSubmit + " page=" + pageToLoad + " rows=" + page.items().size() + " total=" + page.total() + " fullDetailHydration=false", daoStarted);

				Platform.runLater(() -> { if(directoryDisposed)return;
					if (generationAtSubmit != loadGeneration || !search.equals(normalizedQuery())) {
						loading = false;
						PerfLog.logDone("organizations.search", "phase=discardAfterDao generation=" + generationAtSubmit + " page=" + pageToLoad + " reason=stale latestGeneration=" + loadGeneration, queryStarted);
						return;
					}

					if(!DirectoryPageGuard.consistent(loaded,totalResults,page.items(),page.total(),
                            pageToLoad,pageSize,row -> row.id())) {
                        loading=false;
                        hasMore=false;
                        updateLoadingState(false);
                        if(pageToLoad>0) {
                            loadFirstPage();
                        } else {
                            updateEmptyState(true);
                            if(organizationsEmptyStateLabel!=null) organizationsEmptyStateLabel.setText("Directory changed. Refresh the search to try again.");
                        }
                        return;
                    }
                    loaded.addAll(page.items());
					totalResults=page.total();
					var merged=new java.util.HashMap<>(cardPresentations);merged.putAll(pagePresentation);cardPresentations=Map.copyOf(merged);
					currentPage++;
					hasMore = loaded.size() < page.total();
					loading = false;

					rerender();
					PerfLog.logDone("organizations.search", "phase=apply generation=" + generationAtSubmit + " page=" + pageToLoad + " loaded=" + loaded.size() + " hasMore=" + hasMore, queryStarted);
					if (pageToLoad == 0) { PerfLog.logDone("organizations.page", "phase=initialLoad generation=" + generationAtSubmit + " rows=" + loaded.size(), pageLoadStartedNanos); }
				});
			} catch (Exception ex) {
				Platform.runLater(() -> { if(directoryDisposed)return;
					if (generationAtSubmit != loadGeneration) {
						return;
					}
					loading = false;
                    if(ex instanceof com.shale.contracts.Directory.Changed && pageToLoad>0) {
                        loadFirstPage();
                        return;
                    }
                    updateEmptyState(loaded.isEmpty());
				});
			}
		});
	}

	private void rerender() {
		long renderStarted = PerfLog.start();
		if (organizationsFlow == null) {
			return;
		}

		List<Node> cards = loaded.stream()
				.map(this::buildCard)
				.toList();

		organizationsFlow.getChildren().setAll(cards);
		if(organizationsResultCount!=null)organizationsResultCount.setText(totalResults+" result"+(totalResults==1?"":"s"));
		updateLoadingState(false);
		updateEmptyState(loaded.isEmpty());
		PerfLog.logDone("organizations.render", "cards=" + cards.size() + " loaded=" + loaded.size() + " loading=" + loading + " fxThread=" + Platform.isFxApplicationThread(), renderStarted);
	}

	private Node buildCard(DirectoryOrganizationRow org) {
		OrganizationCard card=organizationCardFactory.create(new OrganizationCardFactory.OrganizationCardModel(
				org.id(),
				org.name(),
				org.organizationTypeId(),
				org.organizationTypeName(),
				org.phone(),
				org.email(),
				org.website(),
				null,
				null,
				org.city(),
				org.state(),
				null,
				null,
				null,
				null),cardPresentations.get(org.id()), ORGANIZATION_CARD_VARIANT);
		card.setRemoved(org.deleted(),appState!=null&&appState.isAdmin()?()->confirmAndRestore(org):null);
		if(org.deleted())card.applyFull();
		return card;
	}

	@FXML private void toggleRemovedOrganizations(){if(appState==null||!appState.isAdmin())return;lifecycleMode=lifecycleMode==OrganizationRows.OrganizationLifecycleMode.ACTIVE_ONLY?OrganizationRows.OrganizationLifecycleMode.REMOVED_ONLY:OrganizationRows.OrganizationLifecycleMode.ACTIVE_ONLY;showRemovedOrganizationsButton.setText(lifecycleMode==OrganizationRows.OrganizationLifecycleMode.REMOVED_ONLY?"Showing removed":"Show removed");loadFirstPage();}
	private void confirmAndRestore(DirectoryOrganizationRow org){
		if(restoreInProgress||appState==null||!appState.isAdmin()||org==null||!org.deleted()||org.rowVer()==null)return;
		javafx.stage.Window owner=showRemovedOrganizationsButton==null||showRemovedOrganizationsButton.getScene()==null?null:showRemovedOrganizationsButton.getScene().getWindow();
		if(!AppDialogs.showConfirmation(owner,"Restore Organization","Restore “"+org.name()+"”?","The existing Organization, relationships, types, and contact information will become active again.","Restore Organization",AppDialogs.DialogActionKind.PRIMARY))return;
		restoreInProgress=true;dbExec.submit(()->{try{var result=organizationDao.restoreOrganization(new com.shale.core.service.OrganizationServicePort.RestoreOrganizationCommand(appState.getShaleClientId(),appState.getUserId(),org.id(),org.rowVer()));Platform.runLater(()->{ if(directoryDisposed)return;restoreInProgress=false;loadFirstPage();publishOrganizationUpdated(result.organizationId());});}catch(RuntimeException ex){Platform.runLater(()->{ if(directoryDisposed)return;restoreInProgress=false;AppDialogs.showError(owner,"Organization not restored",ex instanceof SecurityException?"You are not authorized to restore Organizations.":"This Organization could not be restored. It may have changed or require administrative data review.");});}});
	}
	private static void setVisibleManaged(Node node,boolean visible){if(node!=null){node.setVisible(visible);node.setManaged(visible);}}

	private void updateEmptyState(boolean empty) {
		if(organizationsEmptyStateLabel!=null)organizationsEmptyStateLabel.setText((!normalizedQuery().isEmpty()||!selectedTypeIds.isEmpty())?"No organizations match the current search or filters.":"No organizations to display yet.");
		if (empty) {
			UiStateLabels.showEmpty(organizationsEmptyStateLabel);
		} else {
			UiStateLabels.hide(organizationsEmptyStateLabel);
		}
		if (organizationsListRegion != null) {
			organizationsListRegion.showEmpty(empty);
		}
	}

	private void updateLoadingState(boolean loadingStateVisible) {
		if (loadingStateVisible) {
			UiStateLabels.showLoading(organizationsLoadingStateLabel);
			UiStateLabels.hide(organizationsEmptyStateLabel);
			if (organizationsListRegion != null) {
				organizationsListRegion.showLoading(true);
			}
		} else {
			if (organizationsListRegion != null) {
				organizationsListRegion.showLoading(false);
			} else {
				UiStateLabels.hide(organizationsLoadingStateLabel);
			}
		}
	}

	private String normalizedQuery() {
		if (organizationsSearchField == null || organizationsSearchField.getText() == null) {
			return "";
		}
		return organizationsSearchField.getText().trim();
	}

	private void onAddOrganization() {
		if (createRemote != null) { createRemote.run(); return; }
        if (sceneManager == null) {
			return;
		}
		sceneManager.showNewOrganizationDialog(this::handleOrganizationCreated);
	}

	private void handleOrganizationCreated(Integer organizationId) {
		if (organizationId == null || organizationId <= 0) {
			return;
		}
		loadFirstPage();
		publishOrganizationUpdated(organizationId);
		openOrganization(organizationId);
	}

	private void publishOrganizationUpdated(Integer organizationId) {
		if (organizationId == null || organizationId <= 0 || appState == null || runtimeBridge == null
				|| appState.getShaleClientId() == null || appState.getUserId() == null) {
			return;
		}

		try {
			runtimeBridge.publishOrganizationUpdated(organizationId, appState.getShaleClientId(), appState.getUserId());
		} catch (Exception ex) {
			System.out.println("OrganizationUpdated publish skipped: " + ex.getMessage());
		}
	}

	private void openOrganization(Integer organizationId) {
		if (organizationId == null) {
			return;
		}
		if (onOpenOrganization != null) {
			PerfLog.log("organizations.detail.open", "requested", "organizationId=" + organizationId);
			onOpenOrganization.accept(organizationId);
		}
	}
    private boolean directoryDisposed;

    public void disposeDirectory() {
        if(directoryDisposed) return;
        directoryDisposed=true;
        unsubscribeLiveOrganizationUpdates();
        if(searchDebounce!=null) searchDebounce.stop();
        dbExec.shutdown();
    }
}
