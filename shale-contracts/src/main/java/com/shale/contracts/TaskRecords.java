package com.shale.contracts;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

public interface TaskRecords {
    public static final class TaskTimelineEventTypes {
        public static final String TASK_CREATED = "TASK_CREATED";
        public static final String TASK_COMPLETED = "TASK_COMPLETED";
        public static final String TASK_REOPENED = "TASK_REOPENED";
        public static final String TASK_TITLE_CHANGED = "TASK_TITLE_CHANGED";
        public static final String TASK_DESCRIPTION_CHANGED = "TASK_DESCRIPTION_CHANGED";
        public static final String TASK_DUE_DATE_CHANGED = "TASK_DUE_DATE_CHANGED";
        public static final String TASK_PRIORITY_CHANGED = "TASK_PRIORITY_CHANGED";
        public static final String TASK_STATUS_CHANGED = "TASK_STATUS_CHANGED";
        public static final String TASK_ASSIGNMENT_ADDED = "TASK_ASSIGNMENT_ADDED";
        public static final String TASK_ASSIGNMENT_REMOVED = "TASK_ASSIGNMENT_REMOVED";
        public static final String TASK_DELETED = "TASK_DELETED";

        public static final Set<String> ALLOWED = Set.of(
                TASK_CREATED,
                TASK_COMPLETED,
                TASK_REOPENED,
                TASK_TITLE_CHANGED,
                TASK_DESCRIPTION_CHANGED,
                TASK_DUE_DATE_CHANGED,
                TASK_PRIORITY_CHANGED,
                TASK_STATUS_CHANGED,
                TASK_ASSIGNMENT_ADDED,
                TASK_ASSIGNMENT_REMOVED,
                TASK_DELETED
        );

        private TaskTimelineEventTypes() {
        }
    }

    public enum MyTaskSort {
        DEFAULT,
        DUE_DATE_ASC,
        DUE_DATE_DESC
    }

    public enum CaseTaskSort {
        DEFAULT,
        DUE_DATE_ASC,
        DUE_DATE_DESC,
        PRIORITY_ASC,
        PRIORITY_DESC
    }

    public record TaskAssignedUserRow(int userId, String displayName, String color) {
    }

    public record TaskAssignedTaskUserRow(long taskId, int userId, String displayName, String color) {
    }

    public record AssignedUserTaskRow(
            long taskId,
            int shaleClientId,
            long caseId,
            String caseName,
            String caseResponsibleAttorney,
            String caseResponsibleAttorneyColor,
            Boolean caseNonEngagementLetterSent,
            String title,
            String description,
            String taskStatusName,
            String taskStatusColorHex,
            String priorityColorHex,
            String priorityName,
            Integer prioritySortOrder,
            LocalDateTime dueAt,
            LocalDateTime completedAt,
            Integer assignedUserId,
            String assignedUserDisplayName,
            String assignedUserColor,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record TaskAssignableUserRow(int id, String displayName, String color) {
    }

    public record GlobalSearchTaskRow(
            long taskId,
            int shaleClientId,
            long caseId,
            String caseName,
            String title,
            String description,
            String statusName,
            String statusColorHex,
            String priorityColorHex,
            LocalDateTime dueAt,
            LocalDateTime completedAt,
            Integer assignedUserId,
            String assignedUserDisplayName) {
    }

    public record TaskTimelineEventRow(
            long id,
            long taskId,
            int caseId,
            int shaleClientId,
            String taskTitle,
            String eventType,
            Integer actorUserId,
            String actorDisplayName,
            String title,
            String body,
            LocalDateTime occurredAt,
            boolean isDeleted) {
    }

    public record TaskUpdateRow(
            long id,
            long taskId,
            int caseId,
            int shaleClientId,
            int userId,
            String userDisplayName,
            String userColor,
            String body,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            boolean isDeleted) {
    }

    public record TaskDueNotificationCandidate(
            long taskId,
            int shaleClientId,
            long caseId,
            String caseName,
            String title,
            LocalDateTime dueAt,
            LocalDateTime completedAt,
            boolean deleted,
            Integer assignedUserId) {
    }

    List<AssignedUserTaskRow> listActiveTasksForAssigneeInTenant(int shaleClientId, int assignedUserId);

    List<GlobalSearchTaskRow> searchTasks(int shaleClientId, String query);

    List<TaskDueNotificationCandidate> listDueNotificationCandidates(int shaleClientId);
}
