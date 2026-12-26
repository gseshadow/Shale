package com.shale.data.dao;

import com.shale.core.dto.*;
import java.time.LocalDateTime;
import java.util.List;

/** Authenticated case document. No client-supplied identity is accepted by Edit. */
public record CaseProfile(int id, int tenant, int employee, String version, CaseOverviewDto overview,
        Integer intakeId, String intakeName, Boolean nonEngagement, LocalDateTime updatedAt,
        List<CaseTeamMembershipDto> team, List<CasePartyDto> parties, List<CaseStatusHistoryDto> history,
        List<CaseDao.StatusRow> statuses, List<CaseDao.PracticeAreaRow> practices,
        CaseOverviewDateConfigurationDto configuration, List<SelectedCaseDateOccurrenceDto> selected,
        List<CaseDateDto> dates, List<CaseDateConfirmationDto> confirmations,
        CaseLinkDto primaryLink, List<CaseUpdateDto> updates, boolean moreUpdates, List<String> oversized, boolean memberOrAdmin) {
    public record TaskPage(int id, int tenant, int employee, int offset, int total, int incomplete,
            List<TaskWorkflow.TaskActivityItem> activity, List<CaseTaskListItemDto> tasks,
            List<TaskDao.TaskAssignedTaskUserRow> assignees, List<SelectedCaseDateOccurrenceDto> cardDates) {}
    public enum Field { NAME, NUMBER, DESCRIPTION, STATUS, PRACTICE }
    public record Edit(String version, Field field, String value, Integer selection) {}
}
