package com.shale.contracts;

import com.shale.core.dto.*;
import java.time.LocalDateTime;
import java.util.List;

/** Authenticated case document. No client-supplied identity is accepted by Edit. */
public record CaseProfile(int id, int tenant, int employee, String version, CaseOverviewDto overview,
        Integer intakeId, String intakeName, Boolean nonEngagement, LocalDateTime updatedAt,
        List<CaseTeamMembershipDto> team, List<CasePartyDto> parties, List<CaseStatusHistoryDto> history,
        List<CaseRecords.StatusRow> statuses, List<CaseRecords.PracticeAreaRow> practices,
        CaseOverviewDateConfigurationDto configuration, List<SelectedCaseDateOccurrenceDto> selected,
        List<CaseDateDto> dates, List<CaseDateConfirmationDto> confirmations,
        CaseLinkDto primaryLink, List<CaseUpdateDto> updates, boolean moreUpdates, List<String> oversized, boolean memberOrAdmin, boolean canEditOverview,
        java.util.Map<Integer,String> confirmationRoleNames, java.util.Set<Integer> eligibleConfirmationRoles) {
    public record Confirmation(long date, long requirement, long revision, String dateVersion, String requirementVersion) {}
    public enum Part { DATES, HISTORY, TEAM, PARTIES, STATUSES, PRACTICE_AREAS }
    public record Section(int id, Part part, int offset, List<String> rows, boolean more, String revision) {}
    public record TaskPage(int id, int tenant, int employee, int offset, int total, int incomplete,
            List<TaskOperations.TaskActivityItem> activity, List<CaseTaskListItemDto> tasks,
            List<TaskRecords.TaskAssignedTaskUserRow> assignees, List<SelectedCaseDateOccurrenceDto> cardDates) {}
    public enum Field { NAME, NUMBER, DESCRIPTION, STATUS, PRACTICE }
    public record Edit(String version, Field field, String value, Integer selection) {}
}
