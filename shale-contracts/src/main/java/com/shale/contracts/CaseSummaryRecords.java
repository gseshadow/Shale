package com.shale.contracts;

import java.time.LocalDate;
import java.util.Set;
import java.util.List;
import java.util.Objects;
import com.shale.core.dto.CaseSummaryProjection;
import com.shale.core.dto.CaseStatusReportRowDto;
import com.shale.core.dto.ReportCaseDetailRowDto;
import com.shale.core.dto.SelectedCaseDateOccurrenceDto;

public interface CaseSummaryRecords {
    public enum DeletedState { ACTIVE, DELETED, ALL }

    public enum Order { NAME_ASC, UPDATED_DESC }

    public enum GridOrder {
		INTAKE_NEWEST, INTAKE_OLDEST, STATUTE_SOONEST, STATUTE_LATEST,
		CASE_NAME_ASC, CASE_NAME_DESC, RESPONSIBLE_ATTORNEY_ASC,
		RESPONSIBLE_ATTORNEY_DESC, CASE_STATUS_ASC, CASE_STATUS_DESC
	}

    public enum GridStatusMode { UNRESTRICTED, SELECTED, NO_STATUS }

    public record CaseGridRow(CaseSummaryProjection summary, LocalDate intakeDate,
			LocalDate statuteOfLimitationsDate, LocalDate dateOfIncident, LocalDate tortClaimsNoticeDeadline,
			String practiceAreaColor, Boolean nonEngagementLetterSent, String clientName,
			String opposingPartiesName, String latestCaseUpdate, String description) { }

    public record GridPage(List<CaseGridRow> items, int page, int pageSize, long total) { }

    public record CaseBoardRow(CaseSummaryProjection summary, LocalDate intakeDate,
			LocalDate statuteOfLimitationsDate, LocalDate tortClaimsNoticeDeadline,
			String practiceAreaColor, Boolean nonEngagementLetterSent) { }

    public record SearchCaseRow(CaseSummaryProjection summary, LocalDate intakeDate,
			LocalDate statuteOfLimitationsDate, LocalDate tortClaimsNoticeDeadline,
			String practiceAreaColor, Boolean nonEngagementLetterSent) { }

    public record ServerCaseRow(CaseSummaryProjection summary, LocalDate intakeDate, LocalDate injuryDate,
			LocalDate statuteDate, LocalDate tortDate, String practiceAreaColor, String description,
			Integer callerContactId, String callerName, Integer clientContactId, String clientName,
			Integer opposingCounselContactId, String opposingCounselName) { }

    public record CalendarCaseRow(CaseSummaryProjection summary, Boolean nonEngagementLetterSent) {
		public CalendarCaseRow { Objects.requireNonNull(summary, "summary"); }
	}

    public record DocumentCaseRow(CaseSummaryProjection summary, LocalDate dateOfInjury,
			LocalDate statuteOfLimitations) {
		public DocumentCaseRow { Objects.requireNonNull(summary, "summary"); }
	}

    public record RelatedCaseRow(long relationshipId, int partyRoleId, CaseSummaryProjection summary,
			LocalDate intakeDate, LocalDate statuteOfLimitationsDate, LocalDate tortClaimsNoticeDeadline,
			String practiceAreaColor, Boolean nonEngagementLetterSent, String partyRoleName,
			String side, boolean primary, String notes) {
		public RelatedCaseRow { Objects.requireNonNull(summary, "summary"); }
	}

    public record DeletedCaseRow(CaseSummaryProjection summary, LocalDate intakeDate,
			LocalDate statuteOfLimitationsDate, LocalDate tortClaimsNoticeDeadline,
			String practiceAreaColor, Boolean nonEngagementLetterSent, byte[] rowVer) {
		public DeletedCaseRow {
			Objects.requireNonNull(summary, "summary");
			if (rowVer == null || rowVer.length == 0) throw new IllegalArgumentException("rowVer is required");
			rowVer = rowVer.clone();
		}
		@Override public byte[] rowVer() { return rowVer.clone(); }
	}

    public record ReportCaseRow(CaseSummaryProjection summary, LocalDate intakeDate,
			LocalDate deniedDate, LocalDate closedDate, LocalDate dateOfInjury, String description,
			LocalDate statuteOfLimitations, LocalDate tortNoticeDeadline) {
		public ReportCaseRow { Objects.requireNonNull(summary, "summary"); }

		public ReportCaseDetailRowDto toDetailRow() {
			return new ReportCaseDetailRowDto(Math.toIntExact(summary.caseId()), summary.caseName(), summary.createdAt(),
					intakeDate, deniedDate, closedDate, dateOfInjury, description, statuteOfLimitations,
					tortNoticeDeadline, summary.updatedAt(), summary.responsibleAttorneyName());
		}
	}

    java.util.Map<Long,List<SelectedCaseDateOccurrenceDto>> resolveCardDates(
			java.util.Collection<? extends Number> caseIds,int tenant,int actor);

    List<CaseStatusReportRowDto> listActiveStatusReport(int requestedTenantId, LocalDate startDate,
			LocalDate endDate, List<Integer> selectedStatusIds);

    List<ReportCaseRow> listActiveStatusReportCases(int requestedTenantId, int statusId,
			LocalDate startDate, LocalDate endDate);

    List<RelatedCaseRow> listActiveRelatedToContact(int requestedTenantId, int contactId);

    List<RelatedCaseRow> listActiveRelatedToOrganization(int requestedTenantId, int organizationId);

    DocumentCaseRow findActiveForDocuments(int requestedTenantId, long caseId);

    List<CalendarCaseRow> listActiveForCalendar(int requestedTenantId);

    CalendarCaseRow findActiveForCalendar(int requestedTenantId, long caseId);

    List<SearchCaseRow> searchActiveByName(int requestedTenantId, String query);

    List<DeletedCaseRow> searchDeletedByName(int requestedTenantId, String query);

    GridPage findActiveGridPage(int requestedTenantId, int page, int pageSize, GridOrder order,
			String query, GridStatusMode statusMode, Set<Integer> selectedStatusIds, Long knownTotal);

    long countActiveGrid(int requestedTenantId, String query, GridStatusMode statusMode, Set<Integer> selectedStatusIds);

    List<CaseGridRow> listActiveGridForExport(int requestedTenantId, GridOrder order, String query,
			GridStatusMode statusMode, Set<Integer> selectedStatusIds);

    List<CaseBoardRow> listActiveAssignedBoard(int requestedTenantId, int assignedUserId);

    List<CaseBoardRow> listActiveAssignedBoard(int requestedTenantId, int assignedUserId, int maxRows);

    List<CaseGridRow> listActiveAssignedForUserDetail(int requestedTenantId, int assignedUserId, int limit);
}
