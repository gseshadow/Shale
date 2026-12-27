package com.shale.ui.controller;

import com.shale.contracts.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;

final class SettingsControllerLifecycleTest {

    @Test
    void initializeDoesNotEagerlyLoadAdministrationLists() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/SettingsController.java"));
        String initialize = methodSource(source, "initialize");

        assertFalse(containsCode(initialize, "listCaseDateTypesForAdministration"),
                "Opening Settings must not read any migrated administration list.");
        assertFalse(containsCode(initialize, "listMaterialTypesForAdministration"));
        assertFalse(containsCode(initialize, "listDefinitionsForAdministration"));
        assertFalse(containsCode(initialize, "loadManagedUsersAsync"));
        assertFalse(source.contains("loadAdminSectionsAsync"),
                "A no-op eager-loading compatibility hook must not obscure the lazy Settings contract.");
        assertFalse(source.contains("caseDateTypeCardsContainer"));
        assertFalse(source.contains("materialTypeCardsContainer"));
        assertFalse(source.contains("RequestLookupSelection"));
    }
    @Test
    void settingsSectionHydrationUsesBackgroundExecutorAndStaleResultGuards() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/SettingsController.java"));

        assertTrue(containsCode(source, "Executors.newFixedThreadPool(4"),
                "Independent Settings sections should hydrate on a background executor instead of the JavaFX application thread.");
        assertTrue(containsCode(source, "settingsLoadExecutor.submit"),
                "Settings service/DAO calls should be submitted to the background executor.");
        assertTrue(containsCode(source, "Platform.runLater(() -> {"),
                "User-management UI application must happen on the JavaFX application thread.");
        String users = Files.readString(Path.of("src/main/java/com/shale/ui/controller/UserManagementPane.java"));
        String load = methodSource(users, "loadManagedUsersAsync");
        assertTrue(containsCode(load, "settingsLoadExecutor.execute"),
                "User Management hydration belongs to its background pane executor.");
        assertEquals(2, Pattern.compile("if \\(\\s*disposed\\.get\\(\\)\\s*\\|\\|\\s*generation != userManagementLoadGeneration\\s*\\)\\s*return;")
                .matcher(load).results().count(),
                "Both successful and failed User Management callbacks must reject closed or stale pane loads.");
    }


    @Test
    void lookupManagementSectionsAreAdminOnlyButGeneralSettingsRemainVisible() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/SettingsController.java"));
        String fxml = Files.readString(Path.of("src/main/resources/fxml/settings.fxml"));

        assertTrue(fxml.contains("fx:id=\"caseStatusesRow\""),
                "Case Statuses must be wrapped in a managed section so non-admins do not see an empty gap.");
        assertTrue(fxml.contains("fx:id=\"practiceAreasRow\""),
                "Practice Areas must be wrapped in a managed section so non-admins do not see an empty gap.");
        assertTrue(fxml.contains("fx:id=\"taskAssignedToMeCheck\""));
        assertTrue(fxml.contains("fx:id=\"notificationSettingsStatusLabel\""),
                "General notification settings should remain present for non-admin Settings users.");
        assertTrue(containsCode(source, "ControlAvailability.apply(manageCaseStatusesButton, caseStatusesRow"));
        assertTrue(containsCode(source, "ControlAvailability.apply(managePracticeAreasButton, practiceAreasRow"));
    }

    @Test
    void lookupManagementLoadsAndActionsRequireAdmin() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/SettingsController.java"));

        assertTrue(containsCode(source, "private boolean requireAdminLookupManagement"),
                "Lookup-management controller paths should share an admin authorization guard.");
        assertTrue(containsCode(source, "if (!requireAdminLookupManagement(\"Case Statuses\") || caseService == null)"),
                "The compact Case Status launcher must reject non-admins before opening management.");
        assertTrue(containsCode(source, "if (!requireAdminLookupManagement(\"Practice Areas\") || caseService == null)"),
                "Practice area load/edit paths must reject non-admins before service calls.");
        assertTrue(containsCode(source, "new CaseStatusManagementLauncher(caseService, settingsLoadExecutor)"));
        assertTrue(containsCode(source, "new PracticeAreaManagementLauncher(caseService, settingsLoadExecutor)"));
    }


    @Test
    void addUserFlowIsAdminOnlyAndUsesUserDaoCreateRequestWithoutTenantField() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/UserManagementPane.java"));
        String fxml = Files.readString(Path.of("src/main/resources/fxml/settings.fxml"));
        String addHandler = methodSource(source, "onAddUser");
        String addDialog = methodSource(source, "showAddUserDialog");

        assertFalse(fxml.contains("fx:id=\"userAdministrationSection\""));
        assertTrue(source.contains("\"Add User\""));
        assertTrue(source.contains("tenantId") && source.contains("actorUserId"));
        assertTrue(containsCode(addHandler, "remote.create(request)"));
        assertTrue(containsCode(addDialog, "new UserRecords.UserCreateRequest("));
        assertTrue(Arrays.stream(com.shale.contracts.UserRecords.UserCreateRequest.class.getRecordComponents())
                .noneMatch(component -> component.getName().equalsIgnoreCase("shaleClientId")),
                "The request type itself must make a client-controlled tenant ID impossible.");
        assertTrue(!containsCode(addDialog, "ShaleClientId"),
                "The Add User dialog must not expose or provide a ShaleClientId value.");
        assertTrue(!containsCode(addDialog, "Default Organization"),
                "The Add User form should not expose organization fields until user organization editing is supported in the UI.");
        assertTrue(!containsCode(addDialog, "new Label(\"Organization\")"),
                "The Add User form should not expose raw organization ids.");
    }


    @Test
    void userManagementPopupOwnsListFilterAndActions() throws Exception {
        String source=Files.readString(Path.of("src/main/java/com/shale/ui/controller/UserManagementPane.java"));
        String fxml=Files.readString(Path.of("src/main/resources/fxml/settings.fxml"));
        assertFalse(fxml.contains("userManagementTable"));
        assertTrue(source.contains("showInactiveUsersCheck"));
        assertTrue(source.contains("onDeactivateUser"));assertTrue(source.contains("onReactivateUser"));assertTrue(source.contains("onResetUserPassword"));
        assertTrue(source.contains("settingsLoadExecutor.execute"));
    }

    @Test
    void resetPasswordValidationUsesInlineMessagesWithoutResultConverterExceptions() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/UserManagementPane.java"));
        String method = methodSource(source, "onResetUserPassword");

        assertEquals("Password is required.", UserManagementPane.resetPasswordValidationMessage("", "anything"));
        assertEquals("Confirm password is required.", UserManagementPane.resetPasswordValidationMessage("newPassword1", ""));
        assertEquals("Passwords do not match.", UserManagementPane.resetPasswordValidationMessage("newPassword1", "differentPassword1"));
        assertEquals("", UserManagementPane.resetPasswordValidationMessage("newPassword1", "newPassword1"));
        assertTrue(containsCode(method, "addEventFilter(javafx.event.ActionEvent.ACTION"));
        assertTrue(containsCode(method, "event.consume()"));
        assertTrue(!containsCode(method, "throw new IllegalArgumentException(\"Passwords"),
                "Reset password validation failures should keep the dialog open with inline feedback, not throw from the result converter.");
    }


    @Test
    void settingsAuditButtonUsesImplementedAdminGuardedHandler() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/SettingsController.java"));
        String fxml = Files.readString(Path.of("src/main/resources/fxml/settings.fxml"));
        String method = methodSource(source, "onViewAuditLog");

        assertTrue(fxml.contains("fx:id=\"auditLogRow\""));
        assertTrue(containsCode(source, "bind(auditLogRow, this::onViewAuditLog)"));
        Method handler = SettingsController.class.getDeclaredMethod("onViewAuditLog", ActionEvent.class);
        assertTrue(Modifier.isPrivate(handler.getModifiers()));
        assertEquals(void.class, handler.getReturnType());
        assertTrue(handler.isAnnotationPresent(FXML.class),
                "FXML action handlers declared private must be annotated and accept the JavaFX action event.");
        assertTrue(containsCode(method, "if (!isAdminUser() || onOpenAuditLog == null)"),
                "Settings audit-log navigation must preserve the existing admin permission guard.");
        assertTrue(containsCode(method, "onOpenAuditLog.run();"),
                "Settings audit-log action should route through the SceneManager-supplied navigation callback.");
        assertTrue(containsCode(method, "AppDialogs.showError"),
                "Audit-log navigation failures should be shown as sanitized user-facing errors.");
    }

    @Test
    void tenantSessionAdministrationIsLazyAndAdminGuarded() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/SettingsController.java"));
        String fxml = Files.readString(Path.of("src/main/resources/fxml/settings.fxml"));
        String handler = methodSource(source, "openWorkspaceSessions");
        assertTrue(fxml.contains("fx:id=\"adminSessionsRow\" title=\"Sessions\""));
        assertTrue(containsCode(source, "bind(adminSessionsRow, this::openWorkspaceSessions)"));
        assertTrue(containsCode(source, "setVisibleManaged(adminSessionsRow, hasAdminContext() && runtimeBridge != null)"));
        assertTrue(containsCode(handler, "if (!hasAdminContext() || runtimeBridge == null || disposed || sessionsPane != null) return;"));
        assertTrue(containsCode(handler, "new AdminSessionsPane("));
        assertFalse(methodSource(source, "initialize").contains("AdminSessionsPane"),
                "Opening Settings must not construct or load the sensitive admin session view.");
    }


    private static String methodSource(String source, String methodName) {
        Pattern signaturePattern = Pattern.compile("(?m)^\\s*(?:@FXML\\s*)?(?:private|public|protected|static|final|\\s)+[^{;=]*\\b"
                + Pattern.quote(methodName) + "\\s*\\([^)]*\\)\\s*\\{");
        Matcher matcher = signaturePattern.matcher(source);
        assertTrue(matcher.find(), () -> "Expected SettingsController source to contain method '" + methodName
                + "' before checking its lifecycle behavior markers.");
        int bodyStart = matcher.end() - 1;
        int depth = 0;
        for (int i = bodyStart; i < source.length(); i++) {
            char current = source.charAt(i);
            if (current == '{') {
                depth++;
            } else if (current == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(matcher.start(), i + 1);
                }
            }
        }
        return fail("Expected SettingsController method '" + methodName + "' to have a complete brace-delimited body.");
    }


    private static boolean containsCode(String source, String expected) {
        return source.replaceAll("\\s+", "").contains(expected.replaceAll("\\s+", ""));
    }
}
