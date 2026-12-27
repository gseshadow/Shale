package com.shale.contracts;

import java.util.*;

import com.shale.core.validation.PhoneUnavailableReason;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import com.shale.core.dto.CasePartyDto;
import com.shale.core.dto.CaseDetailDto;
import com.shale.core.dto.CaseTimelineEventDto;
import com.shale.core.dto.CaseUpdateDto;
import com.shale.core.dto.CaseStatusDto;
import com.shale.core.dto.CaseStatusHistoryDto;
import com.shale.core.dto.RecentCaseUpdateActivityDto;

public interface CaseRecords {
    public static final class CaseTimelineEventTypes {
		public static final String CASE_CREATED = "CASE_CREATED";
		public static final String STATUS_CHANGED = "STATUS_CHANGED";
		public static final String RESPONSIBLE_ATTORNEY_CHANGED = "RESPONSIBLE_ATTORNEY_CHANGED";
		public static final String TEAM_CHANGED = "TEAM_CHANGED";
		public static final String CLIENT_CHANGED = "CLIENT_CHANGED";
		public static final String CALLER_CHANGED = "CALLER_CHANGED";
		public static final String OPPOSING_COUNSEL_CHANGED = "OPPOSING_COUNSEL_CHANGED";
		public static final String INCIDENT_DATE_CHANGED = "INCIDENT_DATE_CHANGED";
		public static final String SOL_DATE_CHANGED = "SOL_DATE_CHANGED";
		public static final String CASE_NAME_CHANGED = "CASE_NAME_CHANGED";
		public static final String CASE_NUMBER_CHANGED = "CASE_NUMBER_CHANGED";
		public static final String OFFICE_CASE_CODE_CHANGED = "OFFICE_CASE_CODE_CHANGED";
		public static final String DESCRIPTION_CHANGED = "DESCRIPTION_CHANGED";
		public static final String SUMMARY_UPDATED = "SUMMARY_UPDATED";
		public static final String ACCEPTED_DETAIL_UPDATED = "ACCEPTED_DETAIL_UPDATED";
		public static final String DENIED_DETAIL_UPDATED = "DENIED_DETAIL_UPDATED";
		public static final String PRACTICE_AREA_CHANGED = "PRACTICE_AREA_CHANGED";
		public static final String USER_NOTE_ADDED = "USER_NOTE_ADDED";
		public static final String INTAKE_DATE_CHANGED = "INTAKE_DATE_CHANGED";
		public static final String INTAKE_TIME_CHANGED = "INTAKE_TIME_CHANGED";
		public static final String ACCEPTED_DATE_CHANGED = "ACCEPTED_DATE_CHANGED";
		public static final String CLOSED_DATE_CHANGED = "CLOSED_DATE_CHANGED";
		public static final String DENIED_DATE_CHANGED = "DENIED_DATE_CHANGED";
		public static final String MEDICAL_MALPRACTICE_DATE_CHANGED = "MEDICAL_MALPRACTICE_DATE_CHANGED";
		public static final String MEDICAL_MALPRACTICE_DISCOVERY_DATE_CHANGED = "MEDICAL_MALPRACTICE_DISCOVERY_DATE_CHANGED";
		public static final String INJURY_DATE_CHANGED = "INJURY_DATE_CHANGED";
		public static final String STATUTE_OF_LIMITATIONS_CHANGED = "STATUTE_OF_LIMITATIONS_CHANGED";
		public static final String TORT_NOTICE_DEADLINE_CHANGED = "TORT_NOTICE_DEADLINE_CHANGED";
		public static final String DISCOVERY_DEADLINE_CHANGED = "DISCOVERY_DEADLINE_CHANGED";
		public static final String FEE_AGREEMENT_DATE_CHANGED = "FEE_AGREEMENT_DATE_CHANGED";
		public static final String ESTATE_CASE_CHANGED = "ESTATE_CASE_CHANGED";
		public static final String MEDICAL_RECORDS_REQUESTED_CHANGED = "MEDICAL_RECORDS_REQUESTED_CHANGED";
		public static final String FEE_AGREEMENT_SIGNED_CHANGED = "FEE_AGREEMENT_SIGNED_CHANGED";
		public static final String ACCEPTED_CHRONOLOGY_CHANGED = "ACCEPTED_CHRONOLOGY_CHANGED";
		public static final String CONSULTANT_EXPERT_SEARCH_CHANGED = "CONSULTANT_EXPERT_SEARCH_CHANGED";
		public static final String TESTIFYING_EXPERT_SEARCH_CHANGED = "TESTIFYING_EXPERT_SEARCH_CHANGED";
		public static final String MEDICAL_LITERATURE_CHANGED = "MEDICAL_LITERATURE_CHANGED";
		public static final String DENIED_CHRONOLOGY_CHANGED = "DENIED_CHRONOLOGY_CHANGED";
		public static final String RECEIVED_UPDATES_CHANGED = "RECEIVED_UPDATES_CHANGED";
		public static final String CASE_DELETED = "CASE_DELETED";
		public static final String CASE_RESTORED = "CASE_RESTORED";
		public static final String CASE_DATE_CREATED = "CASE_DATE_CREATED";
		public static final String CASE_DATE_UPDATED = "CASE_DATE_UPDATED";
		public static final String CASE_DATE_REMOVED = "CASE_DATE_REMOVED";
		public static final String CASE_DATE_RESTORED = "CASE_DATE_RESTORED";
		public static final String MATERIAL_REQUEST_CREATED = "MATERIAL_REQUEST_CREATED";
		public static final String MATERIAL_REQUEST_UPDATED = "MATERIAL_REQUEST_UPDATED";
		public static final String MATERIAL_REQUEST_STATUS_CHANGED = "MATERIAL_REQUEST_STATUS_CHANGED";
		public static final String MATERIAL_REQUEST_REMOVED = "MATERIAL_REQUEST_REMOVED";
		public static final String MATERIAL_REQUEST_NOTE_ADDED = "MATERIAL_REQUEST_NOTE_ADDED";
		public static final String CASE_LINK_CREATED = "CASE_LINK_CREATED";
		public static final String CASE_LINK_UPDATED = "CASE_LINK_UPDATED";
		public static final String CASE_LINK_REMOVED = "CASE_LINK_REMOVED";
		public static final String CASE_LINK_PRIMARY_CHANGED = "CASE_LINK_PRIMARY_CHANGED";
		public static final String CASE_LINKS_REORDERED = "CASE_LINKS_REORDERED";
		public static final String CASE_LINK_SHARE_ADDED = "CASE_LINK_SHARE_ADDED";
		public static final String CASE_LINK_SHARE_UPDATED = "CASE_LINK_SHARE_UPDATED";
		public static final String CASE_LINK_SHARE_REMOVED = "CASE_LINK_SHARE_REMOVED";
		public static final String NON_ENGAGEMENT_LETTER_SENT_CHANGED = "NON_ENGAGEMENT_LETTER_SENT_CHANGED";

		public static final Set<String> ALLOWED = Set.of(
				CASE_CREATED,
				STATUS_CHANGED,
				RESPONSIBLE_ATTORNEY_CHANGED,
				TEAM_CHANGED,
				CLIENT_CHANGED,
				CALLER_CHANGED,
				OPPOSING_COUNSEL_CHANGED,
				INCIDENT_DATE_CHANGED,
				SOL_DATE_CHANGED,
				CASE_NAME_CHANGED,
				CASE_NUMBER_CHANGED,
				OFFICE_CASE_CODE_CHANGED,
				DESCRIPTION_CHANGED,
				SUMMARY_UPDATED,
				ACCEPTED_DETAIL_UPDATED,
				DENIED_DETAIL_UPDATED,
				PRACTICE_AREA_CHANGED,
				USER_NOTE_ADDED,
				INTAKE_DATE_CHANGED,
				INTAKE_TIME_CHANGED,
				ACCEPTED_DATE_CHANGED,
				CLOSED_DATE_CHANGED,
				DENIED_DATE_CHANGED,
				MEDICAL_MALPRACTICE_DATE_CHANGED,
				MEDICAL_MALPRACTICE_DISCOVERY_DATE_CHANGED,
				INJURY_DATE_CHANGED,
				STATUTE_OF_LIMITATIONS_CHANGED,
				TORT_NOTICE_DEADLINE_CHANGED,
				DISCOVERY_DEADLINE_CHANGED,
				FEE_AGREEMENT_DATE_CHANGED,
				ESTATE_CASE_CHANGED,
				MEDICAL_RECORDS_REQUESTED_CHANGED,
				FEE_AGREEMENT_SIGNED_CHANGED,
				ACCEPTED_CHRONOLOGY_CHANGED,
				CONSULTANT_EXPERT_SEARCH_CHANGED,
				TESTIFYING_EXPERT_SEARCH_CHANGED,
				MEDICAL_LITERATURE_CHANGED,
				DENIED_CHRONOLOGY_CHANGED,
				RECEIVED_UPDATES_CHANGED,
				CASE_DELETED,
				CASE_RESTORED
				, CASE_DATE_CREATED, CASE_DATE_UPDATED, CASE_DATE_REMOVED, CASE_DATE_RESTORED
				, MATERIAL_REQUEST_CREATED, MATERIAL_REQUEST_UPDATED, MATERIAL_REQUEST_STATUS_CHANGED,
				MATERIAL_REQUEST_REMOVED, MATERIAL_REQUEST_NOTE_ADDED
				, CASE_LINK_CREATED, CASE_LINK_UPDATED, CASE_LINK_REMOVED, CASE_LINK_PRIMARY_CHANGED,
				CASE_LINKS_REORDERED, CASE_LINK_SHARE_ADDED, CASE_LINK_SHARE_UPDATED, CASE_LINK_SHARE_REMOVED,
				NON_ENGAGEMENT_LETTER_SENT_CHANGED
		);

		private CaseTimelineEventTypes() {
		}
	}

    public enum CaseSort {
		INTAKE_NEWEST,
		INTAKE_OLDEST,
		STATUTE_SOONEST,
		STATUTE_LATEST,
		TORT_NOTICE_SOONEST,
		UPDATED_OLDEST,
		UPDATED_NEWEST,
		CASE_NAME_ASC,
		CASE_NAME_DESC,
		RESPONSIBLE_ATTORNEY_ASC,
		RESPONSIBLE_ATTORNEY_DESC,
		CASE_STATUS_ASC,
		CASE_STATUS_DESC
	}

    public record CaseRow(
			long id,
			String name,
			LocalDate intakeDate, // CallerDate
			LocalDate statuteOfLimitationsDate, // IncidentStatuteOfLimitations
			Integer primaryStatusId,
			Integer responsibleAttorneyId,
			String responsibleAttorneyName,
			String responsibleAttorneyColor,
			Boolean nonEngagementLetterSent,
			String primaryStatusName,
			String primaryStatusColor,
			String practiceAreaColor,
			String clientName,
			String opposingPartiesName,
			String latestCaseUpdate,
			String description,
			LocalDate dateOfIncident,
			LocalDate tortClaimsNoticeDeadline,
			LocalDateTime updatedAt
	) {
		public CaseRow(long id, String name, LocalDate intakeDate, LocalDate statuteOfLimitationsDate,
				Integer primaryStatusId, Integer responsibleAttorneyId, String responsibleAttorneyName,
				String responsibleAttorneyColor, Boolean nonEngagementLetterSent) {
			this(id, name, intakeDate, statuteOfLimitationsDate, primaryStatusId, responsibleAttorneyId,
					responsibleAttorneyName, responsibleAttorneyColor, nonEngagementLetterSent, null, null, null, null, null, null, null, null, null, null);
		}

		public CaseRow(long id, String name, LocalDate intakeDate, LocalDate statuteOfLimitationsDate,
				Integer primaryStatusId, Integer responsibleAttorneyId, String responsibleAttorneyName,
				String responsibleAttorneyColor, Boolean nonEngagementLetterSent,
				String primaryStatusName, String primaryStatusColor, String practiceAreaColor,
				String clientName, String opposingPartiesName, String latestCaseUpdate, String description,
				LocalDate dateOfIncident, LocalDate tortClaimsNoticeDeadline) {
			this(id, name, intakeDate, statuteOfLimitationsDate, primaryStatusId, responsibleAttorneyId,
					responsibleAttorneyName, responsibleAttorneyColor, nonEngagementLetterSent,
					primaryStatusName, primaryStatusColor, practiceAreaColor, clientName, opposingPartiesName,
					latestCaseUpdate, description, dateOfIncident, tortClaimsNoticeDeadline, null);
		}
	}

    public record PagedResult<T>(List<T> items, int page, int pageSize, long total) {
	}

    public record ContactRow(int id, String displayName) {
	}

    public record RelatedOrganizationRow(
			int id,
			String name,
			Integer organizationTypeId,
			String organizationTypeName,
			String phone,
			String email,
			String website,
			String address1,
			String address2,
			String city,
			String state,
			String postalCode,
			String country,
			String notes,
			String color
	) {
	}

    public record RelatedContactRow(
			int id,
			String displayName,
			Integer roleId,
			String roleName,
			String side,
			boolean primary,
			String email,
			String phone
	) {
	}

    public record CaseContactRoleOption(
			int id,
			String name,
			String description
	) {
	}

    public record SelectableContactRow(
			int id,
			String displayName,
			String email,
			String phone
	) {
	}

    public record SelectableOrganizationRow(
			int id,
			String name,
			String organizationTypeName
	) {
	}

    public record PartyRoleRow(long id,String name,String systemKey,String color,boolean contacts,boolean organizations) {
        public PartyRoleRow(long id,String name,String systemKey) { this(id,name,systemKey,"#64748B",true,true); }
    }

    public record PartySideRow(
			Long id,
			String name,
			String systemKey
	) {
	}

    public record NewIntakeCreateRequest(
			int shaleClientId,
			String caseName,
			LocalDate intakeDate,
			LocalTime intakeTime,
			boolean estateCase,
			int practiceAreaId,
			int statusId,
			String description,
			String summary,
			LocalDate dateOfMedicalNegligence,
			LocalDate dateMedicalNegligenceWasDiscovered,
			LocalDate dateOfInjury,
			LocalDate statuteOfLimitations,
			LocalDate tortClaimsNotice,
			String clientFirstName,
			String clientLastName,
			String clientAddress,
			String clientPhone,
			String clientEmail,
			LocalDate clientDateOfBirth,
			boolean clientDeceased,
			String clientCondition,
			boolean callerIsClient,
			String callerFirstName,
			String callerLastName,
			String callerPhone,
			String callerAddress,
			String callerEmail,
			List<NewIntakePendingParty> pendingParties,
			Integer createdByUserId,
			long formConfigurationId,
			byte[] formConfigurationRowVer,
			List<ConfiguredDateValue> configuredDates,
            PhoneUnavailableReason clientPhoneUnavailableReason,
            PhoneUnavailableReason callerPhoneUnavailableReason
	,String clientPhoneExtension,String callerPhoneExtension) {
        public NewIntakeCreateRequest(
			int shaleClientId,
			String caseName,
			LocalDate intakeDate,
			LocalTime intakeTime,
			boolean estateCase,
			int practiceAreaId,
			int statusId,
			String description,
			String summary,
			LocalDate dateOfMedicalNegligence,
			LocalDate dateMedicalNegligenceWasDiscovered,
			LocalDate dateOfInjury,
			LocalDate statuteOfLimitations,
			LocalDate tortClaimsNotice,
			String clientFirstName,
			String clientLastName,
			String clientAddress,
			String clientPhone,
			String clientEmail,
			LocalDate clientDateOfBirth,
			boolean clientDeceased,
			String clientCondition,
			boolean callerIsClient,
			String callerFirstName,
			String callerLastName,
			String callerPhone,
			String callerAddress,
			String callerEmail,
			List<NewIntakePendingParty> pendingParties,
			Integer createdByUserId,
			long formConfigurationId,
			byte[] formConfigurationRowVer,
			List<ConfiguredDateValue> configuredDates,
            PhoneUnavailableReason clientPhoneUnavailableReason,
            PhoneUnavailableReason callerPhoneUnavailableReason
	){this(shaleClientId,caseName,intakeDate,intakeTime,estateCase,practiceAreaId,statusId,description,summary,dateOfMedicalNegligence,dateMedicalNegligenceWasDiscovered,dateOfInjury,statuteOfLimitations,tortClaimsNotice,clientFirstName,clientLastName,clientAddress,clientPhone,clientEmail,clientDateOfBirth,clientDeceased,clientCondition,callerIsClient,callerFirstName,callerLastName,callerPhone,callerAddress,callerEmail,pendingParties,createdByUserId,formConfigurationId,formConfigurationRowVer,configuredDates,clientPhoneUnavailableReason,callerPhoneUnavailableReason,null,null);}

        public NewIntakeCreateRequest(
			int shaleClientId,
			String caseName,
			LocalDate intakeDate,
			LocalTime intakeTime,
			boolean estateCase,
			int practiceAreaId,
			int statusId,
			String description,
			String summary,
			LocalDate dateOfMedicalNegligence,
			LocalDate dateMedicalNegligenceWasDiscovered,
			LocalDate dateOfInjury,
			LocalDate statuteOfLimitations,
			LocalDate tortClaimsNotice,
			String clientFirstName,
			String clientLastName,
			String clientAddress,
			String clientPhone,
			String clientEmail,
			LocalDate clientDateOfBirth,
			boolean clientDeceased,
			String clientCondition,
			boolean callerIsClient,
			String callerFirstName,
			String callerLastName,
			String callerPhone,
			String callerAddress,
			String callerEmail,
			List<NewIntakePendingParty> pendingParties,
			Integer createdByUserId,
			long formConfigurationId,
			byte[] formConfigurationRowVer,
			List<ConfiguredDateValue> configuredDates) { this(shaleClientId,caseName,intakeDate,intakeTime,estateCase,practiceAreaId,statusId,description,summary,dateOfMedicalNegligence,dateMedicalNegligenceWasDiscovered,dateOfInjury,statuteOfLimitations,tortClaimsNotice,clientFirstName,clientLastName,clientAddress,clientPhone,clientEmail,clientDateOfBirth,clientDeceased,clientCondition,callerIsClient,callerFirstName,callerLastName,callerPhone,callerAddress,callerEmail,pendingParties,createdByUserId,formConfigurationId,formConfigurationRowVer,configuredDates,null,null); }

		public NewIntakeCreateRequest {
			formConfigurationRowVer = formConfigurationRowVer == null ? null : formConfigurationRowVer.clone();
			configuredDates = configuredDates == null ? List.of() : List.copyOf(configuredDates);
		}

		@Override
		public byte[] formConfigurationRowVer() {
			return formConfigurationRowVer == null ? null : formConfigurationRowVer.clone();
		}
	}

    public record ConfiguredDateValue(String fieldKey, int caseDateTypeId, boolean required, LocalDate value) {
	}

    public record NewIntakePendingParty(
			String entityType,
			Long entityId,
			Long partyRoleId,
			String side,
			boolean primary,
			String notes,
			boolean createNew,
			String contactFirstName,
			String contactLastName,
			String organizationName,
			Integer organizationTypeId
	) {
	}

    public record NewIntakeCreateResult(long caseId, int clientContactId, int callerContactId,
			int createdCaseDateCount) {
	}

    public record IntakeDuplicateCase(long caseId, String caseName, String caseNumber,
			String status, String clientName, LocalDate intakeDate) { }

    public static final class IntakeConfigurationException extends RuntimeException {
		public IntakeConfigurationException(String message) {
			super(message);
		}
	}

    public record StatusRow(
			int id,
			String name,
			int sortOrder,
			String color,
			String lifecycleKey,
			String systemKey,
			boolean active,
			boolean deleted
	) {
	}

    public record PracticeAreaRow(
			int id,
			String name,
			String color,
			String systemKey
	) {
	}

    public record UserRow(int id, String displayName, String color) {
	}

    public record CaseUserTeamRow(
			int userId,
			String displayName,
			String color,
			String initials,
			int roleId,
			boolean isPrimary
	) {
	}

    public record TeamAssignmentRow(int userId, int roleId) {
	}

    public record CaseUserRoleRow(int userId, int roleId) {
	}

    List<IntakeDuplicateCase> findIntakeDuplicateCases(int shaleClientId, String caseName);

    NewIntakeCreateResult mergeIntake(long existingCaseId, NewIntakeCreateRequest request);

    NewIntakeCreateResult createIntake(NewIntakeCreateRequest request);

    com.shale.core.dto.CaseOverviewDto getOverview(long caseId);

    com.shale.core.dto.CaseOverviewDto getOverview(long caseId, boolean includeTeam, boolean includeClients);

    com.shale.core.dto.CaseDetailDto getDetail(long caseId);

    CaseDetailDto updateCaseNonDate(long caseId, String name, String caseNumber, String description,
			String summary, byte[] expectedRowVer, Integer actorUserId);

    CaseDetailDto updateCaseDetailsNonMigrated(long caseId, int shaleClientId, String name, String caseNumber, Integer practiceAreaId,
			String description, LocalDate acceptedDate, LocalDate closedDate, LocalDate deniedDate, String clientEstate,
			String officePrinterCode, Boolean medicalRecordsRequested, Boolean feeAgreementSigned,
			Boolean nonEngagementLetterSent, Boolean acceptedChronology, Boolean acceptedConsultantExpertSearch,
			Boolean acceptedTestifyingExpertSearch, Boolean acceptedMedicalLiterature, String acceptedDetail,
			Boolean deniedChronology, String deniedDetail, String summary, String receivedUpdates,
			byte[] expectedRowVer, int actorUserId);

    boolean softDeleteCase(long caseId, Integer shaleClientId);

    boolean restoreCase(long caseId, Integer shaleClientId);

    boolean restoreCase(long caseId, Integer shaleClientId, byte[] expectedRowVer);

    List<RecentCaseUpdateActivityDto> listRecentCaseUpdatesForAssignedCases(int assignedUserId, int shaleClientId, int limit);

    List<CaseUpdateDto> listCaseUpdates(long caseId);

    List<CaseUpdateDto> listCaseUpdates(long caseId, int shaleClientId);

    long addCaseTimelineEvent(int caseId,
			int shaleClientId,
			String eventType,
			Integer actorUserId,
			String title,
			String body);

    List<CaseTimelineEventDto> listCaseTimelineEvents(int caseId);

    void addCaseNote(long caseId, int shaleClientId, String noteText, Integer createdByUserId);

    List<ContactRow> listContactsForTenant(int shaleClientId);

    List<RelatedContactRow> findRelatedContacts(long caseId);

    List<SelectableContactRow> findSelectableContactsForTenant();

    List<PartyRoleRow> listPartyRoles();

    List<SelectableOrganizationRow> findSelectableOrganizationsForTenant();

    List<CasePartyDto> listCaseParties(long caseId);

    List<CasePartyDto> listCaseParties(long caseId,boolean history);

    void setPrimaryCasePartyOpposingCounsel(
			long caseId,
			int shaleClientId,
			int contactId,
			Integer changedByUserId,
			String notes);

    void setPrimaryCasePartyCaller(
			long caseId,
			int shaleClientId,
			int contactId,
			Integer changedByUserId,
			String notes);

    void syncRepresentedPartyContacts(long caseId,int shaleClientId,int actor,List<Integer> contacts);

    void setPrimaryStatus(long caseId, int statusId, String notes);

    List<CaseStatusHistoryDto> listCaseStatusHistory(long caseId);

    void populateLifecycleDateIfNull(long caseId, String lifecycleKey);

    void setPracticeArea(long caseId, int shaleClientId, int practiceAreaId);

    List<PartySideRow> listPartySides();

    public static boolean isTerminalStatus(String lifecycleKey, String systemKey) {
		String normalizedLifecycle = normalizeLifecycleKey(lifecycleKey);
		if (LIFECYCLE_KEY_CLOSED.equals(normalizedLifecycle) || LIFECYCLE_KEY_DENIED.equals(normalizedLifecycle))
			return true;
		String normalizedSystem = normalizeSystemKey(systemKey);
		return LIFECYCLE_KEY_CLOSED.equals(normalizedSystem) || LIFECYCLE_KEY_DENIED.equals(normalizedSystem);
	}

    public static boolean isTerminalStatus(StatusRow status) {
		if (status == null)
			return false;
		return isTerminalStatus(status.lifecycleKey(), status.systemKey());
	}

    List<StatusRow> listStatusesForTenant(int shaleClientId);

    List<CaseStatusDto> listCaseStatuses(int shaleClientId, boolean includeInactive);

    String findLifecycleKeyForStatus(int shaleClientId, int statusId);

    List<PracticeAreaRow> listPracticeAreasForTenant(int shaleClientId);

    List<UserRow> listAttorneysForTenant(int shaleClientId);

    List<UserRow> listUsersForTenant(int shaleClientId);

    Set<Integer> listAttorneyUserIdsForTenant(int shaleClientId);
    public static final String LIFECYCLE_KEY_ACCEPTED = "accepted";
    public static final String LIFECYCLE_KEY_DENIED = "denied";
    public static final String LIFECYCLE_KEY_CLOSED = "closed";
    public static String normalizeLifecycleKey(String lifecycleKey) {
		String normalized = (lifecycleKey == null) ? "" : lifecycleKey.trim().toLowerCase(Locale.ROOT);
		return switch (normalized) {
		case LIFECYCLE_KEY_ACCEPTED, LIFECYCLE_KEY_DENIED, LIFECYCLE_KEY_CLOSED -> normalized;
		default -> null;
		};
	}
    private static String normalizeSystemKey(String systemKey) {
		String normalized = (systemKey == null) ? "" : systemKey.trim().toLowerCase(Locale.ROOT);
		return normalized.isBlank() ? null : normalized;
	}
}
