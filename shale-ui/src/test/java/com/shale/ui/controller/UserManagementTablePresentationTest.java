package com.shale.ui.controller;

import com.shale.contracts.*;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.shale.contracts.UserRecords;
import com.shale.ui.component.CommittedChangeTracker;
import com.shale.ui.component.UserCard;
import com.shale.ui.testutil.JavaFxTestSupport;

import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

final class UserManagementTablePresentationTest {
    @Test
    void tableOwnsTheGrowingCenterWhileActionsRemainInAFixedWrappingFooter() {
        JavaFxTestSupport.runAndWait(() -> {
            UserManagementPane pane = pane();
            BorderPane root = assertInstanceOf(BorderPane.class, pane.node());
            TableView<?> table = field(pane, "userManagementTable");
            FlowPane toolbar = field(pane, "actionToolbar");
            // Buttons need their CSS skins before the existing wrapping check can measure them.
            new javafx.scene.Scene(root);
            root.applyCss();

            assertAll(
                    () -> assertSame(table, root.getCenter(), "only the table should own the flexible center"),
                    () -> assertSame(root, table.getParent(), "the table must not be nested in another scroll pane"),
                    () -> assertInstanceOf(VBox.class, toolbar.getParent(),
                            "the selected-user toolbar should have a dedicated fixed footer parent"),
                    () -> assertSame(root.getBottom(), toolbar.getParent()),
                    () -> assertNotSame(table.getParent(), toolbar.getParent()),
                    () -> assertNull(VBox.getVgrow(toolbar), "the toolbar must not consume table height"),
                    () -> assertNotEquals(Priority.ALWAYS, VBox.getVgrow(toolbar)),
                    () -> assertTrue(toolbar.isManaged() && toolbar.isVisible()),
                    () -> assertEquals(6, toolbar.getChildren().size()),
                    () -> assertTrue(toolbar.prefHeight(350) > toolbar.prefHeight(900),
                            "narrow widths should wrap actions into additional rows instead of clipping or scrolling"));
        });
    }

    @Test
    void actionAvailabilityStillTracksSelectionStatusAndCurrentUserProtection() {
        JavaFxTestSupport.runAndWait(() -> {
            UserManagementPane pane = pane();
            TableView<UserManagementPane.UserManagementViewRow> table = field(pane, "userManagementTable");
            Button edit = field(pane, "editUserButton");
            Button deactivate = field(pane, "deactivateUserButton");
            Button reactivate = field(pane, "reactivateUserButton");
            Button reset = field(pane, "resetPasswordButton");
            Button remove = field(pane, "removeUserButton");
            UserManagementPane.UserManagementViewRow active = row(2, "Other", "other@example.test", false, false);
            UserManagementPane.UserManagementViewRow self = row(11, "Current", "current@example.test", true, false);
            UserManagementPane.UserManagementViewRow inactive = inactiveRow(3);
            table.getItems().setAll(active, self, inactive);

            table.getSelectionModel().select(active);
            assertAll(() -> assertFalse(edit.isDisabled()), () -> assertFalse(deactivate.isDisabled()),
                    () -> assertTrue(reactivate.isDisabled()), () -> assertFalse(reset.isDisabled()),
                    () -> assertFalse(remove.isDisabled()));
            table.getSelectionModel().select(self);
            assertAll(() -> assertTrue(deactivate.isDisabled()), () -> assertTrue(remove.isDisabled()));
            table.getSelectionModel().select(inactive);
            assertAll(() -> assertTrue(deactivate.isDisabled()), () -> assertFalse(reactivate.isDisabled()),
                    () -> assertTrue(reset.isDisabled()));
        });
    }
    @Test
    void readableColumnsAreResizableHaveMinimumsAndUseFlexibleConstrainedPolicy() {
        JavaFxTestSupport.runAndWait(() -> {
            UserManagementPane pane = pane();
            TableView<UserManagementPane.UserManagementViewRow> table = field(pane, "userManagementTable");
            List<TableColumn<UserManagementPane.UserManagementViewRow, ?>> columns = List.copyOf(table.getColumns());
            TableColumn<?, ?> name = columns.get(0), email = columns.get(1), initials = columns.get(2),
                    roles = columns.get(3), status = columns.get(4);

            assertSame(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN, table.getColumnResizePolicy(),
                    "the supported flexible policy must fill normal widths without undoing divider drags");
            for (TableColumn<?, ?> column : columns) {
                assertTrue(column.isResizable(), column.getText() + " must allow divider resizing");
                assertTrue(column.getMinWidth() > 0, column.getText() + " must retain a usable minimum");
            }
            assertAll(
                    () -> assertTrue(name.getPrefWidth() > initials.getPrefWidth()),
                    () -> assertTrue(name.getPrefWidth() > status.getPrefWidth()),
                    () -> assertTrue(email.getPrefWidth() > initials.getPrefWidth()),
                    () -> assertTrue(email.getPrefWidth() > status.getPrefWidth()),
                    () -> assertTrue(roles.getPrefWidth() > status.getPrefWidth()),
                    () -> assertEquals(854, columns.stream().mapToDouble(TableColumn::getPrefWidth).sum(), 0.01,
                            "the preferred widths should cleanly consume the normal popup table width"));
        });
    }

    @Test
    void nameCellUsesAFluidMiniCardWithFullNameTooltipAndClearsWhenRecycled() {
        JavaFxTestSupport.runAndWait(() -> {
            var cell = new UserManagementPane.UserNameCell(new com.shale.ui.component.factory.UserCardFactory(null));
            var row = row(2, "Alexandria Very-Long-Surname", "alexandria@example.test", true, true);
            cell.resize(310, 36);
            cell.updateItem(row, false);

            UserCard card = assertInstanceOf(UserCard.class, cell.getGraphic());
            Label name = (Label) card.lookup("#user-card-name-label");
            assertAll(
                    () -> assertEquals(290, card.getPrefWidth(), 0.01, "the card must track the cell's available width"),
                    () -> assertEquals(0, card.getMinWidth()),
                    () -> assertEquals(Double.MAX_VALUE, card.getMaxWidth()),
                    () -> assertEquals(0, name.getMinWidth()),
                    () -> assertEquals(Double.MAX_VALUE, name.getMaxWidth()),
                    () -> assertEquals("Alexandria Very-Long-Surname", name.getText()),
                    () -> assertTrue(name.getStyle().contains("-fx-text-fill:"),
                            "A database-colored name chip must choose a readable foreground."),
                    () -> assertEquals("Alexandria Very-Long-Surname", cell.getTooltip().getText()),
                    () -> assertEquals("Alexandria Very-Long-Surname", name.getTooltip().getText()));

            cell.updateItem(null, true);
            assertAll(() -> assertNull(cell.getGraphic()), () -> assertNull(cell.getText()),
                    () -> assertNull(cell.getTooltip()), () -> assertTrue(cell.getStyle().isEmpty()));
        });
    }

    @Test
    void emailAndRoleCellsExposeFullValuesAndClearRecycledState() {
        JavaFxTestSupport.runAndWait(() -> {
            for (String value : List.of("alexandria.long.login@example.test", "Administrator, Attorney")) {
                var cell = new UserManagementPane.FullValueTextCell();
                cell.updateItem(value, false);
                assertEquals(value, cell.getText());
                assertEquals(value, cell.getTooltip().getText());
                cell.updateItem(null, true);
                assertAll(() -> assertNull(cell.getText()), () -> assertNull(cell.getGraphic()),
                        () -> assertNull(cell.getTooltip()), () -> assertTrue(cell.getStyle().isEmpty()));
            }
        });
    }

    @Test
    void configuredEmailColumnStillSortsByAuthoritativeValue() {
        JavaFxTestSupport.runAndWait(() -> {
            UserManagementPane pane = pane();
            TableView<UserManagementPane.UserManagementViewRow> table = field(pane, "userManagementTable");
            @SuppressWarnings("unchecked")
            TableColumn<UserManagementPane.UserManagementViewRow, String> email =
                    (TableColumn<UserManagementPane.UserManagementViewRow, String>) table.getColumns().get(1);
            table.getItems().setAll(row(1, "Zed", "zed@example.test", false, false),
                    row(2, "Amy", "amy@example.test", true, false));
            email.setSortType(TableColumn.SortType.ASCENDING);
            table.getSortOrder().setAll(email);
            table.sort();
            assertEquals(List.of("amy@example.test", "zed@example.test"),
                    table.getItems().stream().map(UserManagementPane.UserManagementViewRow::email).toList());
        });
    }

    private static UserManagementPane pane() {
        UserRecords dao = NoAccess.port(UserRecords.class);
        return new UserManagementPane(NoAccess.employees(), Runnable::run, new CommittedChangeTracker(), 7, 11);
    }

    private static UserManagementPane.UserManagementViewRow row(int id, String name, String email,
            boolean admin, boolean attorney) {
        return new UserManagementPane.UserManagementViewRow(new UserRecords.UserManagementRow(id, name, "User", name,
                email, "", "#336699", "AU", attorney, admin, false, false, new byte[] { 1 }));
    }

    private static UserManagementPane.UserManagementViewRow inactiveRow(int id) {
        return new UserManagementPane.UserManagementViewRow(new UserRecords.UserManagementRow(id, "Inactive", "User",
                "Inactive User", "inactive@example.test", "", "#336699", "IU", false, false, true, false,
                new byte[] { 1 }));
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return (T) field.get(owner);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
