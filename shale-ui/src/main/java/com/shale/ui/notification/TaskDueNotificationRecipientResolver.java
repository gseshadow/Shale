package com.shale.ui.notification;

import com.shale.contracts.*;

import com.shale.contracts.TaskRecords.TaskDueNotificationCandidate;

import java.util.List;

public interface TaskDueNotificationRecipientResolver {
	List<Integer> resolveTaskDueNotificationRecipients(TaskDueNotificationCandidate candidate);
}
