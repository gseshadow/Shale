package com.shale.ui.controller;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class TaskCardSharedUsageRegressionTest {
    @Test
    void knownTaskScreensUseSharedTaskCardFactory() throws Exception {
        for (String file : java.util.List.of(
                "src/main/java/com/shale/ui/controller/MyShaleController.java",
                "src/main/java/com/shale/ui/controller/CaseController.java",
                "src/main/java/com/shale/ui/controller/UserController.java",
                "src/main/java/com/shale/ui/controller/SearchController.java",
                "src/main/java/com/shale/ui/controller/CalendarController.java")) {
            String source = Files.readString(Path.of(file));
            assertTrue(source.contains("TaskCardFactory"), file + " should route task cards through the shared factory.");
            assertFalse(source.contains("new TaskCard()"), file + " must not construct standalone task cards.");
            assertFalse(source.contains("setBorderByDueState"), file + " must not duplicate due-date accent rules.");
        }
    }

    @Test
    void overviewAndMyTasksMapTaskDescriptionIntoSharedTaskCardModel() throws Exception {
        String myShale = Files.readString(Path.of("src/main/java/com/shale/ui/controller/MyShaleController.java"));

        assertTrue(myShale.contains("task.description()"),
                "My Shale task-card paths should pass the canonical DTO description into TaskCardModel.");
        assertTrue(myShale.contains("taskCardFactory.create(model, TaskCardFactory.Variant.COMPACT, true)"),
                "Overview compact task cards should still use the shared factory.");
        assertTrue(myShale.contains("taskCardFactory.create(model, TaskCardFactory.Variant.MY_TASKS, true)"),
                "My Tasks cards should still use the shared factory and the same model description.");
    }

    @Test
    void myShaleOverviewUsesSharedCompactVariantWidthWithoutLocalOverrides() throws Exception {
        String myShale = Files.readString(Path.of("src/main/java/com/shale/ui/controller/MyShaleController.java"));
        String taskCard = Files.readString(Path.of("src/main/java/com/shale/ui/component/TaskCard.java"));
        String factory = Files.readString(Path.of("src/main/java/com/shale/ui/component/factory/TaskCardFactory.java"));

        String overviewSection = myShale.substring(
                myShale.indexOf("private Node buildOverviewTaskSection("),
                myShale.indexOf("private Map<TaskLaneKey, List<CaseTaskListItemDto>> groupTasksByLane("));

        assertTrue(overviewSection.contains("taskCardFactory.create(model, TaskCardFactory.Variant.COMPACT, true)"),
                "My Shale Overview should keep using the established shared COMPACT task-card variant.");
        assertTrue(taskCard.contains("private static final double COMPACT_CARD_WIDTH = 280"),
                "The shared COMPACT task-card variant should own the widened fixed card width.");
        assertTrue(taskCard.contains("setMinWidth(COMPACT_CARD_WIDTH)")
                        && taskCard.contains("setPrefWidth(COMPACT_CARD_WIDTH)")
                        && taskCard.contains("setMaxWidth(COMPACT_CARD_WIDTH)"),
                "The COMPACT variant should keep a fixed non-stretching width so FlowPane wrapping remains natural.");
        assertTrue(factory.contains("case COMPACT -> card.applyCompact();"),
                "The factory should continue routing COMPACT to the shared TaskCard implementation.");
        assertFalse(myShale.contains("OVERVIEW_COMPACT_TASK_CARD_WIDTH"),
                "My Shale must not carry an Overview-specific compact task-card width constant.");
        assertFalse(overviewSection.contains("regionCard.setPrefWidth")
                        || overviewSection.contains("regionCard.setMinWidth")
                        || overviewSection.contains("regionCard.setMaxWidth"),
                "My Shale Overview must not override the shared compact task-card width locally.");
        assertFalse(factory.contains("MY_SHALE") || factory.contains("OVERVIEW"),
                "TaskCardFactory must not introduce a My Shale-specific variant or branch.");
    }

    @Test
    void caseTasksAllowPhiDescriptionInAuthenticatedWorkSurface() throws Exception {
        String caseController = Files.readString(Path.of("src/main/java/com/shale/ui/controller/CaseController.java"));

        assertTrue(caseController.contains("caseTaskService.loadTasksForCase("),
                "Case > Tasks should load task DTOs through the case task service.");
        assertTrue(caseController.contains("task.description()"),
                "Case > Tasks should pass the canonical DTO description into TaskCardModel.");
        assertTrue(caseController.contains("factory.create(model, TaskCardFactory.Variant.COMPACT, true)"),
                "Case > Tasks is an authenticated work surface and should explicitly allow task description previews.");
    }

    @Test
    void calendarMiniTaskCardsHydrateDescriptionWithoutHoverQueries() throws Exception {
        String calendarDao = Files.readString(Path.of("../shale-data/src/main/java/com/shale/data/dao/CalendarFeedRecords.java"));
        String calendarController = Files.readString(Path.of("src/main/java/com/shale/ui/controller/CalendarController.java"));
        String taskCard = Files.readString(Path.of("src/main/java/com/shale/ui/component/TaskCard.java"));

        assertTrue(calendarDao.contains("t.Description"));
        assertTrue(calendarDao.contains("rs.getString(\"Description\")"));
        assertTrue(calendarController.contains("row.title(), row.description(), row.createdByDisplayName()"));
        assertFalse(taskCard.contains("TaskRecords"));
        assertFalse(taskCard.contains("Service"));
    }
}
