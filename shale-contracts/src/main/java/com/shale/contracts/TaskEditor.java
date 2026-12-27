package com.shale.contracts;

import com.shale.core.dto.*;
import com.shale.core.model.TaskDueDatePolicy;
import com.shale.contracts.TaskOperations.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record TaskEditor(long caseId, TaskDetailDto detail, String revision,
        List<TaskStatusOptionDto> statuses, List<TaskPriorityOptionDto> priorities,
        List<AssignableUserOption> choices, List<AssignedTaskUserOption> assigned,
        List<TaskActivityItem> history, List<TaskNoteItem> notes, TaskDueDatePolicy policy) {
    public enum Operation { CREATE, SAVE, COMPLETE, REOPEN, DELETE, ASSIGN, REMOVE, NOTE, EDIT_NOTE }
    public record Command(UUID requestId, Operation operation, String revision, String title,
            String description, LocalDateTime dueAt, Integer priorityId, Integer statusId, boolean completed,
            List<Integer> assignees, Integer member, Long noteId, String body) {}
    public record Result(long taskId, TaskEditor editor) {}
}
