package com.shale.contracts;

import java.time.LocalDateTime;
import java.util.List;
import com.shale.core.dto.CaseTaskListItemDto;
import com.shale.core.dto.TaskDetailDto;
import com.shale.core.dto.TaskPriorityOptionDto;
import com.shale.core.dto.TaskStatusOptionDto;
import com.shale.core.model.TaskDueDatePolicy;

public interface TaskOperations {
    @FunctionalInterface
    public interface Publisher {
        void publishEntityUpdated(String type, long id, int tenant, int actor, String patch);
    }

    public enum MyTasksSortOption {
        DEFAULT,
        DUE_DATE_ASC,
        DUE_DATE_DESC
    }

    public enum CaseTasksSortOption {
        DEFAULT,
        DUE_DATE_ASC,
        DUE_DATE_DESC,
        PRIORITY_ASC,
        PRIORITY_DESC
    }

    public record CreateTaskRequest(
            int shaleClientId,
            long caseId,
            String title,
            String description,
            java.time.LocalDateTime dueAt,
            Integer priorityId,
            List<Integer> assignedUserIds,
            int createdByUserId) {
    }

    public record AssignableUserOption(
            int id,
            String displayName,
            String color) {
    }

    public record AssignedTaskUserOption(
            int userId,
            String displayName,
            String color) {
    }

    public record TaskAssignedUsersByTask(
            long taskId,
            int userId,
            String displayName,
            String color) {
    }

    public record UpdateTaskRequest(
            long taskId,
            int shaleClientId,
            String title,
            String description,
            java.time.LocalDateTime dueAt,
            Integer statusId,
            Integer priorityId,
            boolean completed,
            int changedByUserId) {
    }

    public record TaskActivityItem(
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
            LocalDateTime occurredAt) {
    }

    public record TaskNoteItem(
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

    List<CaseTaskListItemDto> loadTasksForCase(long caseId, int shaleClientId);

    List<CaseTaskListItemDto> loadTasksForCase(long caseId, int shaleClientId, CaseTasksSortOption sortOption);

    List<CaseTaskListItemDto> loadMyTasks(int shaleClientId, int currentUserId, MyTasksSortOption sortOption);

    List<CaseTaskListItemDto> loadMyTasks(
            int shaleClientId,
            int currentUserId,
            MyTasksSortOption sortOption,
            boolean includeCompleted);

    List<CaseTaskListItemDto> loadTasksCreatedByUser(
            int shaleClientId,
            int currentUserId,
            MyTasksSortOption sortOption,
            boolean includeCompleted);

    TaskDetailDto loadTaskDetail(long taskId, int shaleClientId);

    List<AssignedTaskUserOption> loadAssignedUsersForTask(long taskId, int shaleClientId);

    List<TaskAssignedUsersByTask> loadAssignedUsersForTasks(List<Long> taskIds, int shaleClientId);

    List<TaskActivityItem> loadTaskActivity(long taskId, int shaleClientId);

    List<TaskActivityItem> loadCaseTaskActivity(int caseId, int shaleClientId);

    List<TaskActivityItem> loadCaseTaskActivity(int caseId, int shaleClientId, int limit);

    List<TaskNoteItem> loadTaskNotes(long taskId, int shaleClientId);

    void addTaskNote(long taskId, int shaleClientId, int userId, String body);

    boolean updateTaskNote(long taskUpdateId, int shaleClientId, int userId, String body);

    long createTask(CreateTaskRequest request);

    List<TaskPriorityOptionDto> loadActivePriorities(int shaleClientId);

    List<TaskStatusOptionDto> loadActiveTaskStatuses(int shaleClientId);

    TaskDueDatePolicy resolveTaskDueDatePolicy(int shaleClientId);

    void completeTask(long taskId, int shaleClientId);

    void uncompleteTask(long taskId, int shaleClientId);

    void deleteTask(long taskId, int shaleClientId);

    void completeTask(long taskId, int shaleClientId, Integer actorUserId);

    void uncompleteTask(long taskId, int shaleClientId, Integer actorUserId);

    void deleteTask(long taskId, int shaleClientId, Integer actorUserId);

    void updateTask(UpdateTaskRequest request);

    List<AssignableUserOption> loadAssignableUsersForTask(long taskId, int shaleClientId);

    void addTaskAssignment(long taskId, int shaleClientId, int userId, int assignedByUserId);

    void removeTaskAssignment(long taskId, int shaleClientId, int userId);

    void removeTaskAssignment(long taskId, int shaleClientId, int userId, Integer actorUserId);

    List<AssignableUserOption> loadAssignableUsers(int shaleClientId);
}
