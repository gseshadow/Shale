package com.shale.ui.services;

import com.shale.data.dao.*;

/** Legacy workspace adapter. HTTP editors do not construct this adapter. */
public final class CaseTaskService extends TaskWorkflow {
    public CaseTaskService(TaskDao tasks, UserDao users, UiRuntimeBridge runtime, NotificationDao notifications) {
        super(tasks, users, runtime::publishEntityUpdated, notifications);
    }
}
