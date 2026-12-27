package com.shale.contracts;

import java.time.Instant;
import java.util.List;

public interface NotificationRecords {
    public record NotificationRow(
			long id,
			String category,
			String severity,
			String title,
			String message,
			String entityType,
			Long entityId,
			String actionType,
			String actorDisplayName,
			String entityTitle,
			Long caseId,
			String caseName,
			String caseResponsibleAttorney,
			String caseResponsibleAttorneyColor,
			Boolean caseNonEngagementLetterSent,
			String casePrimaryStatusName,
			String casePrimaryStatusColor,
			String casePracticeAreaColor,
			boolean isRead,
			Instant createdAt,
			String eventKey) {
	}

    public record NotificationPageRow(List<NotificationRow> items,boolean hasMore,long nextScannedId) {
		public NotificationPageRow(List<NotificationRow> items,boolean hasMore){this(items,hasMore,items.isEmpty()?0:items.get(items.size()-1).id());}
	}

    public record NotificationActivationRow(long notificationId,String entityType,long entityId,Long parentCaseId,String actionType) {}

    Long createTaskDueDateNotification(
			int shaleClientId,
			int userId,
			String title,
			String message,
			long entityId,
			int createdByUserId,
			String actionType,
			String severity,
			String eventKey);

    Long createCalendarEventAssignedNotification(
			int shaleClientId,
			int userId,
			String title,
			String message,
			long entityId,
			int createdByUserId,
			String actionType,
			String eventKey);

    Long createMaterialRequestDueNotification(int shaleClientId, int userId, String title,
			String message, long materialRequestId, String eventKey);

    Long createMaterialRequestFollowUpNotification(int shaleClientId,int userId,String title,String message,long materialRequestId,String eventKey);

    int countUnreadNotificationsForUser(int shaleClientId, int userId);

    List<NotificationRow> listUnreadNotificationsForUser(int shaleClientId, int userId);

    void markNotificationsRead(int shaleClientId, int userId, List<Long> notificationIds);

    void markNotificationsDismissed(int shaleClientId, int userId, List<Long> notificationIds);
}
