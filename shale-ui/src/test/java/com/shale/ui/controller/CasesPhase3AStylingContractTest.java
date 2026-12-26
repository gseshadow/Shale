package com.shale.ui.controller;

import com.shale.ui.component.CaseCard;
import com.shale.ui.component.factory.CaseCardFactory;
import com.shale.ui.testutil.JavaFxTestSupport;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CasesPhase3AStylingContractTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path JAVA = Path.of("src/main/java");

    @Test
    void casesListReusesAuthoritativeCardFactoryAndPreservesModesAndHandlers() throws Exception {
        String controller = read(JAVA.resolve("com/shale/ui/controller/CasesController.java"));
        String fxml = read(RESOURCES.resolve("fxml/cases.fxml"));

        assertTrue(controller.contains("caseCardFactory.create(new CaseCardModel("),
                "Cases must keep rendering through the authoritative CaseCardFactory.");
        assertTrue(controller.contains("initializeViewToggle()"));
        assertTrue(controller.contains("initializeGridRowActions()"));
        assertTrue(controller.contains("initializeStatusFilter()"));
        assertTrue(controller.contains("initializeExportMenu()"));
        for (String id : new String[] {"cardsViewToggle", "gridViewToggle", "casesSearchField",
                "statusFilterMenuButton", "casesSortChoice", "columnMenuButton", "exportMenuButton"}) {
            assertTrue(fxml.contains("fx:id=\"" + id + "\""), id + " handler endpoint must remain present");
        }
    }

    @Test
    void casesPaintAndControlGeometryHaveCentralOwners() throws Exception {
        String fxml = read(RESOURCES.resolve("fxml/cases.fxml"));
        String controller = read(JAVA.resolve("com/shale/ui/controller/CasesController.java"));
        String cards = read(RESOURCES.resolve("css/foundation/cards.css"));
        String toolbars = read(RESOURCES.resolve("css/foundation/toolbars.css"));

        assertFalse(fxml.matches("(?s).*#[0-9a-fA-F]{3,8}.*"), "Cases FXML must not own theme paint.");
        assertFalse(controller.matches("(?s).*#[0-9a-fA-F]{3,8}.*"), "Cases controller must not own theme paint.");
        assertTrue(cards.contains(".case-card-tinted"));
        assertTrue(cards.contains("-shale-case-wash"));
        assertTrue(cards.contains("linear-gradient(to right"));
        assertTrue(cards.contains("-shale-color-card-surface"),
                "The data-driven wash must blend toward the canonical theme card surface.");
        assertTrue(cards.contains(".case-card-tinted:hover"));
        assertTrue(cards.contains(".case-card-tinted:pressed"));
        assertTrue(cards.contains(".case-card-tinted:focused"));
        assertTrue(cards.contains(".case-card-tinted.shale-card-selected"));
        assertTrue(cards.contains(".case-card-tinted.case-card-closed"));
        assertTrue(cards.contains("-shale-case-muted-wash"));
        assertTrue(cards.contains(".case-card-tinted.case-card-denied"));
        assertTrue(cards.contains(".case-card-tinted.case-card-non-engagement"));
        assertTrue(cards.contains(".case-card__deadline-warning"));
        assertTrue(cards.contains(".case-card__deadline-urgent"));
        assertTrue(toolbars.contains(".shale-segmented-control"));
        assertTrue(toolbars.contains(".cases-toolbar-controls"));
        assertFalse(toolbars.substring(toolbars.indexOf(".shale-segmented-control")).matches(
                "(?s).*rgba\\([^)]*\\).*"), "Segmented controls must use theme tokens, not local paint.");
    }

    @Test
    void factoryProducesDataDrivenTintWhileKeepingDatabaseIndicatorsAndSemanticStates() {
        JavaFxTestSupport.runAndWait(() -> {
            var factory = new CaseCardFactory(id -> { });
            var model = new CaseCardFactory.CaseCardModel(17, "Long Case Name", "Attorney", "#228855", true,
                    "Denied", "#AA3344", "#3366AA", List.of(
                    new CaseCardFactory.PresentationDate("SYSTEM:statute_of_limitations", "statute_of_limitations", "SOL", LocalDate.now().plusDays(10), false),
                    new CaseCardFactory.PresentationDate("SYSTEM:tort_notice_deadline", "tort_notice_deadline", "TCN", LocalDate.now().plusDays(90), false)));
            CaseCard card = assertInstanceOf(CaseCard.class,
                    factory.create(model, CaseCardFactory.Variant.COMPACT));

            assertTrue(card.getStyleClass().contains("case-card-tinted"));
            assertTrue(card.getStyleClass().contains("case-card-denied"));
            assertTrue(card.getStyleClass().contains("case-card-non-engagement"));
            assertTrue(card.lookupAll(".shale-status-pill").stream()
                    .anyMatch(node -> node.getStyle().contains("#AA3344")),
                    "The status indicator must retain its authoritative database color.");
            assertTrue(card.lookupAll(".case-card__practice-area-bar").stream()
                    .anyMatch(node -> node.getStyle().contains("#3366AA")),
                    "The compact accent must retain its authoritative database color.");
            assertTrue(card.getStyle().contains("-shale-case-accent: #AA3344"),
                    "The authoritative current Case Status color must feed the shared card composition.");
            assertTrue(card.getStyle().contains("rgba(170,51,68,0.28)"),
                    "The ordinary card wash must retain a visible, restrained amount of identity color.");
            assertTrue(card.lookupAll(".case-card__deadline-urgent").size() == 1,
                    "An urgent deadline must have a labelled semantic state in addition to color.");
            assertTrue(card.lookupAll(".case-card__deadline-warning").size() == 1,
                    "A warning deadline must have a labelled semantic state in addition to color.");
        });
    }

    @Test
    void invalidOrAbsentStatusColorsUseTheNeutralIdentityFallback() {
        JavaFxTestSupport.runAndWait(() -> {
            var factory = new CaseCardFactory(id -> { });
            for (String invalid : new String[] {"", "not-a-color"}) {
                var model = new CaseCardFactory.CaseCardModel(18, "Fallback Case", "", "", false,
                        "Open", invalid, "#228855", List.of());
                CaseCard card = assertInstanceOf(CaseCard.class,
                        factory.create(model, CaseCardFactory.Variant.COMPACT));

                assertTrue(card.getStyle().contains("-shale-case-accent: #F1F5F9"),
                        "Missing and invalid Case Status colors must use the neutral fallback.");
                assertTrue(card.getStyle().contains("rgba(241,245,249,0.28)"),
                        "The fallback must still produce a pleasant, visible card-wide wash.");
            }
        });
    }

    private static String read(Path path) throws Exception {
        return Files.readString(path);
    }
}
