package com.shale.ui.services;

import com.shale.contracts.*;

import com.shale.core.model.CalendarEvent;
import com.shale.core.model.CalendarEventType;
import com.shale.core.model.CalendarFeedItem;
import com.shale.contracts.CalendarEventRecords;
import com.shale.contracts.CalendarEventTypeRecords;
import com.shale.contracts.CalendarFeedRecords;
import com.shale.contracts.NotificationRecords;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

public final class CalendarService {
    private final com.shale.contracts.CalendarWorkspace remote;

    public CalendarService(com.shale.contracts.CalendarWorkspace remote) {
        this.remote=Objects.requireNonNull(remote);
        this.calendarEventTypeDao=null;
        this.calendarEventDao=null;
        this.calendarFeedDao=null;
        this.calendarAssignmentNotificationService=null;
    }

    private final CalendarEventTypeRecords calendarEventTypeDao;
    private final CalendarEventRecords calendarEventDao;
    private final CalendarFeedRecords calendarFeedDao;
    private final CalendarAssignmentNotificationService calendarAssignmentNotificationService;

    public CalendarService(
            CalendarEventTypeRecords calendarEventTypeDao,
            CalendarEventRecords calendarEventDao,
            CalendarFeedRecords calendarFeedDao,
            NotificationRecords notificationDao,
            UiRuntimeBridge runtimeBridge) {
        this.remote=null;
        this.calendarEventTypeDao = Objects.requireNonNull(calendarEventTypeDao, "calendarEventTypeDao");
        this.calendarEventDao = Objects.requireNonNull(calendarEventDao, "calendarEventDao");
        this.calendarFeedDao = Objects.requireNonNull(calendarFeedDao, "calendarFeedDao");
        this.calendarAssignmentNotificationService = new CalendarAssignmentNotificationService(Objects.requireNonNull(notificationDao, "notificationDao"), Objects.requireNonNull(runtimeBridge, "runtimeBridge"));
    }

    public List<CalendarEventType> listEffectiveEventTypes(int shaleClientId) {
        if(remote!=null) { return remote.types(); }
        return calendarEventTypeDao.listEffectiveEventTypes(shaleClientId).stream()
                .filter(CalendarService::isSelectableManualType)
                .toList();
    }

    public Integer createEvent(CalendarEvent event) {
        if(remote!=null) { return remote.create(event); }
        Integer calendarEventId = calendarEventDao.create(event);
        if (calendarEventId != null && calendarEventId > 0) {
            CalendarEvent persisted = calendarEventDao.getById(calendarEventId, event.shaleClientId());
            calendarAssignmentNotificationService.notifyIfNeeded(null, persisted, event.createdByUserId());
        }
        return calendarEventId;
    }

    public void updateEvent(CalendarEvent event) {
        if(remote!=null) { remote.edit(event); return; }
        CalendarEvent previous = calendarEventDao.getById(event.calendarEventId(), event.shaleClientId());
        calendarEventDao.update(event);
        CalendarEvent current = calendarEventDao.getById(event.calendarEventId(), event.shaleClientId());
        calendarAssignmentNotificationService.notifyIfNeeded(previous, current, event.createdByUserId());
    }

    public List<CalendarEvent> listEventsByDateRange(int shaleClientId, LocalDateTime startsAt, LocalDateTime endsAt) {
        if(remote!=null) { throw new UnsupportedOperationException("Use calendar feed"); }
        return calendarEventDao.listByDateRange(shaleClientId, startsAt, endsAt);
    }

    public List<CalendarFeedItem> listCalendarFeed(int shaleClientId, LocalDateTime startInclusive, LocalDateTime endExclusive) {
        if(remote!=null) { return remote.feed(new com.shale.contracts.CalendarWorkspace.Range(startInclusive,endExclusive,null,null)); }
        return calendarFeedDao.listCalendarFeed(shaleClientId, startInclusive, endExclusive);
    }

    public List<CalendarFeedItem> listCalendarFeedForCase(int shaleClientId, LocalDateTime startInclusive, LocalDateTime endExclusive, int caseId) {
        if(remote!=null) { return remote.feed(new com.shale.contracts.CalendarWorkspace.Range(startInclusive,endExclusive,caseId,null)); }
        return calendarFeedDao.listCalendarFeedForCase(shaleClientId, startInclusive, endExclusive, caseId);
    }

    public List<CalendarFeedItem> listCalendarFeedForUserSchedule(int shaleClientId, LocalDateTime startInclusive, LocalDateTime endExclusive, int viewedUserId) {
        if(remote!=null) { return remote.feed(new com.shale.contracts.CalendarWorkspace.Range(startInclusive,endExclusive,null,viewedUserId)); }
        return calendarFeedDao.listCalendarFeedForUserSchedule(shaleClientId, startInclusive, endExclusive, viewedUserId);
    }

    public CalendarEvent getEventById(int calendarEventId, int shaleClientId) {
        if(remote!=null) { return remote.event(calendarEventId); }
        return calendarEventDao.getById(calendarEventId, shaleClientId);
    }

    public void deleteCalendarEvent(int calendarEventId, int shaleClientId) {
        if(remote!=null) { remote.remove(calendarEventId); return; }
        calendarEventDao.deleteCalendarEvent(calendarEventId, shaleClientId);
    }

    static boolean isSelectableManualType(CalendarEventType type) {
        if (type == null || !type.active()) return false;
        String key = type.systemKey() == null ? "" : type.systemKey().trim().toUpperCase();
        return !key.startsWith("PROJECTED_")
                && !"TASK_DUE_DATE".equals(key)
                && !"TASK_DUE".equals(key)
                && !"CASE_DEADLINE".equals(key)
                && !"STATUTE_OF_LIMITATIONS".equals(key)
                && !"TORT_NOTICE_DEADLINE".equals(key)
                && !"DISCOVERY_DEADLINE".equals(key)
                && !"CASE_DATE".equals(key);
    }
}
