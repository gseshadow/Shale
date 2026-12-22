package com.shale.ui.controller;

import com.shale.ui.testutil.JavaFxTestSupport;
import com.shale.ui.util.AppSectionTabs;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import com.shale.ui.component.HorizontalOverflow;
import com.shale.ui.component.StatusTimeline;
import javafx.scene.paint.Color;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CaseSectionNavigationSelectionTest {
    private static final List<String> ORDER = List.of(
            "Overview", "Details", "Case Updates", "Parties", "Tasks", "Calendar", "Dates", "Requests", "Materials", "Links", "Timeline");

    @Test
    void initialOverviewAndEveryNavigationSelectionStaySynchronized() {
        JavaFxTestSupport.runAndWait(() -> {
            LoadedCase loaded = load(null);
            assertEquals(ORDER, List.copyOf(loaded.tabs().keySet()));
            assertSelectionAndContent(loaded, "Overview");

            for (String section : ORDER) {
                loaded.tabs().get(section).fire(); // Button.fire covers the same action path used by mouse and keyboard activation.
                assertSelectionAndContent(loaded, section);
            }
            loaded.tabs().get("Overview").fire();
            assertSelectionAndContent(loaded, "Overview");
        });
    }

    @Test
    void supportedInitialSectionIsSelectedAndUnavailableOneFallsBackWithoutDuplicateActivation() {
        JavaFxTestSupport.runAndWait(() -> {
            LoadedCase restored = load("REQUESTS");
            assertSelectionAndContent(restored, "Requests");

            LoadedCase unavailable = load("CASE_MATERIALS");
            assertSelectionAndContent(unavailable, "Overview");
            assertEquals(1, selectedCount(unavailable.tabs()));
        });
    }

    @Test
    void initializationUsesTheOrdinarySelectionPathExactlyOnce() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/CaseController.java"));
        String setup = methodBody(source, "private void setupSections()");
        assertEquals(1, occurrences(setup, "onSectionSelected(initialSectionName, false)"),
                "Initial presentation must use the normal selection/content path without a second activation or refresh.");
    }

    @Test
    void caseNavigationUsesSharedStructureAndDeclaredDesignTokens() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/CaseController.java"));
        String fxml = Files.readString(Path.of("src/main/resources/fxml/case.fxml"));
        String css = Files.readString(Path.of("src/main/resources/css/foundation/content-components.css"));
        assertTrue(source.contains("AppSectionTabs.buildTabs("));
        assertTrue(source.contains("AppSectionTabs.setActive("));
        assertTrue(fxml.contains("<HorizontalOverflow fx:id=\"caseSectionNavigation\""));
        assertTrue(fxml.contains("fx:id=\"sectionTabsBar\""));
        assertTrue(fxml.contains("styleClass=\"app-section-tabs-row\""),
                "Case navigation must use the shared semantic tab-row layout.");
        assertTrue(css.matches("(?s).*\\.app-section-tabs-row\\s*\\{[^}]*-fx-padding:\\s*6px 0;.*"),
                "Shared tab rows must retain the declared 6px vertical padding token.");
        assertTrue(css.matches("(?s).*\\.app-section-tab\\s*\\{[^}]*-fx-min-height:\\s*32(?:px)?;.*"),
                "Shared Case tabs must retain the declared 32px minimum-height token.");
        assertFalse(css.contains(".case-section-tab"));
    }

    @Test
    void everyCaseTabRemainsKeyboardActivatableWithinTheSharedScrollHost() {
        JavaFxTestSupport.runAndWait(() -> {
            LoadedCase loaded = load(null);
            HorizontalOverflow scroll = (HorizontalOverflow) field(loaded.controller(), "caseSectionNavigation");
            assertSame(field(loaded.controller(), "sectionTabsBar"), scroll.getContent());
            for (String section : ORDER) {
                Button tab = loaded.tabs().get(section);
                assertTrue(tab.isFocusTraversable(), "Case tabs must remain keyboard reachable");
                tab.fire();
                assertSelectionAndContent(loaded, section);
            }
        });
    }

    @Test void navigationAndCurrentHistorySurviveOverflowAndResize(){
        JavaFxTestSupport.runAndWait(()->{
            for(int width:new int[]{1600,1366,1024,850}){
                var loaded=load(null);
                var c=loaded.controller();
                ((javafx.scene.control.Label)field(c,"caseTitleLabel")).setText("Morgan v. Example Transit");
                var items=new java.util.ArrayList<StatusTimeline.Item>();
                for(String name:List.of("New inquiry","Intake","Conflict review","Engagement","Investigation","Records requested",
                        "Review","Demand","Negotiation","Litigation","Discovery","Expert review","Trial preparation","Mediation")){
                    boolean current=name.equals("Mediation");
                    items.add(new StatusTimeline.Item(name,name,current?"#168462":"#4575B9",
                        current?StatusTimeline.State.CURRENT:StatusTimeline.State.HISTORICAL,name));
                }
                var history=StatusTimeline.overview(items);
                ((javafx.scene.layout.StackPane)field(c,"statusTimelineHost")).getChildren().setAll(history);
                var tabs=(HorizontalOverflow)field(c,"caseSectionNavigation");
                loaded.tabs().get("Materials").fire();
                var ui=new CaseMaterialItemsTabController(null,null,null,null,null,3,1,2,true);
                try{
                    ui.buildView();ui.rows=MaterialInventoryUiTest.inventory();ui.renderItems();
                    ((javafx.scene.layout.StackPane)field(c,"caseMaterialsContentHost")).getChildren().setAll(ui.root);
                    MaterialInventoryUiTest.render(new Scene(loaded.root(),width,width==1600?900:768),"case-"+width);
                    if(width==850){
                        assertTrue(history.overflowing());assertTrue(history.canGoBack());
                        assertTrue(tabs.overflowing());
                        loaded.tabs().get("Timeline").fire();loaded.root().layout();
                        assertTrue(tabs.canGoBack());
                        var back=(Button)tabs.lookupAll(".overflow-chevron").stream()
                            .filter(b->"Scroll left".equals(b.getAccessibleText())).findFirst().orElseThrow();
                        assertTrue(back.isVisible());back.fire();assertTrue(tabs.canGoForward());
                        loaded.root().resize(2400,900);loaded.root().layout();
                        assertFalse(tabs.overflowing());assertFalse(back.isVisible());
                        loaded.root().resize(850,768);loaded.root().layout();assertTrue(tabs.canGoBack());
                    }
                }finally{ui.dispose();}
            }
        });
    }

    private static LoadedCase load(String initialSection) throws Exception {
        FXMLLoader loader = new FXMLLoader(CaseSectionNavigationSelectionTest.class.getResource("/fxml/case.fxml"));
        if (initialSection != null) {
            loader.setControllerFactory(type -> {
                try {
                    Object controller = type.getDeclaredConstructor().newInstance();
                    type.getMethod("setInitialSection", String.class).invoke(controller, initialSection);
                    return controller;
                } catch (ReflectiveOperationException exception) {
                    throw new IllegalStateException(exception);
                }
            });
        }
        Parent root = loader.load();
        CaseController controller = loader.getController();
        @SuppressWarnings("unchecked")
        Map<String, Button> tabs = (Map<String, Button>) field(controller, "sectionTabs");
        return new LoadedCase(root, controller, tabs);
    }

    private static void assertSelectionAndContent(LoadedCase loaded, String expected) throws Exception {
        assertEquals(1, selectedCount(loaded.tabs()));
        for (Map.Entry<String, Button> entry : loaded.tabs().entrySet()) {
            assertEquals(entry.getKey().equals(expected),
                    entry.getValue().getStyleClass().contains(AppSectionTabs.TAB_BUTTON_ACTIVE_STYLE_CLASS), entry.getKey());
        }
        assertEquals(expected, field(loaded.controller(), "activeSectionName"));
        assertTrue(activeRoot(loaded.controller(), expected).isVisible());
        assertTrue(activeRoot(loaded.controller(), expected).isManaged());
    }

    private static Node activeRoot(CaseController controller, String section) throws Exception {
        String fieldName = switch (section) {
            case "Overview" -> "overviewScrollPane";
            case "Details" -> "detailsSectionPane";
            case "Case Updates" -> "caseUpdatesTabPane";
            case "Tasks" -> "tasksTabPane";
            case "Calendar" -> "caseCalendarTabPane";
            case "Dates" -> "caseDatesTabPane";
            case "Materials" -> "caseMaterialsTabPane";
            case "Requests" -> "caseRequestsTabPane";
            case "Links" -> "caseLinksTabPane";
            default -> "genericPane";
        };
        return (Node) field(controller, fieldName);
    }

    private static long selectedCount(Map<String, Button> tabs) {
        return tabs.values().stream()
                .filter(button -> button.getStyleClass().contains(AppSectionTabs.TAB_BUTTON_ACTIVE_STYLE_CLASS)).count();
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int index = open; index < source.length(); index++) {
            if (source.charAt(index) == '{') depth++;
            if (source.charAt(index) == '}' && --depth == 0) return source.substring(open + 1, index);
        }
        throw new AssertionError("Method not found: " + signature);
    }

    private static int occurrences(String source, String value) {
        int count = 0;
        for (int index = 0; (index = source.indexOf(value, index)) >= 0; index += value.length()) count++;
        return count;
    }

    private record LoadedCase(Parent root, CaseController controller, Map<String, Button> tabs) {
    }
}
