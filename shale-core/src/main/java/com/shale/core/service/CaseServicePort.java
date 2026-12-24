package com.shale.core.service;

import com.shale.core.dto.MinimizedCaseOverview;
import com.shale.core.dto.MinimizedCasePage;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.shale.core.dto.CaseDateDto;
import com.shale.core.dto.CaseDateConfirmationDto;
import com.shale.core.dto.FieldConfirmationPolicyDto;
import com.shale.core.dto.MigratedCaseDateProjectionDto;
import com.shale.core.dto.EffectiveCaseDateTypeDto;
import com.shale.core.model.CaseDateSemanticRole;
import com.shale.core.dto.CaseDateSemanticRoleMappingDto;
import com.shale.core.dto.CaseDetailDto;
import com.shale.core.dto.CaseStatusDto;
import com.shale.core.dto.CaseTeamRoleDefinitionDto;
import com.shale.core.dto.CaseTeamMembershipDto;
import com.shale.core.dto.CaseOverviewDto;
import com.shale.core.dto.CaseOverviewDateConfigurationDto;
import com.shale.core.dto.CaseOverviewAdministrationDto;
import com.shale.core.dto.CaseUpdateDto;
import com.shale.core.dto.CaseLinkDto;
import com.shale.core.dto.CaseLinkShareDto;
import com.shale.core.dto.ContactSharedCaseLinkDto;
import com.shale.core.dto.CaseLinkContactOptionDto;
import com.shale.core.dto.CasePartyEntityOptionDto;
import com.shale.core.dto.LinkTypeDto;
import com.shale.core.dto.PracticeAreaDto;
import com.shale.core.model.CaseDateAggregateCommand;
import com.shale.core.model.CaseDateAggregateResult;
import com.shale.core.model.CompatibilityCaseDateState;
import com.shale.core.model.MigratedCaseDateKey;
import java.util.Map;
import java.util.Collection;

/**
 * Shared case application boundary for future desktop/server adapters.
 *
 * <p>These signatures mirror the current CaseDao/CaseDetailService read,
 * note, and optimistic core-detail update capabilities without moving
 * implementations or exposing JavaFX types.</p>
 */
public interface CaseServicePort {

    /**
     * Shared minimized read operation, independent of HTTP or UI state. Tenant and actor must
     * come from authenticated application infrastructure; production rechecks both against the
     * borrowed connection's session context and current non-deleted/non-removed Users row.
     * Eligible actors may search active tenant Cases without assignment or administrator gates.
     * Blank search still checks authority. Query is a literal name substring, at most 100 stripped
     * characters; page is 0–100 and size 1–25. SQL fetches size+1 to determine hasMore, including
     * at the window ceiling. Ordinary minimized summary pages retain their approved audit exemption.
     */
    /** Internal transaction composition only. Caller owns required attribution, final gates and commit/close.
     * These overloads never authorize an integration credential or release a buffer by themselves. */
    default MinimizedCasePage searchMinimizedCases(java.sql.Connection connection, String query,
            int tenant, int actor, int page, int size) throws java.sql.SQLException {
        throw new UnsupportedOperationException("Implement connection-scoped minimized search.");
    }
    default Optional<MinimizedCaseOverview> readMinimizedCaseOverview(java.sql.Connection connection,
            long caseId, int tenant, int actor) throws java.sql.SQLException {
        throw new UnsupportedOperationException("Implement connection-scoped audited Overview.");
    }

    default MinimizedCasePage searchMinimizedCases(String query, int tenant, int actor, int page, int size) {
        throw new UnsupportedOperationException("Implement CaseServicePort.searchMinimizedCases with authorized SQL paging.");
    }
    /** Same authority and bounds as search; assignment selects this list before SQL paging only. */
    default MinimizedCasePage listMinimizedAssignedCases(int tenant, int actor, int page, int size) {
        throw new UnsupportedOperationException("Implement CaseServicePort.listMinimizedAssignedCases with authorized SQL paging.");
    }
    /**
     * Same actor/tenant authority as search; missing, foreign and deleted Cases are unavailable.
     * Production owns authority, narrow read and required Case.Overview.Read append on one
     * transaction/connection, committing before returning. Audit/commit uncertainty withholds
     * the result; rollback does not prove a lost-acknowledgement commit was undone. No automatic replay.
     * This minimized projection contains no Case Dates or broad detail/child hydration.
     */
    default Optional<MinimizedCaseOverview> readMinimizedCaseOverview(long caseId, int tenant, int actor) {
        throw new UnsupportedOperationException("Implement CaseServicePort.readMinimizedCaseOverview with required committed read audit.");
    }


	Optional<CaseDetailDto> getCaseDetail(long caseId, int shaleClientId);
	default Optional<CaseDetailDto> getAuthoritativeCaseDetail(long caseId, int shaleClientId, int actorUserId) {
		throw new UnsupportedOperationException("Authoritative existing-case detail is unavailable.");
	}

	Optional<CaseOverviewDto> getCaseOverview(long caseId, int shaleClientId);

	List<CaseOverviewDto> searchCases(String query, int shaleClientId, int actorUserId, int limit);

	/** Exact SQL page of the existing Case-name search; offset is a row offset, not a page number. */
	default List<CaseOverviewDto> searchCasesPage(String query, int shaleClientId, int actorUserId, int offset, int size) {
		throw new UnsupportedOperationException("Exact Case search paging is unavailable. Implement CaseServicePort.searchCasesPage with SQL offset and size delegation.");
	}

	List<CaseOverviewDto> listAssignedCases(int assignedUserId, int shaleClientId, int limit);

	CaseDetailDto createCase(CreateCaseCommand command);

	List<CaseUpdateDto> listCaseUpdates(long caseId, int shaleClientId);

    default com.shale.core.dto.CaseUpdatePage searchCaseUpdates(com.shale.core.dto.CaseUpdateQuery query) {
        throw new UnsupportedOperationException("Case Updates paging is unavailable in this adapter.");
    }
    default List<com.shale.core.dto.CaseUpdateAuthorDto> listCaseUpdateAuthors(long caseId, int tenant, int actor) {
        throw new UnsupportedOperationException("Case Update authors are unavailable in this adapter.");
    }
    default boolean updateCaseNote(UpdateCaseNoteCommand command) {
        throw new UnsupportedOperationException("Versioned Case Update editing is unavailable in this adapter.");
    }
    default boolean deleteCaseUpdate(DeleteCaseUpdateCommand command) {
        throw new UnsupportedOperationException("Versioned Case Update deletion is unavailable in this adapter.");
    }
    record DeleteCaseUpdateCommand(long id, long caseId, int shaleClientId, int actorUserId,
            byte[] expectedRowVersion) {
        public DeleteCaseUpdateCommand {
            if (id <= 0 || caseId <= 0 || shaleClientId <= 0 || actorUserId <= 0)
                throw new IllegalArgumentException("Update, Case, tenant and actor are required.");
            if (expectedRowVersion == null || expectedRowVersion.length != 8)
                throw new IllegalArgumentException("Reload the update before deleting.");
            expectedRowVersion = expectedRowVersion.clone();
        }
        @Override public byte[] expectedRowVersion() { return expectedRowVersion.clone(); }
    }
    record UpdateCaseNoteCommand(long id, long caseId, int shaleClientId, int actorUserId,
            String text, byte[] expectedRowVersion) {
        public UpdateCaseNoteCommand {
            if (id <= 0 || caseId <= 0 || shaleClientId <= 0 || actorUserId <= 0)
                throw new IllegalArgumentException("Update, Case, tenant and actor are required.");
            text = text == null ? "" : text.trim();
            if (text.isBlank()) throw new IllegalArgumentException("Update text is required.");
            if (expectedRowVersion == null || expectedRowVersion.length != 8)
                throw new IllegalArgumentException("Reload the update before editing.");
            expectedRowVersion = expectedRowVersion.clone();
        }
        @Override public byte[] expectedRowVersion() { return expectedRowVersion.clone(); }
    }

	List<CaseStatusDto> listCaseStatuses(int shaleClientId, boolean includeInactive);

	List<CaseStatusDto> listTenantCaseStatuses(int shaleClientId, boolean includeInactive);

	List<PracticeAreaDto> listPracticeAreas(int shaleClientId, boolean includeInactive);

	List<PracticeAreaDto> listTenantPracticeAreas(int shaleClientId, boolean includeInactive);

	List<LinkTypeDto> listLinkTypes(int shaleClientId, boolean includeInactive);

	List<EffectiveCaseDateTypeDto> listEffectiveCaseDateTypes(int shaleClientId, int actorUserId);
	default List<String> listAvailableCompatibilityCaseDateFamilies(int shaleClientId, int actorUserId) {
		throw unsupportedCaseLinkOperation("listAvailableCompatibilityCaseDateFamilies");
	}

	default FieldConfirmationPolicyDto setFieldConfirmationPolicy(SetFieldConfirmationPolicyCommand command) {
		throw unsupportedCaseLinkOperation("setFieldConfirmationPolicy");
	}

	default List<FieldConfirmationPolicyDto> listFieldConfirmationPolicies(int shaleClientId, int actorUserId) {
		throw unsupportedCaseLinkOperation("listFieldConfirmationPolicies");
	}

	default List<ConfirmationRole> listConfirmationRoles(int shaleClientId, int actorUserId) {
		throw unsupportedCaseLinkOperation("listConfirmationRoles");
	}

	default boolean currentActorHasConfirmationRole(int shaleClientId, int actorUserId, int roleDefinitionId) {
		throw unsupportedCaseLinkOperation("currentActorHasConfirmationRole");
	}

	default void confirmCaseDate(ConfirmCaseDateCommand command) {
		throw unsupportedCaseLinkOperation("confirmCaseDate");
	}

	default CaseOverviewDateConfigurationDto getCaseOverviewDateConfiguration(long caseId, int shaleClientId, int actorUserId) {
		throw new UnsupportedOperationException("Case Overview date configuration is unavailable.");
	}

	default CaseOverviewDateConfigurationDto replaceCaseOverviewDateConfiguration(ReplaceCaseOverviewDateConfigurationCommand command) {
		throw new UnsupportedOperationException("Case Overview date configuration mutation is unavailable.");
	}

	default com.shale.core.dto.CaseDatePresentationConfigurationDto getCaseDatePresentationConfiguration(
			int shaleClientId, int actorUserId, com.shale.core.model.CaseDatePresentationPurpose purpose) {
		throw new UnsupportedOperationException("Case Date presentation configuration is unavailable.");
	}

	default com.shale.core.dto.CaseDatePresentationConfigurationDto replaceCaseDatePresentationConfiguration(
			ReplaceCaseDatePresentationConfigurationCommand command) {
		throw new UnsupportedOperationException("Case Date presentation configuration mutation is unavailable.");
	}

	default List<com.shale.core.dto.SelectedCaseDateOccurrenceDto> resolveCaseDatePresentation(
			long caseId, int shaleClientId, int actorUserId, com.shale.core.model.CaseDatePresentationPurpose purpose) {
		throw new UnsupportedOperationException("Case Date presentation resolution is unavailable.");
	}

	default java.util.Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> resolveCaseDatePresentations(
			java.util.Collection<? extends Number> caseIds, int shaleClientId, int actorUserId,
			com.shale.core.model.CaseDatePresentationPurpose purpose) {
		throw new UnsupportedOperationException("Batch Case Date presentation resolution is unavailable.");
	}

	default IntakeTakenByMutationResult updateIntakeTakenBy(UpdateIntakeTakenByCommand command) {
		throw new UnsupportedOperationException("Intake By mutation is unavailable.");
	}

	default CaseOverviewAdministrationDto getCaseOverviewAdministration(long caseId, int shaleClientId, int actorUserId) {
		throw new UnsupportedOperationException("Case Overview administration is unavailable.");
	}

	default CaseOverviewMutationResult updateCaseOverview(UpdateCaseOverviewCommand command) {
		throw new UnsupportedOperationException("Atomic Case Overview mutation is unavailable.");
	}

	default int resolveEffectiveCaseDateTypeId(int shaleClientId, int actorUserId, CaseDateSemanticRole role) {
		throw unsupportedCaseLinkOperation("resolveEffectiveCaseDateTypeId");
	}

	List<EffectiveCaseDateTypeDto> listCaseDateTypesForAdministration(int shaleClientId, int actorUserId);

	List<CaseDateSemanticRoleMappingDto> listCaseDateSemanticRoleMappings(int shaleClientId, int actorUserId);

	CaseDateSemanticRoleMappingDto saveCaseDateSemanticRoleMapping(SaveCaseDateSemanticRoleMappingCommand command);

	void resetCaseDateSemanticRoleMapping(ResetCaseDateSemanticRoleMappingCommand command);

	List<CaseDateDto> listCaseDatesForCase(long caseId, int shaleClientId, int actorUserId);

	/** Current-value confirmation state; absence of a workflow is explicitly NOT_REQUIRED. */
	default List<CaseDateConfirmationDto> listCaseDateConfirmationsForCase(long caseId, int shaleClientId, int actorUserId) {
		throw new UnsupportedOperationException("Case Date confirmation reads are unavailable.");
	}

	/** Batch read boundary for list-style consumers of the nine migrated authoritative meanings. */
	default Map<Long, MigratedCaseDateProjectionDto> projectMigratedCaseDates(
			Collection<Long> caseIds, int shaleClientId, int actorUserId) {
		throw unsupportedCaseLinkOperation("projectMigratedCaseDates");
	}

	List<CaseDateDto> listDeletedCaseDatesForCase(long caseId, int shaleClientId, int actorUserId);

	Optional<CaseDateDto> getCaseDate(long caseDateId, int shaleClientId, int actorUserId);

	/** Authoritative snapshot used by the existing-case desktop compatibility-date editors. */
	default Map<MigratedCaseDateKey, CompatibilityCaseDateState> listMigratedCompatibilityStateForCase(
			long caseId, int shaleClientId, int actorUserId) { throw unsupportedCaseLinkOperation("listMigratedCompatibilityStateForCase"); }
	default CaseDateAggregateResult loadMigratedCompatibilityDateSnapshot(
			long caseId, int shaleClientId, int actorUserId) { throw unsupportedCaseLinkOperation("loadMigratedCompatibilityDateSnapshot"); }

	/** Atomic nine-slot mutation; this boundary never writes legacy dbo.Cases date columns. */
	default CaseDateAggregateResult mutateMigratedCompatibilityDates(CaseDateAggregateCommand command) {
		throw unsupportedCaseLinkOperation("mutateMigratedCompatibilityDates");
	}

	CaseDateDto createCaseDate(CreateCaseDateCommand command);

	CaseDateDto updateCaseDate(UpdateCaseDateCommand command);

	void deleteCaseDate(DeleteCaseDateCommand command);

	CaseDateDto restoreCaseDate(RestoreCaseDateCommand command);

	List<LinkTypeDto> listLinkTypesForAdministration(int shaleClientId, int actorUserId);

	LinkTypeDto createLinkType(LinkTypeCommand command);

	LinkTypeDto updateLinkType(LinkTypeCommand command);

	LinkTypeDto setLinkTypeActive(SetLinkTypeActiveCommand command);

	void resetLinkTypeOverride(ResetLinkTypeOverrideCommand command);

	List<CaseLinkDto> listCaseLinks(long caseId, int shaleClientId);

	Optional<CaseLinkDto> getPrimaryCaseLink(long caseId, int shaleClientId);

	List<ContactSharedCaseLinkDto> listCaseLinksSharedWithContact(int contactId, int shaleClientId);

	CaseLinkDto createCaseLink(CreateCaseLinkCommand command);

	default CaseLinkDto createCaseLinkWithShares(CreateCaseLinkWithSharesCommand command) { throw unsupportedCaseLinkOperation("createCaseLinkWithShares"); }

	CaseLinkDto updateCaseLink(UpdateCaseLinkCommand command);

	default CaseLinkDto updateCaseLinkWithShares(UpdateCaseLinkWithSharesCommand command) { throw unsupportedCaseLinkOperation("updateCaseLinkWithShares"); }

	CaseLinkDto setPrimaryCaseLink(SetPrimaryCaseLinkCommand command);

	List<CaseLinkDto> reorderCaseLinks(ReorderCaseLinksCommand command);

	void deleteCaseLink(DeleteCaseLinkCommand command);

	default List<CaseLinkContactOptionDto> searchCaseLinkShareContacts(int shaleClientId, String query, int limit) { throw unsupportedCaseLinkOperation("searchCaseLinkShareContacts"); }
	default List<CaseLinkContactOptionDto> listCaseLinkShareContacts(int shaleClientId) { throw unsupportedCaseLinkOperation("listCaseLinkShareContacts"); }
	default List<CaseLinkContactOptionDto> listCaseLinkShareCaseContacts(long caseId, int shaleClientId) { throw unsupportedCaseLinkOperation("listCaseLinkShareCaseContacts"); }
	default List<CasePartyEntityOptionDto> listRequestedFromCaseParties(long caseId, int shaleClientId) { throw unsupportedCaseLinkOperation("listRequestedFromCaseParties"); }

	default List<CaseLinkShareDto> listCaseLinkShares(long caseId, long caseLinkId, int shaleClientId) { throw unsupportedCaseLinkOperation("listCaseLinkShares"); }

	default CaseLinkShareDto addCaseLinkShare(AddCaseLinkShareCommand command) { throw unsupportedCaseLinkOperation("addCaseLinkShare"); }

	default CaseLinkShareDto updateCaseLinkShare(UpdateCaseLinkShareCommand command) { throw unsupportedCaseLinkOperation("updateCaseLinkShare"); }

	default void removeCaseLinkShare(RemoveCaseLinkShareCommand command) { throw unsupportedCaseLinkOperation("removeCaseLinkShare"); }

	PracticeAreaDto createPracticeArea(PracticeAreaCommand command);

	PracticeAreaDto updatePracticeArea(PracticeAreaCommand command);

	void deactivatePracticeArea(int shaleClientId, int practiceAreaId);

	CaseStatusDto createCaseStatus(CaseStatusCommand command);

	CaseStatusDto updateCaseStatus(CaseStatusCommand command);

	void removeCaseStatus(StatusLifecycleCommand command);

	CaseStatusDto restoreCaseStatus(StatusLifecycleCommand command);

	CaseDetailDto updateCaseCurrentStatus(UpdateCaseStatusCommand command);

	void reorderCaseStatuses(int shaleClientId, int firstStatusId, int secondStatusId);

	/**
	 * Adds a user-authored case note using the existing CaseDao.addCaseNote
	 * behavior, which persists the note and touches the case but does not expose
	 * the inserted note id as part of the public DAO contract.
	 */
	void addCaseNote(AddCaseNoteCommand command);

	/**
	 * Updates only the core case fields currently supported by CaseDao.updateCase.
	 * Broader intake/status/practice-area writes require a later, complete
	 * contract around CaseDao.updateCaseDetails and its row-version semantics.
	 */
	CaseDetailDto updateCaseCoreDetails(UpdateCaseCoreDetailsCommand command);

	CaseDetailDto updateCaseAssignment(UpdateCaseAssignmentCommand command);

	default List<CaseTeamRoleDefinitionDto> listAssignableTeamRoles(int tenant,int actor){throw unsupportedCaseLinkOperation("listAssignableTeamRoles");}
    default List<CaseTeamRoleDefinitionDto> listCaseTeamRolesForAdministration(int shaleClientId, int actorUserId){ throw unsupportedCaseLinkOperation("listCaseTeamRolesForAdministration"); }
	default CaseTeamRoleDefinitionDto createCaseTeamRole(CaseTeamRoleCommand command){ throw unsupportedCaseLinkOperation("createCaseTeamRole"); }
	default CaseTeamRoleDefinitionDto updateCaseTeamRole(CaseTeamRoleCommand command){ throw unsupportedCaseLinkOperation("updateCaseTeamRole"); }
	default void removeCaseTeamRole(CaseTeamRoleLifecycleCommand command){ throw unsupportedCaseLinkOperation("removeCaseTeamRole"); }
	default void restoreCaseTeamRole(CaseTeamRoleLifecycleCommand command){ throw unsupportedCaseLinkOperation("restoreCaseTeamRole"); }
	default void resetCaseTeamRoleOverride(CaseTeamRoleLifecycleCommand command){ throw unsupportedCaseLinkOperation("resetCaseTeamRoleOverride"); }
	default List<CaseTeamMembershipDto> listCaseTeamMemberships(int tenantId, int actorUserId, long caseId) { throw unsupportedCaseLinkOperation("listCaseTeamMemberships"); }
	default CaseTeamMembershipDto addCaseTeamMember(CaseTeamMemberCommand command) { throw unsupportedCaseLinkOperation("addCaseTeamMember"); }
	default List<CaseTeamMembershipDto> removedTeamMembers(int tenant,int actor,long caseId){throw unsupportedCaseLinkOperation("removedTeamMembers");}
    default void restoreTeamMember(CaseTeamMemberLifecycleCommand command){throw unsupportedCaseLinkOperation("restoreTeamMember");}
    default void removeCaseTeamMember(CaseTeamMemberLifecycleCommand command) { throw unsupportedCaseLinkOperation("removeCaseTeamMember"); }
	default void assignCaseTeamMemberRole(CaseTeamMemberRoleCommand command) { throw unsupportedCaseLinkOperation("assignCaseTeamMemberRole"); }
	default void removeCaseTeamMemberRole(CaseTeamMemberRoleLifecycleCommand command) { throw unsupportedCaseLinkOperation("removeCaseTeamMemberRole"); }
	/** Reconciles the complete staged team in one actor-aware database transaction. */
	default List<CaseTeamMembershipDto> updateCaseTeam(CaseTeamUpdateCommand command) { throw unsupportedCaseLinkOperation("updateCaseTeam"); }

	record CaseTeamMemberCommand(int tenantId, int actorUserId, long caseId, int userId) {}
	record CaseTeamMemberLifecycleCommand(int tenantId, int actorUserId, long caseId, long membershipId, byte[] rowVer) {
		public CaseTeamMemberLifecycleCommand { rowVer=copyRowVer(rowVer); } @Override public byte[] rowVer(){return copyRowVer(rowVer);}
	}
	record CaseTeamMemberRoleCommand(int tenantId, int actorUserId, long caseId, long membershipId, int roleDefinitionId) {}
	record CaseTeamMemberRoleLifecycleCommand(int tenantId, int actorUserId, long caseId, long membershipId, long assignmentId, byte[] rowVer) {
		public CaseTeamMemberRoleLifecycleCommand { rowVer=copyRowVer(rowVer); } @Override public byte[] rowVer(){return copyRowVer(rowVer);}
	}
	record CaseTeamUpdateMember(long membershipId, int userId, byte[] membershipRowVer, List<Integer> roleDefinitionIds) {
		public CaseTeamUpdateMember { membershipRowVer=copyRowVer(membershipRowVer); roleDefinitionIds=roleDefinitionIds==null?List.of():List.copyOf(roleDefinitionIds); }
		@Override public byte[] membershipRowVer(){return copyRowVer(membershipRowVer);}
	}
	default void configurePartyLookup(PartyAssignments.DefinitionChange change) { throw unsupportedCaseLinkOperation("configurePartyLookup"); }
    default PartyAssignments.Catalog partyCatalog(int tenant,int actor) { throw unsupportedCaseLinkOperation("partyCatalog"); }
    default List<PartyAssignments.Entry> participants(PartyAssignments.Context context) { throw unsupportedCaseLinkOperation("participants"); }
    default void changeParticipant(PartyAssignments.Change change) { throw unsupportedCaseLinkOperation("changeParticipant"); }

    enum PrimaryResponsibility { RESPONSIBLE_ATTORNEY, LEGAL_ASSISTANT }
    record PrimaryChange(int tenantId, int actorUserId, long caseId, PrimaryResponsibility responsibility,
                         Integer userId, Integer expectedUserId) {
        public PrimaryChange {
            java.util.Objects.requireNonNull(responsibility);
            if (tenantId <= 0 || actorUserId <= 0 || caseId <= 0 || (userId != null && userId <= 0))
                throw new IllegalArgumentException("Invalid responsibility context.");
            if (userId == null && responsibility == PrimaryResponsibility.RESPONSIBLE_ATTORNEY
                    && (expectedUserId == null || expectedUserId <= 0))
                throw new IllegalArgumentException("Choose an attorney or reload the current assignment before clearing it.");
        }
    }
    default void changePrimary(PrimaryChange change) { throw unsupportedCaseLinkOperation("changePrimary"); }

    record CaseTeamUpdateCommand(int tenantId, int actorUserId, long caseId, List<CaseTeamUpdateMember> members, List<CaseTeamMembershipDto> baseline) {
		public CaseTeamUpdateCommand { baseline=List.copyOf(baseline); members=members==null?List.of():List.copyOf(members); }
	}

	record CaseTeamRoleCommand(Integer id, int tenantId, int actorUserId, String name, String description, String color, int sortOrder, boolean active, byte[] rowVer) {
		public CaseTeamRoleCommand { rowVer=copyRowVer(rowVer); } @Override public byte[] rowVer(){return copyRowVer(rowVer);}
	}
	record CaseTeamRoleLifecycleCommand(int tenantId, int actorUserId, int id, byte[] rowVer) {
		public CaseTeamRoleLifecycleCommand { rowVer=copyRowVer(rowVer); } @Override public byte[] rowVer(){return copyRowVer(rowVer);}
	}

	record CaseDateTypeCommand(Integer id, int shaleClientId, int actorUserId, String systemKey, String name, String description, String calendarCategory, String color, boolean supportsTime, Integer sortOrder, boolean active, byte[] expectedRowVer) { public CaseDateTypeCommand { expectedRowVer = copyRowVer(expectedRowVer); } @Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); } }
	record SetCaseDateTypeActiveCommand(int shaleClientId, int actorUserId, int id, boolean active, byte[] expectedRowVer) { public SetCaseDateTypeActiveCommand { expectedRowVer = copyRowVer(expectedRowVer); } @Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); } }
	record ResetCaseDateTypeOverrideCommand(int shaleClientId, int actorUserId, int id, byte[] expectedRowVer) { public ResetCaseDateTypeOverrideCommand { expectedRowVer = copyRowVer(expectedRowVer); } @Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); } }

	EffectiveCaseDateTypeDto createCaseDateType(CaseDateTypeCommand command);
	EffectiveCaseDateTypeDto updateCaseDateType(CaseDateTypeCommand command);
	EffectiveCaseDateTypeDto setCaseDateTypeActive(SetCaseDateTypeActiveCommand command);
	void resetCaseDateTypeOverride(ResetCaseDateTypeOverrideCommand command);

	record SaveCaseDateSemanticRoleMappingCommand(int shaleClientId, int actorUserId, String roleKey, int caseDateTypeId, Long expectedMappingId, byte[] expectedRowVer) { public SaveCaseDateSemanticRoleMappingCommand { expectedRowVer=copyRowVer(expectedRowVer); } @Override public byte[] expectedRowVer(){return copyRowVer(expectedRowVer);} }
	record ResetCaseDateSemanticRoleMappingCommand(int shaleClientId, int actorUserId, String roleKey, long mappingId, byte[] expectedRowVer) { public ResetCaseDateSemanticRoleMappingCommand { expectedRowVer=copyRowVer(expectedRowVer); } @Override public byte[] expectedRowVer(){return copyRowVer(expectedRowVer);} }

	record CreateCaseDateCommand(int shaleClientId, int actorUserId, long caseId, int caseDateTypeId, String title, LocalDateTime startsAt, LocalDateTime endsAt, boolean allDay, String notes) {
	}

	record UpdateCaseDateCommand(int shaleClientId, int actorUserId, long caseId, long caseDateId, int caseDateTypeId, String title, LocalDateTime startsAt, LocalDateTime endsAt, boolean allDay, String notes, byte[] expectedRowVer) {
		public UpdateCaseDateCommand { expectedRowVer = copyRowVer(expectedRowVer); }
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record DeleteCaseDateCommand(int shaleClientId, int actorUserId, long caseId, long caseDateId, byte[] expectedRowVer) {
		public DeleteCaseDateCommand { expectedRowVer = copyRowVer(expectedRowVer); }
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record RestoreCaseDateCommand(int shaleClientId, int actorUserId, long caseId, long caseDateId, byte[] expectedRowVer) {
		public RestoreCaseDateCommand { expectedRowVer = copyRowVer(expectedRowVer); }
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record SetFieldConfirmationPolicyCommand(int shaleClientId, int actorUserId, int caseDateTypeId,
			boolean requiresConfirmation, Integer requiredFirmWideRoleDefinitionId, Long expectedPolicyId,
			byte[] expectedPolicyRowVer) {
		public SetFieldConfirmationPolicyCommand { expectedPolicyRowVer = copyRowVer(expectedPolicyRowVer); }
		@Override public byte[] expectedPolicyRowVer() { return copyRowVer(expectedPolicyRowVer); }
	}

	record ConfirmCaseDateCommand(int shaleClientId, int actorUserId, long caseId, long caseDateId,
			long requirementId, long expectedBusinessValueRevision, byte[] expectedCaseDateRowVer,
			byte[] expectedRequirementRowVer) {
		public ConfirmCaseDateCommand { expectedCaseDateRowVer=copyRowVer(expectedCaseDateRowVer); expectedRequirementRowVer=copyRowVer(expectedRequirementRowVer); }
		@Override public byte[] expectedCaseDateRowVer(){return copyRowVer(expectedCaseDateRowVer);}
		@Override public byte[] expectedRequirementRowVer(){return copyRowVer(expectedRequirementRowVer);}
	}

	record ConfirmationRole(int id, String name) { }

	record AddCaseNoteCommand(
			long caseId,
			int shaleClientId,
			int actorUserId,
			String noteText) {
	}

	record PracticeAreaCommand(
			Integer id,
			int shaleClientId,
			String name,
			String color,
			boolean active,
			String systemKey) {
	}

	record LinkTypeCommand(
			Integer id,
			int shaleClientId,
			int actorUserId,
			String name,
			String color,
			boolean active,
			String systemKey,
			byte[] expectedRowVer) {
		public LinkTypeCommand {
			expectedRowVer = copyRowVer(expectedRowVer);
		}

		@Override
		public byte[] expectedRowVer() {
			return copyRowVer(expectedRowVer);
		}
	}

	record SetLinkTypeActiveCommand(int shaleClientId, int actorUserId, int linkTypeId, boolean active, byte[] expectedRowVer) {
		public SetLinkTypeActiveCommand {
			expectedRowVer = copyRowVer(expectedRowVer);
		}

		@Override
		public byte[] expectedRowVer() {
			return copyRowVer(expectedRowVer);
		}
	}

	record ResetLinkTypeOverrideCommand(int shaleClientId, int actorUserId, int linkTypeId) {
	}

	record CreateCaseLinkCommand(int shaleClientId, int actorUserId, long caseId, int linkTypeId, String displayName,
			String url, String description, boolean primary, String notes, Integer sortOrder) {
	}


	record CaseLinkShareDraft(int contactId, LocalDateTime sharedAt, String notes) {
	}

	record CaseLinkShareUpdate(long caseLinkShareId, int contactId, LocalDateTime sharedAt, String notes, byte[] expectedRowVer) {
		public CaseLinkShareUpdate { expectedRowVer = copyRowVer(expectedRowVer); }
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record CaseLinkShareRemoval(long caseLinkShareId, byte[] expectedRowVer) {
		public CaseLinkShareRemoval { expectedRowVer = copyRowVer(expectedRowVer); }
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record CreateCaseLinkWithSharesCommand(int shaleClientId, int actorUserId, long caseId, int linkTypeId, String displayName,
			String url, String description, boolean primary, String notes, Integer sortOrder, List<CaseLinkShareDraft> shares) {
		public CreateCaseLinkWithSharesCommand { shares = shares == null ? List.of() : List.copyOf(shares); }
		@Override public List<CaseLinkShareDraft> shares() { return shares == null ? List.of() : List.copyOf(shares); }
	}

	record UpdateCaseLinkWithSharesCommand(int shaleClientId, int actorUserId, long caseId, long caseLinkId, long externalLinkId,
			int linkTypeId, String displayName, String url, String description, Boolean primary, String notes, Integer sortOrder,
			byte[] expectedCaseLinkRowVer, byte[] expectedExternalLinkRowVer, List<CaseLinkShareDraft> shareAdds,
			List<CaseLinkShareUpdate> shareUpdates, List<CaseLinkShareRemoval> shareRemovals) {
		public UpdateCaseLinkWithSharesCommand {
			expectedCaseLinkRowVer = copyRowVer(expectedCaseLinkRowVer); expectedExternalLinkRowVer = copyRowVer(expectedExternalLinkRowVer);
			shareAdds = shareAdds == null ? List.of() : List.copyOf(shareAdds); shareUpdates = shareUpdates == null ? List.of() : List.copyOf(shareUpdates); shareRemovals = shareRemovals == null ? List.of() : List.copyOf(shareRemovals);
		}
		@Override public byte[] expectedCaseLinkRowVer() { return copyRowVer(expectedCaseLinkRowVer); }
		@Override public byte[] expectedExternalLinkRowVer() { return copyRowVer(expectedExternalLinkRowVer); }
		@Override public List<CaseLinkShareDraft> shareAdds() { return shareAdds == null ? List.of() : List.copyOf(shareAdds); }
		@Override public List<CaseLinkShareUpdate> shareUpdates() { return shareUpdates == null ? List.of() : List.copyOf(shareUpdates); }
		@Override public List<CaseLinkShareRemoval> shareRemovals() { return shareRemovals == null ? List.of() : List.copyOf(shareRemovals); }
	}

	record UpdateCaseLinkCommand(int shaleClientId, int actorUserId, long caseId, long caseLinkId, long externalLinkId,
			int linkTypeId, String displayName, String url, String description, Boolean primary, String notes, Integer sortOrder,
			byte[] expectedCaseLinkRowVer, byte[] expectedExternalLinkRowVer) {
		public UpdateCaseLinkCommand {
			expectedCaseLinkRowVer = copyRowVer(expectedCaseLinkRowVer);
			expectedExternalLinkRowVer = copyRowVer(expectedExternalLinkRowVer);
		}

		@Override
		public byte[] expectedCaseLinkRowVer() {
			return copyRowVer(expectedCaseLinkRowVer);
		}

		@Override
		public byte[] expectedExternalLinkRowVer() {
			return copyRowVer(expectedExternalLinkRowVer);
		}
	}

	record SetPrimaryCaseLinkCommand(int shaleClientId, int actorUserId, long caseId, long caseLinkId) {
	}

	record ReorderCaseLinksCommand(int shaleClientId, int actorUserId, long caseId, List<Long> orderedCaseLinkIds) {
	}


	record AddCaseLinkShareCommand(int shaleClientId, int actorUserId, long caseId, long caseLinkId, int contactId,
			LocalDateTime sharedAt, String notes) {
	}

	record UpdateCaseLinkShareCommand(int shaleClientId, int actorUserId, long caseId, long caseLinkId,
			long caseLinkShareId, int contactId, LocalDateTime sharedAt, String notes, byte[] expectedRowVer) {
		public UpdateCaseLinkShareCommand { expectedRowVer = copyRowVer(expectedRowVer); }
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record RemoveCaseLinkShareCommand(int shaleClientId, int actorUserId, long caseId, long caseLinkId,
			long caseLinkShareId, byte[] expectedRowVer) {
		public RemoveCaseLinkShareCommand { expectedRowVer = copyRowVer(expectedRowVer); }
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record DeleteCaseLinkCommand(int shaleClientId, int actorUserId, long caseId, long caseLinkId, byte[] expectedCaseLinkRowVer) {
		public DeleteCaseLinkCommand {
			expectedCaseLinkRowVer = copyRowVer(expectedCaseLinkRowVer);
		}

		@Override
		public byte[] expectedCaseLinkRowVer() {
			return copyRowVer(expectedCaseLinkRowVer);
		}
	}

	private static UnsupportedOperationException unsupportedCaseLinkOperation(String methodName) {
		return new UnsupportedOperationException(methodName + " requires an explicit CaseServicePort implementation; missing Case Link delegation must not mimic an empty or successful result.");
	}

	private static byte[] copyRowVer(byte[] rowVer) {
		return rowVer == null ? null : Arrays.copyOf(rowVer, rowVer.length);
	}

	record CaseStatusCommand(
			Integer id,
			int shaleClientId,
			String name,
			boolean closed,
			Integer sortOrder,
			String color,
			String lifecycleKey,
			String systemKey) {
	}

	record StatusLifecycleCommand(int shaleClientId, int actorUserId, int statusId) { }

	record UpdateCaseStatusCommand(
			long caseId,
			int shaleClientId,
			int actorUserId,
			int statusId) {
	}

	record UpdateCaseAssignmentCommand(
			long caseId,
			int shaleClientId,
			int actorUserId,
			int practiceAreaId,
			int responsibleAttorneyUserId) {
	}

	record UpdateCaseCoreDetailsCommand(
			long caseId,
			int shaleClientId,
			int actorUserId,
			String caseName,
			String caseNumber,
			String description,
			String summary,
			byte[] expectedRowVer,
			com.shale.core.model.CaseDateAggregateCommand caseDates) {
	}

	record CreateCaseCommand(
			int shaleClientId,
			int actorUserId,
			String caseName,
			String caseNumber,
			int practiceAreaId,
			int responsibleAttorneyUserId,
			List<CreateMappedCaseDate> caseDates,
			String summary,
			String description) {
		public CreateCaseCommand { caseDates = caseDates == null ? List.of() : List.copyOf(caseDates); }
	}

	/** Stable identity and lossless value for an authoritative mapped Case Date. */
	record CreateMappedCaseDate(String systemKey, Integer caseDateTypeId,
			java.time.LocalDateTime startsAt, java.time.LocalDateTime endsAt, boolean allDay) {}

	record ReplaceCaseOverviewDateConfigurationCommand(int shaleClientId, int actorUserId, long caseId,
			List<Integer> orderedCaseDateTypeIds, byte[] expectedRowVer) {
		public ReplaceCaseOverviewDateConfigurationCommand {
			orderedCaseDateTypeIds = orderedCaseDateTypeIds == null ? List.of() : List.copyOf(orderedCaseDateTypeIds);
			expectedRowVer = copyRowVer(expectedRowVer);
		}
		@Override public byte[] expectedRowVer() { return copyRowVer(expectedRowVer); }
	}

	record ReplaceCaseDatePresentationConfigurationCommand(int shaleClientId, int actorUserId,
			com.shale.core.model.CaseDatePresentationPurpose purpose, List<String> orderedSelectionIdentities,
			byte[] expectedRowVer) {
		public ReplaceCaseDatePresentationConfigurationCommand {
			orderedSelectionIdentities=orderedSelectionIdentities==null?List.of():List.copyOf(orderedSelectionIdentities);
			expectedRowVer=copyRowVer(expectedRowVer);
		}
		@Override public byte[] expectedRowVer(){return copyRowVer(expectedRowVer);}
	}

	record UpdateIntakeTakenByCommand(int shaleClientId, int actorUserId, long caseId,
			Integer intakeTakenByUserId, byte[] expectedCaseRowVer) {
		public UpdateIntakeTakenByCommand { expectedCaseRowVer = copyRowVer(expectedCaseRowVer); }
		@Override public byte[] expectedCaseRowVer() { return copyRowVer(expectedCaseRowVer); }
	}

	record IntakeTakenByMutationResult(long caseId, Integer intakeTakenByUserId,
			String intakeTakenByDisplayName, byte[] caseRowVer, boolean changed) {
		public IntakeTakenByMutationResult { caseRowVer = copyRowVer(caseRowVer); }
		@Override public byte[] caseRowVer() { return copyRowVer(caseRowVer); }
	}

	record UpdateCaseOverviewCommand(int shaleClientId, int actorUserId, long caseId,
			List<Integer> orderedCaseDateTypeIds, Integer intakeTakenByUserId,
			byte[] expectedConfigurationRowVer, byte[] expectedCaseRowVer,
			boolean layoutChanged, boolean intakeTakenByChanged) {
		public UpdateCaseOverviewCommand {
			orderedCaseDateTypeIds = orderedCaseDateTypeIds == null ? List.of() : List.copyOf(orderedCaseDateTypeIds);
			expectedConfigurationRowVer = copyRowVer(expectedConfigurationRowVer);
			expectedCaseRowVer = copyRowVer(expectedCaseRowVer);
		}
		@Override public byte[] expectedConfigurationRowVer() { return copyRowVer(expectedConfigurationRowVer); }
		@Override public byte[] expectedCaseRowVer() { return copyRowVer(expectedCaseRowVer); }
	}

	record CaseOverviewMutationResult(CaseOverviewAdministrationDto overview, boolean changed,
			boolean layoutChanged, boolean intakeTakenByChanged) {}
}
