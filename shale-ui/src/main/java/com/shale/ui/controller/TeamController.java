package com.shale.ui.controller;

import com.shale.contracts.*;

import com.shale.contracts.EmployeeWorkspace;
import com.shale.contracts.UserRecords;
import com.shale.contracts.UserRecords.DirectoryUserRow;
import com.shale.ui.component.ScrollableListRegion;
import com.shale.ui.component.factory.UserCardFactory;
import com.shale.ui.component.factory.UserCardFactory.UserCardModel;
import com.shale.ui.state.AppState;
import com.shale.ui.util.PerfLog;
import com.shale.ui.util.UiStateLabels;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class TeamController {
    private EmployeeWorkspace remote;

	private static final UserCardFactory.Variant TEAM_CARD_VARIANT = UserCardFactory.Variant.TEAM_ACCENTED;
	private static final double TEAM_CARD_WIDTH = 320;
	private static final double TEAM_CARD_HEIGHT = 72;

	@FXML
	private TextField teamSearchField;
	@FXML
	private ScrollableListRegion teamListRegion;
	@FXML
	private FlowPane teamFlow;
	@FXML
	private Label teamEmptyStateLabel;

	private AppState appState;
	private UserRecords userDao;
	private UserCardFactory userCardFactory;
	private List<DirectoryUserRow> loadedUsers = List.of();
	private String emptyStateMessage = "No team members to display yet.";
	private int loadGeneration = 0;
	private long searchRenderGeneration = 0;
	private PauseTransition searchDebounce;

	private final ExecutorService dbExec = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "team-directory-loader");
		t.setDaemon(true);
		return t;
	});

	public void initWorkspace(AppState state,EmployeeWorkspace remote,Consumer<Integer> open) {
        this.remote=java.util.Objects.requireNonNull(remote);
        init(state,null,open);
    }
    public void disposeWorkspace(){ dbExec.shutdownNow(); }
    public void init(AppState appState, UserRecords userDao, Consumer<Integer> onOpenUser) {
		this.appState = appState;
		this.userDao = userDao;
		this.userCardFactory = new UserCardFactory(onOpenUser == null ? id -> {
		} : userId -> {
			System.out.println("[TRACE ASSIGNED_CASES][TeamController.onOpenUser] selectedUserId=" + userId);
			onOpenUser.accept(userId);
		});
	}

	@FXML
	private void initialize() {
		if (teamSearchField != null) {
			searchDebounce = new PauseTransition(Duration.millis(180));
			searchDebounce.setOnFinished(e -> rerender());
			teamSearchField.textProperty().addListener((obs, oldV, newV) -> {
				long filterStartNanos = PerfLog.start();
				long generation = ++searchRenderGeneration;
				PerfLog.log("FILTER", "start", "page=team_list queryLength=" + safe(newV).trim().length() + " generation=" + generation);
				searchDebounce.playFromStart();
				PerfLog.logDone("FILTER", "page=team_list debounceScheduled=true generation=" + generation, filterStartNanos);
			});
		}
		if (teamFlow != null) {
			teamFlow.setHgap(14);
			teamFlow.setVgap(14);
			teamFlow.setPrefWrapLength(1040);
		}

		Platform.runLater(this::loadUsers);
	}

	private void loadUsers() {
		long pageLoadStartNanos = PerfLog.start();
		PerfLog.log("NAV", "start", "page=team_list");
		loadGeneration++;
		final int generationAtSubmit = loadGeneration;

		if (remote==null && userDao == null) {
			loadedUsers = List.of();
			setEmptyStateMessage("Team is unavailable right now.");
			rerender();
			return;
		}

		Integer tenantId = appState == null ? null : appState.getShaleClientId();
		if (tenantId == null || tenantId <= 0) {
			loadedUsers = List.of();
			setEmptyStateMessage("No tenant is selected.");
			rerender();
			return;
		}

		dbExec.submit(() -> {
			try {
				long daoStartNanos = PerfLog.start();
				PerfLog.log("DAO", "start", "method=listUsersForTenant page=team_list organizationId=" + tenantId + " generation=" + generationAtSubmit);
				List<DirectoryUserRow> users = new ArrayList<>(remote!=null?remote.team():userDao.listUsersForTenant(tenantId));
				PerfLog.logDone("DAO", "method=listUsersForTenant page=team_list organizationId=" + tenantId + " rows=" + users.size() + " generation=" + generationAtSubmit, daoStartNanos);
				users.sort(Comparator.comparing((DirectoryUserRow row) -> safe(row.displayName()), String.CASE_INSENSITIVE_ORDER)
						.thenComparingInt(DirectoryUserRow::id));

				Platform.runLater(() -> {
					if (generationAtSubmit != loadGeneration) {
						PerfLog.log("NAV", "stale", "page=team_list generation=" + generationAtSubmit + " activeGeneration=" + loadGeneration);
						return;
					}
					loadedUsers = List.copyOf(users);
					setEmptyStateMessage("No team members to display yet.");
					rerender();
					PerfLog.logDone("NAV", "ready page=team_list rows=" + loadedUsers.size() + " generation=" + generationAtSubmit, pageLoadStartNanos);
				});
			} catch (RuntimeException ex) {
				Platform.runLater(() -> {
					if (generationAtSubmit != loadGeneration) {
						return;
					}
					loadedUsers = List.of();
					setEmptyStateMessage("Unable to load team members.");
					rerender();
				});
			}
		});
	}

	private void rerender() {
		if (teamFlow == null) {
			return;
		}

		long renderStartNanos = PerfLog.start();
		long generation = searchRenderGeneration;
		String query = normalizedQuery();
		PerfLog.log("RENDER", "start", "page=team_list queryLength=" + query.length() + " loadedRows=" + loadedUsers.size() + " generation=" + generation);

		List<DirectoryUserRow> filteredUsers = loadedUsers.stream()
				.filter(Objects::nonNull)
				.filter(this::matchesSearch)
				.toList();

		List<Node> cards = filteredUsers.stream()
				.map(this::buildCard)
				.toList();

		teamFlow.getChildren().setAll(cards);

		boolean empty = cards.isEmpty();
		if (empty && !query.isBlank() && !loadedUsers.isEmpty()) {
			setEmptyStateMessage("No team members match your search.");
		} else if (empty && loadedUsers.isEmpty()) {
			setEmptyStateMessage(emptyStateMessage);
		}
		updateEmptyState(empty);
		PerfLog.logDone("RENDER", "page=team_list filteredRows=" + filteredUsers.size() + " childCount=" + cards.size() + " generation=" + generation, renderStartNanos);
	}

	private Node buildCard(DirectoryUserRow row) {
		String displayName = safe(row.displayName()).isBlank() ? "—" : safe(row.displayName());
		var card = userCardFactory.create(new UserCardModel(
				row.id(),
				displayName,
				row.color(),
				row.initials()), TEAM_CARD_VARIANT);
		card.setMinHeight(TEAM_CARD_HEIGHT);
		card.setPrefHeight(TEAM_CARD_HEIGHT);
		card.setPrefWidth(TEAM_CARD_WIDTH);
		card.setMaxWidth(TEAM_CARD_WIDTH);
		return card;
	}

	private boolean matchesSearch(DirectoryUserRow row) {
		String query = normalizedQuery();
		if (query.isBlank()) {
			return true;
		}

		String displayName = safe(row.displayName()).toLowerCase(Locale.ROOT);
		String email = safe(row.email()).toLowerCase(Locale.ROOT);
		return displayName.contains(query) || email.contains(query);
	}

	private void updateEmptyState(boolean empty) {
		if (teamListRegion != null) {
			teamListRegion.showEmpty(empty);
			return;
		}

		if (empty) {
			UiStateLabels.showEmpty(teamEmptyStateLabel);
		} else {
			UiStateLabels.hide(teamEmptyStateLabel);
		}
	}

	private void setEmptyStateMessage(String message) {
		emptyStateMessage = safe(message);
		if (teamEmptyStateLabel != null) {
			teamEmptyStateLabel.setText(emptyStateMessage);
		}
	}

	private String normalizedQuery() {
		if (teamSearchField == null || teamSearchField.getText() == null) {
			return "";
		}
		return teamSearchField.getText().trim().toLowerCase(Locale.ROOT);
	}

	private static String safe(String value) {
		return value == null ? "" : value;
	}
}
