package com.shale.contracts;

import java.util.*;
import java.time.*;
import com.shale.core.model.*;
import com.shale.core.dto.*;
import com.shale.core.service.FormConfigurationServicePort;
import com.shale.contracts.CaseRecords.*;
import com.shale.contracts.CaseSummaryRecords.*;

/** Workspace operations. Actor and firm come from the authenticated request. */
public interface CaseManagement extends FormConfigurationServicePort {
    record Query(int page, int size, GridOrder order, String text, GridStatusMode mode, Set<Integer> statuses) {}
    record Cards(List<Long> ids) {}
    record Dates(Map<Long,List<SelectedCaseDateOccurrenceDto>> entries) {}
    record Number(String value) {}
    record Note(long id, String text) {}
    record Match(String name) {}
    record Submit(Long mergeId, NewIntakeCreateRequest intake) {}
    record Defaults(List<PartyRoleRow> roles, List<PartySideRow> sides, List<PracticeAreaRow> areas,
            List<OrganizationRows.OrganizationTypeRow> types, int intakeType) {}
    GridPage grid(Query query);
    long count(Query query);
    List<CaseGridRow> export(Query query);
    Dates dates(Cards cards);
    String number(long id);
    void note(Note note);
    List<StatusRow> statuses();
    Defaults defaults();
    List<SelectableContactRow> contacts();
    List<SelectableOrganizationRow> organizations();
    List<IntakeDuplicateCase> duplicates(String name);
    long submit(Submit command);
    record Detail(long caseId,
			String caseNumber, String caseName, String description, String caseStatus,
			String responsibleAttorney, Integer responsibleAttorneyId, Integer practiceAreaId,
			LocalDate callerDate, String callerTime, LocalDate acceptedDate, LocalDate closedDate,
			LocalDate deniedDate, LocalDate dateOfMedicalNegligence,
			LocalDate dateMedicalNegligenceWasDiscovered, LocalDate dateOfInjury,
			LocalDate statuteOfLimitations, LocalDate tortNoticeDeadline, LocalDate discoveryDeadline,
			String clientEstate, String officePrinterCode, Boolean medicalRecordsRequested,
			Boolean feeAgreementSigned, LocalDate dateFeeAgreementSigned,
			Boolean nonEngagementLetterSent, LocalDate dateNonEngagementLetterSent,
			Boolean acceptedChronology, Boolean acceptedConsultantExpertSearch,
			Boolean acceptedTestifyingExpertSearch, Boolean acceptedMedicalLiterature,
			String acceptedDetail, Boolean deniedChronology, String deniedDetail, String summary,
			String receivedUpdates, LocalDateTime updatedAt, byte[] rowVer,
			List<CaseDetailDto.RelatedContactDto> relatedContacts, List<CaseStatusHistoryDto> statusHistory,
			Integer intakeTakenByUserId, String intakeTakenByDisplayName) {
        public static Detail from(CaseDetailDto d) {
            return new Detail(d.getCaseId(),
                    d.getCaseNumber(),
                    d.getCaseName(),
                    d.getDescription(),
                    d.getCaseStatus(),
                    d.getResponsibleAttorney(),
                    d.getResponsibleAttorneyId(),
                    d.getPracticeAreaId(),
                    d.getCallerDate(),
                    d.getCallerTime(),
                    d.getAcceptedDate(),
                    d.getClosedDate(),
                    d.getDeniedDate(),
                    d.getDateOfMedicalNegligence(),
                    d.getDateMedicalNegligenceWasDiscovered(),
                    d.getDateOfInjury(),
                    d.getStatuteOfLimitations(),
                    d.getTortNoticeDeadline(),
                    d.getDiscoveryDeadline(),
                    d.getClientEstate(),
                    d.getOfficePrinterCode(),
                    d.getMedicalRecordsRequested(),
                    d.getFeeAgreementSigned(),
                    d.getDateFeeAgreementSigned(),
                    d.getNonEngagementLetterSent(),
                    d.getDateNonEngagementLetterSent(),
                    d.getAcceptedChronology(),
                    d.getAcceptedConsultantExpertSearch(),
                    d.getAcceptedTestifyingExpertSearch(),
                    d.getAcceptedMedicalLiterature(),
                    d.getAcceptedDetail(),
                    d.getDeniedChronology(),
                    d.getDeniedDetail(),
                    d.getSummary(),
                    d.getReceivedUpdates(),
                    d.getUpdatedAt(),
                    d.getRowVer(),
                    d.getRelatedContacts(),
                    d.getStatusHistory(),
                    d.getIntakeTakenByUserId(),
                    d.getIntakeTakenByDisplayName());
        }
        public CaseDetailDto dto() {
            return new CaseDetailDto(caseId, caseNumber, caseName, description, caseStatus, responsibleAttorney, responsibleAttorneyId, practiceAreaId, callerDate, callerTime, acceptedDate, closedDate, deniedDate, dateOfMedicalNegligence, dateMedicalNegligenceWasDiscovered, dateOfInjury, statuteOfLimitations, tortNoticeDeadline, discoveryDeadline, clientEstate, officePrinterCode, medicalRecordsRequested, feeAgreementSigned, dateFeeAgreementSigned, nonEngagementLetterSent, dateNonEngagementLetterSent, acceptedChronology, acceptedConsultantExpertSearch, acceptedTestifyingExpertSearch, acceptedMedicalLiterature, acceptedDetail, deniedChronology, deniedDetail, summary, receivedUpdates, updatedAt, rowVer, relatedContacts, statusHistory, intakeTakenByUserId, intakeTakenByDisplayName);
        }
    }
    record Edit(long caseId,
            Integer baselinePrimaryStatusId,
            Integer primaryStatusId,
            String name,
            String caseNumber,
            Integer practiceAreaId,
            String description,
            LocalDate acceptedDate,
            LocalDate closedDate,
            LocalDate deniedDate,
            String clientEstate,
            String officePrinterCode,
            Boolean medicalRecordsRequested,
            Boolean feeAgreementSigned,
            Boolean nonEngagementLetterSent,
            Boolean acceptedChronology,
            Boolean acceptedConsultantExpertSearch,
            Boolean acceptedTestifyingExpertSearch,
            Boolean acceptedMedicalLiterature,
            String acceptedDetail,
            Boolean deniedChronology,
            String deniedDetail,
            String summary,
            String receivedUpdates,
            byte[] expectedRowVer) {}
    record Delete(long id, byte[] version) {}
    Detail detail(long id);
    Detail edit(Edit q);
    void delete(Delete q);

    record Entry(LocalDateTime createdAt,String author,String body) {}
    record Summary(
            String caseName,
            String statusName,
            String practiceAreaName,
            String callerName,
            String callerPhone,
            String callerAddress,
            String callerEmail,
            String clientName,
            String clientPhone,
            String clientAddress,
            String clientEmail,
            LocalDate incidentDate,
            LocalDate solDate,
            LocalDate acceptedDate,
            LocalDate deniedDate,
            LocalDate closedDate,
            String description,
            String summary,
            List<Entry> updates) {}
    Summary summary(int caseId);

    boolean restore(Delete command);
    Set<String> confirmations();
    record Rows<T>(List<T> items) {}
    record Total(long value) {}
    List<CaseRecords.UserRow> intakeUsers(long caseId);

    // Preserve intent explicitly. A missing value must never be interpreted as a clear.
    enum Intent { UNCHANGED, CREATE, UPDATE, CLEAR }
    record DateChange(Intent intent, Long occurrenceId, byte[] version, CompatibilityCaseDateMutation.Value value) {
        public static DateChange from(CompatibilityCaseDateMutation mutation) {
            return switch(mutation) {
                case CompatibilityCaseDateMutation.Unchanged v -> new DateChange(Intent.UNCHANGED,null,null,null);
                case CompatibilityCaseDateMutation.Create v -> new DateChange(Intent.CREATE,null,
                        v.expectedAbsent().observedCaseRowVer(),v.value());
                case CompatibilityCaseDateMutation.Update v -> new DateChange(Intent.UPDATE,v.occurrenceId(),
                        v.expectedRowVer(),v.value());
                case CompatibilityCaseDateMutation.Clear v -> new DateChange(Intent.CLEAR,v.occurrenceId(),
                        v.expectedRowVer(),null);
            };
        }
        public CompatibilityCaseDateMutation mutation(MigratedCaseDateKey key) {
            if(intent==null || (intent==Intent.CREATE || intent==Intent.UPDATE)!=(value!=null)
                    || (intent==Intent.CLEAR || intent==Intent.UPDATE)!=(occurrenceId!=null)
                    || (intent==Intent.UNCHANGED)!=(version==null)) throw new IllegalArgumentException();
            return switch(intent) {
                case UNCHANGED -> new CompatibilityCaseDateMutation.Unchanged(key);
                case CREATE -> new CompatibilityCaseDateMutation.Create(key,
                        new CompatibilityCaseDateMutation.ExpectedAbsent(version),value);
                case UPDATE -> new CompatibilityCaseDateMutation.Update(key,occurrenceId,version,value);
                case CLEAR -> new CompatibilityCaseDateMutation.Clear(key,occurrenceId,version);
            };
        }
    }

    record DateEdit(long caseId, byte[] version, Map<MigratedCaseDateKey,DateChange> changes) {
        public static DateEdit from(CaseDateAggregateCommand q) {
            var changes=new EnumMap<MigratedCaseDateKey,DateChange>(MigratedCaseDateKey.class);
            q.dates().forEach((key,intent)->changes.put(key,DateChange.from(intent)));
            return new DateEdit(q.caseId(),q.expectedCaseRowVer(),changes);
        }
        public CaseDateAggregateCommand command(int tenant,int actor) {
            var dates=new EnumMap<MigratedCaseDateKey,CompatibilityCaseDateMutation>(MigratedCaseDateKey.class);
            changes.forEach((key,value)->dates.put(key,value.mutation(key)));
            return new CaseDateAggregateCommand(tenant,actor,caseId,version,dates);
        }
    }
}
