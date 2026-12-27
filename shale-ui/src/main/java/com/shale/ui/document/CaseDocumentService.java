package com.shale.ui.document;

import com.shale.contracts.*;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import com.shale.core.dto.CaseDetailDto;
import com.shale.core.dto.CaseOverviewDto;
import com.shale.core.dto.CaseUpdateDto;
import com.shale.contracts.CaseRecords;
import com.shale.contracts.CaseSummaryRecords;
import com.shale.contracts.ContactRecords;

public final class CaseDocumentService {
    private final CaseRecords caseDao;
    private com.shale.contracts.CaseManagement remote;

    public CaseDocumentService(com.shale.contracts.CaseManagement service) {
        remote=Objects.requireNonNull(service);
        caseDao=null;
        caseSummaryDao=null;
        contactDao=null;
        renderer=new CaseDocumentRenderer();
    }
    private final CaseSummaryRecords caseSummaryDao;
    private final ContactRecords contactDao;
    private final CaseDocumentRenderer renderer;

    public CaseDocumentService(CaseRecords caseDao, CaseSummaryRecords caseSummaryDao, ContactRecords contactDao) {
        this(caseDao, caseSummaryDao, contactDao, new CaseDocumentRenderer());
    }

    public CaseDocumentService(CaseRecords caseDao, CaseSummaryRecords caseSummaryDao, ContactRecords contactDao, CaseDocumentRenderer renderer) {
        this.caseDao = Objects.requireNonNull(caseDao, "caseDao");
        this.caseSummaryDao = Objects.requireNonNull(caseSummaryDao, "caseSummaryDao");
        this.contactDao = Objects.requireNonNull(contactDao, "contactDao");
        this.renderer = Objects.requireNonNull(renderer, "renderer");
    }

    public String generateCaseDocumentHtml(int caseId, int shaleClientId, CaseDocumentType type) {
        return renderer.render(buildCaseDocumentModel(caseId, shaleClientId, type), type, LocalDateTime.now());
    }

    public CaseDocumentModel buildCaseDocumentModel(int caseId, int shaleClientId, CaseDocumentType type) {
        if (caseId <= 0 || shaleClientId <= 0) throw new IllegalArgumentException("caseId and shaleClientId must be > 0");
        if (type != CaseDocumentType.CASE_SUMMARY) throw new IllegalArgumentException("Unsupported type: " + type);

        if(remote!=null) {
            var q=remote.summary(caseId);
            return new CaseDocumentModel(q.caseName(),
                    q.statusName(),
                    q.practiceAreaName(),
                    q.callerName(),
                    q.callerPhone(),
                    q.callerAddress(),
                    q.callerEmail(),
                    q.clientName(),
                    q.clientPhone(),
                    q.clientAddress(),
                    q.clientEmail(),
                    q.incidentDate(),
                    q.solDate(),
                    q.acceptedDate(),
                    q.deniedDate(),
                    q.closedDate(),
                    q.description(),
                    q.summary(),
                    q.updates().stream().map(e->new CaseDocumentModel.UpdateEntry(
                            e.createdAt(),e.author(),e.body())).toList());
        }
        CaseSummaryRecords.DocumentCaseRow documentCase = caseSummaryDao.findActiveForDocuments(shaleClientId, caseId);
        if (documentCase == null) throw new IllegalStateException("Case is unavailable for document generation");
        var summary = documentCase.summary();
        CaseOverviewDto overview = caseDao.getOverview(caseId);
        CaseDetailDto detail = caseDao.getDetail(caseId);
        if (overview == null || detail == null) throw new IllegalStateException("Case not found for id=" + caseId);

        ContactRecords.ContactDetailRow caller = loadContact(overview.getPrimaryCallerContactId(), shaleClientId);
        ContactRecords.ContactDetailRow client = loadContact(overview.getPrimaryClientContactId(), shaleClientId);

        List<CaseDocumentModel.UpdateEntry> updates = caseDao.listCaseUpdates(caseId).stream()
                .sorted(Comparator
                        .comparing(CaseUpdateDto::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparingLong(CaseUpdateDto::getId))
                .map(this::toUpdateEntry)
                .toList();

        return new CaseDocumentModel(
                summary.caseName(),
                summary.primaryStatusName(),
                summary.practiceAreaName(),
                coalesceName(overview.getCaller(), caller),
                caller == null ? "" : caller.phone(),
                caller == null ? "" : caller.address(),
                caller == null ? "" : caller.email(),
                coalesceName(overview.getClient(), client),
                client == null ? "" : client.phone(),
                client == null ? "" : client.address(),
                client == null ? "" : client.email(),
                documentCase.dateOfInjury(),
                documentCase.statuteOfLimitations(),
                detail.getAcceptedDate(),
                detail.getDeniedDate(),
                detail.getClosedDate(),
                overview.getDescription(),
                detail.getSummary(),
                updates);
    }

    private ContactRecords.ContactDetailRow loadContact(Integer contactId, int shaleClientId) {
        if (contactId == null || contactId <= 0) {
            return null;
        }
        return contactDao.findById(contactId, shaleClientId);
    }

    private String coalesceName(String preferredName, ContactRecords.ContactDetailRow detail) {
        if (preferredName != null && !preferredName.isBlank()) {
            return preferredName;
        }
        if (detail == null) {
            return "";
        }
        return detail.displayName();
    }

    private CaseDocumentModel.UpdateEntry toUpdateEntry(CaseUpdateDto dto) {
        return new CaseDocumentModel.UpdateEntry(dto.getCreatedAt(), dto.getCreatedByDisplayName(), dto.getNoteText());
    }
}
