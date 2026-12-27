package com.shale.ui.navigation;

import com.shale.ui.theme.Theme;
import javafx.scene.Parent;
import java.util.function.Consumer;
import com.shale.ui.services.UiUpdateLauncher.UpdateCheckResult;
import com.shale.ui.services.SafeWorkDrainCoordinator;

/** Navigation surface for shared FXML controllers. No application composition or data access. */
public interface SceneManager {
    void showLogin();
    void logout();
    Theme loadAppearanceForAuthenticatedUser();
    boolean applyAppearanceBeforeMain(Theme theme, int expectedUserId, int expectedTenantId);
    void showMain();
    void onUpdateCheckCompleted(UpdateCheckResult result);
    void onUpdaterLaunchSucceeded();
    boolean canGoBack();
    void goBack();
    void openMyShaleView();
    void openTasksView();
    void openCasesListView();
    void openContactsListView();
    void openOrganizationsListView();
    void openTeamListView();
    void openCalendarView();
    void openReportsView();
    void openCalendarEventFromNotification(long calendarEventId);
    void openSettingsView();
    void openSearchView(String query);
    void openCaseProfile(Integer caseId, String sectionKey);
    void openCaseDates(Integer caseId, Long caseDateId);
    void openOrganizationProfile(Integer organizationId);
    void openUserProfile(Integer userId);
    void openContactProfile(Integer contactId);
    Parent createCasesView();
    Parent createCasesView(Consumer<Integer> onOpenCase);
    Parent createOrganizationsView(Consumer<Integer> onOpenOrganization);
    Parent createContactsView(Consumer<Integer> onOpenContact);
    Parent createTeamView(Consumer<Integer> onOpenUser);
    Parent createReportsView();
    Parent createCalendarView();
    Parent createSettingsView();
    void showAuditLogViewer();
    Parent createSearchView(String query,
			Consumer<Integer> onOpenCase,
			Consumer<Integer> onOpenContact,
			Consumer<Integer> onOpenOrganization,
			Consumer<Integer> onOpenUser);
    com.shale.ui.component.UniversalSearchPopup createUniversalSearchPopup(javafx.scene.control.TextField field);
    Parent createUserView(int userId);
    Parent createContactView(int contactId, Consumer<Integer> onOpenCase, Runnable onContactDeleted);
    Parent createContactView(int contactId, Consumer<Integer> onOpenCase);
    Parent createContactView(int contactId);
    Parent createOrganizationView(int organizationId, Consumer<Integer> onOpenCase, Runnable onOrganizationDeleted);
    Parent createMyShaleView(Consumer<Integer> onOpenCase, Consumer<Integer> onOpenUser);
    Parent createTasksView(Consumer<Integer> onOpenCase, Consumer<Integer> onOpenUser);
    Parent createCaseView(int caseId, String sectionKey, Consumer<Integer> onOpenOrganization, Runnable onCaseDeleted);
    Parent createCaseView(int caseId, Consumer<Integer> onOpenOrganization, Runnable onCaseDeleted);
    Parent createCaseView(int caseId, Consumer<Integer> onOpenOrganization);
    void showNewOrganizationDialog(Consumer<Integer> onOrganizationCreated);
    void showNewIntakeDialog(Consumer<Integer> onCaseCreated);
    SafeWorkDrainCoordinator.Registration beginNewWork(String workflow);
    void openTaskProfile(Long taskId);
    void openTaskProfile(Long taskId, Runnable onTaskChanged);
    void showError(String message);
    void shutdown();
}
