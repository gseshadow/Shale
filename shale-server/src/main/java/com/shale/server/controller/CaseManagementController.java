package com.shale.server.controller;

import com.shale.core.dto.*;
import com.shale.core.model.*;
import com.shale.core.service.CaseServicePort.*;
import com.shale.data.dao.*;
import com.shale.data.dao.CaseManagement.*;
import com.shale.data.dao.Directory.Receipt;
import com.shale.data.service.adapter.CaseServiceAdapter;
import com.shale.server.controller.DirectoryController.Unit;
import java.sql.SQLException;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workspace/directory/management")
public final class CaseManagementController {
    private final DirectoryController directory;

    public CaseManagementController(DirectoryController directory) {
        this.directory=directory;
    }


    private static CaseSummaryDao summaries(Unit u, Query q) {
        if(q.page()<0 || q.page()>1000000 || q.size()<1 || q.size()>100 || q.statuses()==null
                || q.statuses().size()>2000 || q.mode()==null || q.order()==null)
            throw new IllegalArgumentException();
        return new CaseSummaryDao(u.local);
    }

    @PostMapping("/grid")
    public ResponseEntity<CaseSummaryDao.GridPage> grid(@RequestBody Query q) {
        return directory.run(u -> summaries(u,q).findActiveGridPage(u.tenant,q.page(),q.size(),
                q.order(),q.text(),q.mode(),q.statuses(),null));
    }

    @PostMapping("/count")
    public ResponseEntity<Total> count(@RequestBody Query q) {
        return directory.run(u -> new Total(summaries(u,q).countActiveGrid(u.tenant,q.text(),q.mode(),q.statuses())));
    }

    @PostMapping("/export")
    public ResponseEntity<Rows<CaseSummaryDao.CaseGridRow>> export(@RequestBody Query q) {
        return directory.run(u -> {
            var rows=summaries(u,q).listActiveGridForExport(u.tenant,q.order(),q.text(),q.mode(),q.statuses());
            new AuditLogDao(u.local).appendPhiWriteAudit(u.actor,1,null,"Case.Export",4,
                    "action=READ;screen=Cases.Export",null);
            return new Rows<>(rows);
        });
    }

    @PostMapping("/dates")
    public ResponseEntity<Dates> dates(@RequestBody Cards q) {
        return directory.run(u -> {
            if(q.ids().size()>100) throw new IllegalArgumentException();
            return new Dates(new CaseSummaryDao(u.local).resolveCardDates(q.ids(),u.tenant,u.actor));
        });
    }

    @GetMapping("/number/{id}")
    public ResponseEntity<CaseManagement.Number> number(@PathVariable("id") int id) {
        return directory.run(u -> {
            CaseProfileController.authorize(u.c,id,u.tenant,u.actor,false);
            return new CaseManagement.Number(new CaseDao(u.local).getDetail(id).getCaseNumber());
        });
    }

    @PostMapping("/note/{key}")
    public ResponseEntity<Receipt> note(@PathVariable("key") UUID key,@RequestBody Note q) {
        return directory.write(key,"case-grid-note",q,false,u -> {
            int id=Math.toIntExact(q.id());
            CaseProfileController.authorize(u.c,id,u.tenant,u.actor,false);
            if(q.text()==null || q.text().isBlank()) throw new IllegalArgumentException();
            new CaseDao(u.local).addCaseNote(id,u.tenant,q.text(),u.actor);
            return id;
        });
    }

    @GetMapping("/statuses")
    public ResponseEntity<Rows<CaseDao.StatusRow>> statuses() {
        return directory.run(u -> new Rows<>(new CaseDao(u.local).listStatusesForTenant(u.tenant)));
    }

    @GetMapping("/defaults")
    public ResponseEntity<Defaults> defaults() {
        return directory.run(u -> {
            var dao=new CaseDao(u.local);
            return new Defaults(dao.listPartyRoles(),dao.listPartySides(),dao.listPracticeAreasForTenant(u.tenant),
                    u.firms.findOrganizationTypes(),new CaseServiceAdapter(dao)
                    .resolveEffectiveCaseDateTypeId(u.tenant,u.actor,CaseDateSemanticRole.INTAKE));
        });
    }

    @GetMapping("/contacts")
    public ResponseEntity<Rows<CaseDao.SelectableContactRow>> contacts() {
        return directory.run(u -> new Rows<>(new CaseDao(u.local).findSelectableContactsForTenant()));
    }

    @GetMapping("/organizations")
    public ResponseEntity<Rows<CaseDao.SelectableOrganizationRow>> organizations() {
        return directory.run(u -> new Rows<>(new CaseDao(u.local).findSelectableOrganizationsForTenant()));
    }

    @GetMapping("/form")
    public ResponseEntity<FormConfigurationDto> form() {
        return directory.run(u -> new FormConfigurationDao(u.local).load(u.tenant,u.actor,"NEW_INTAKE"));
    }

    @PostMapping("/form/{key}")
    public ResponseEntity<Receipt> replace(@PathVariable("key") UUID key,@RequestBody com.shale.core.service.FormConfigurationServicePort.ReplaceCommand q) {
        return directory.write(key,"intake-form",q,true,u -> {
            new FormConfigurationDao(u.local).replace(new com.shale.core.service.FormConfigurationServicePort.ReplaceCommand(u.tenant,u.actor,"NEW_INTAKE",
                    q.sections(),q.expectedRowVer()));
            return u.actor;
        });
    }

    @PostMapping("/duplicates")
    public ResponseEntity<Rows<CaseDao.IntakeDuplicateCase>> duplicates(@RequestBody Match q) {
        return directory.run(u -> new Rows<>(new CaseDao(u.local).findIntakeDuplicateCases(u.tenant,q.name())));
    }

    @PostMapping("/submit/{key}")
    public ResponseEntity<Receipt> submit(@PathVariable("key") UUID key,@RequestBody Submit q) {
        return directory.write(key,"case-intake",q,false,u -> {
            var r=q.intake();
            if(r.shaleClientId()!=u.tenant || !Objects.equals(r.createdByUserId(),u.actor))
                throw new SecurityException();
            var dao=new CaseDao(u.local);
            if(r.caseName()==null || r.caseName().isBlank() || r.clientFirstName()==null || r.clientFirstName().isBlank()
                    || r.clientLastName()==null || r.clientLastName().isBlank() || r.intakeTime()==null
                    || (!r.callerIsClient() && (r.callerFirstName()==null || r.callerFirstName().isBlank()
                            || r.callerLastName()==null || r.callerLastName().isBlank()))
                    || dao.listPracticeAreasForTenant(u.tenant).stream().noneMatch(v->v.id()==r.practiceAreaId())
                    || dao.listStatusesForTenant(u.tenant).stream().noneMatch(v->v.id()==r.statusId()))
                throw new IllegalArgumentException();
            if(q.mergeId()!=null) {
                CaseProfileController.authorize(u.c,Math.toIntExact(q.mergeId()),u.tenant,u.actor,true);
                var original=dao.getDetail(q.mergeId());
                if((original.getDescription()==null || original.getDescription().isBlank())
                        && r.description()!=null && !r.description().isBlank()
                        && !UserDao.mayEditOverview(u.c,u.tenant,u.actor)) throw new SecurityException();
                if(dao.findIntakeDuplicateCases(u.tenant,r.caseName()).stream()
                        .noneMatch(row -> row.caseId()==q.mergeId())) throw new IllegalArgumentException();
            }
            var saved=q.mergeId()==null ? dao.createIntake(r) : dao.mergeIntake(q.mergeId(),r);
            return Math.toIntExact(saved.caseId());
        });
    }

    private static CaseDao access(Unit u,long id,boolean write) throws SQLException {
        CaseProfileController.authorize(u.c,Math.toIntExact(id),u.tenant,u.actor,write);
        return new CaseDao(u.local);
    }

    @GetMapping("/detail/{id}")
    public ResponseEntity<Detail> detail(@PathVariable("id") int id) {
        return directory.run(u -> {
            var d=access(u,id,false).getDetail(id);
            new AuditLogDao(u.local).appendPhiWriteAudit(u.actor,1,(long)id,"Case.Detail.Read",4,
                    "action=READ;screen=Case.Detail",null);
            return Detail.from(d);
        });
    }

    @PostMapping("/delete/{key}")
    public ResponseEntity<Receipt> delete(@PathVariable("key") UUID key,@RequestBody Delete q) {
        return directory.write(key,"case-delete",q,false,u -> {
            requireLifecycle(u);
            var dao=access(u,q.id(),true);
            if(q.version()==null || !Arrays.equals(q.version(),dao.profileFields(u.c,q.id()).getRowVer())
                    || !dao.softDeleteCase(q.id(),u.tenant)) throw conflict();
            return Math.toIntExact(q.id());
        });
    }

    private static org.springframework.web.server.ResponseStatusException conflict() {
        return new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
    }

    @PostMapping("/edit/{key}")
    public ResponseEntity<Receipt> edit(@PathVariable("key") UUID key,@RequestBody Edit request) {
        return directory.write(key,"case-details",request,false,u -> {
            long id=request.caseId();
            var dao=access(u,id,true);
            var before=dao.getOverview(id);
            var original=dao.getDetail(id);
            if(request.expectedRowVer()==null || !Arrays.equals(request.expectedRowVer(),original.getRowVer())
                    || !Objects.equals(request.baselinePrimaryStatusId(),before.getPrimaryStatusId())) throw conflict();
            if(request.name()==null || request.name().isBlank()) throw new IllegalArgumentException();
            var changeStatus=!Objects.equals(request.primaryStatusId(),before.getPrimaryStatusId());
            if(!Objects.equals(original.getPracticeAreaId(),request.practiceAreaId()) && request.practiceAreaId()!=null
                    && dao.listPracticeAreasForTenant(u.tenant).stream().noneMatch(v->v.id()==request.practiceAreaId()))
                throw new IllegalArgumentException();
            if((changeStatus || !Objects.equals(original.getPracticeAreaId(),request.practiceAreaId())
                    || !Objects.equals(original.getCaseName(),request.name())
                    || !Objects.equals(original.getCaseNumber(),request.caseNumber())
                    || !Objects.equals(original.getDescription(),request.description()))
                    && !UserDao.mayEditOverview(u.c,u.tenant,u.actor)) throw new SecurityException();
            var updated=dao.updateCaseDetailsNonMigrated(
            request.caseId(),
            u.tenant,
            request.name(),
            request.caseNumber(),
            request.practiceAreaId(),
            request.description(),
            request.acceptedDate(),
            request.closedDate(),
            request.deniedDate(),
            request.clientEstate(),
            request.officePrinterCode(),
            request.medicalRecordsRequested(),
            request.feeAgreementSigned(),
            request.nonEngagementLetterSent(),
            request.acceptedChronology(),
            request.acceptedConsultantExpertSearch(),
            request.acceptedTestifyingExpertSearch(),
            request.acceptedMedicalLiterature(),
            request.acceptedDetail(),
            request.deniedChronology(),
            request.deniedDetail(),
            request.summary(),
            request.receivedUpdates(),
            request.expectedRowVer(),
            u.actor);
            if(updated==null) throw conflict();
            if(changeStatus) {
                var status=dao.listStatusesForTenant(u.tenant).stream()
                        .filter(row -> Objects.equals(row.id(),request.primaryStatusId())).findFirst().orElseThrow();
                dao.setPrimaryStatus(id,status.id(),null);
                dao.addCaseTimelineEvent(Math.toIntExact(id),u.tenant,CaseDao.CaseTimelineEventTypes.STATUS_CHANGED,
                        u.actor,"Status changed","from "+before.getCaseStatus()+" to "+status.name());
            }
            return Math.toIntExact(id);
        });
    }


    @GetMapping("/listCaseLinks/{id}")
    public ResponseEntity<Rows<CaseLinkDto>> listCaseLinks(@PathVariable("id") int id) {
        return directory.run(u -> {
            return new Rows<>(new CaseServiceAdapter(access(u,id,false)).listCaseLinks(id,u.tenant));
        });
    }

    @GetMapping("/listCaseLinkShareCaseContacts/{id}")
    public ResponseEntity<Rows<CaseLinkContactOptionDto>> listCaseLinkShareCaseContacts(@PathVariable("id") int id) {
        return directory.run(u -> {
            return new Rows<>(new CaseServiceAdapter(access(u,id,false)).listCaseLinkShareCaseContacts(id,u.tenant));
        });
    }

    @GetMapping("/listCaseLinkShareContacts")
    public ResponseEntity<Rows<CaseLinkContactOptionDto>> listCaseLinkShareContacts() {
        return directory.run(u -> {
            return new Rows<>(new CaseServiceAdapter(new CaseDao(u.local)).listCaseLinkShareContacts(u.tenant));
        });
    }

    @GetMapping("/listLinkTypes")
    public ResponseEntity<Rows<LinkTypeDto>> listLinkTypes() {
        return directory.run(u -> {
            return new Rows<>(new CaseServiceAdapter(new CaseDao(u.local)).listLinkTypes(u.tenant,false));
        });
    }

    @GetMapping("/listLinkTypesForAdministration")
    public ResponseEntity<Rows<LinkTypeDto>> listLinkTypesForAdministration() {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new Rows<>(new CaseServiceAdapter(new CaseDao(u.local)).listLinkTypesForAdministration(u.tenant,u.actor));
        });
    }

    @GetMapping("/loadMigratedCompatibilityDateSnapshot/{id}")
    public ResponseEntity<CaseDateAggregateResult> loadMigratedCompatibilityDateSnapshot(@PathVariable("id") int id) {
        return directory.run(u -> {
            return new CaseServiceAdapter(access(u,id,false)).loadMigratedCompatibilityDateSnapshot(id,u.tenant,u.actor);
        });
    }

    @PostMapping("/createCaseLinkWithShares/{key}")
    public ResponseEntity<Receipt> createCaseLinkWithShares(@PathVariable("key") UUID key,@RequestBody CreateCaseLinkWithSharesCommand q) {
        return directory.write(key,"createCaseLinkWithShares",q,false,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(access(u,q.caseId(),true));
            return Math.toIntExact(service.createCaseLinkWithShares(q).caseLinkId());
        });
    }

    @PostMapping("/updateCaseLinkWithShares/{key}")
    public ResponseEntity<Receipt> updateCaseLinkWithShares(@PathVariable("key") UUID key,@RequestBody UpdateCaseLinkWithSharesCommand q) {
        return directory.write(key,"updateCaseLinkWithShares",q,false,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(access(u,q.caseId(),true));
            return Math.toIntExact(service.updateCaseLinkWithShares(q).caseLinkId());
        });
    }

    @PostMapping("/setPrimaryCaseLink/{key}")
    public ResponseEntity<Receipt> setPrimaryCaseLink(@PathVariable("key") UUID key,@RequestBody SetPrimaryCaseLinkCommand q) {
        return directory.write(key,"setPrimaryCaseLink",q,false,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(access(u,q.caseId(),true));
            return Math.toIntExact(service.setPrimaryCaseLink(q).caseLinkId());
        });
    }

    @PostMapping("/deleteCaseLink/{key}")
    public ResponseEntity<Receipt> deleteCaseLink(@PathVariable("key") UUID key,@RequestBody DeleteCaseLinkCommand q) {
        return directory.write(key,"deleteCaseLink",q,false,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(access(u,q.caseId(),true));
            service.deleteCaseLink(q);
            return u.actor;
        });
    }

    @PostMapping("/reorderCaseLinks/{key}")
    public ResponseEntity<Receipt> reorderCaseLinks(@PathVariable("key") UUID key,@RequestBody ReorderCaseLinksCommand q) {
        return directory.write(key,"reorderCaseLinks",q,false,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(access(u,q.caseId(),true));
            service.reorderCaseLinks(q);
            return Math.toIntExact(q.caseId());
        });
    }

    @PostMapping("/mutateMigratedCompatibilityDates/{key}")
    public ResponseEntity<Receipt> mutateMigratedCompatibilityDates(@PathVariable("key") UUID key,@RequestBody CaseDateAggregateCommand q) {
        return directory.write(key,"mutateMigratedCompatibilityDates",q,false,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(access(u,q.caseId(),true));
            var result=service.mutateMigratedCompatibilityDates(q);
            if(!result.conflicts().isEmpty()) throw conflict();
            return Math.toIntExact(q.caseId());
        });
    }

    @PostMapping("/createLinkType/{key}")
    public ResponseEntity<Receipt> createLinkType(@PathVariable("key") UUID key,@RequestBody LinkTypeCommand q) {
        return directory.write(key,"createLinkType",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return service.createLinkType(q).id();
        });
    }

    @PostMapping("/updateLinkType/{key}")
    public ResponseEntity<Receipt> updateLinkType(@PathVariable("key") UUID key,@RequestBody LinkTypeCommand q) {
        return directory.write(key,"updateLinkType",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return service.updateLinkType(q).id();
        });
    }

    @PostMapping("/setLinkTypeActive/{key}")
    public ResponseEntity<Receipt> setLinkTypeActive(@PathVariable("key") UUID key,@RequestBody SetLinkTypeActiveCommand q) {
        return directory.write(key,"setLinkTypeActive",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return service.setLinkTypeActive(q).id();
        });
    }

    @PostMapping("/resetLinkTypeOverride/{key}")
    public ResponseEntity<Receipt> resetLinkTypeOverride(@PathVariable("key") UUID key,@RequestBody ResetLinkTypeOverrideCommand q) {
        return directory.write(key,"resetLinkTypeOverride",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            service.resetLinkTypeOverride(q);
            return u.actor;
        });
    }

    @GetMapping("/summary/{id}")
    public ResponseEntity<Summary> summary(@PathVariable("id") int id) {
        return directory.run(u -> {
            var dao=access(u,id,false);
            new AuditLogDao(u.local).appendPhiWriteAudit(u.actor,1,(long)id,"Case.Export",4,
                    "action=READ;screen=Case.Summary",null);
            return project(u,dao,id,u.tenant);
        });
    }

    private Summary project(Unit u,CaseDao caseDao,int caseId,int shaleClientId) {
        CaseSummaryDao.DocumentCaseRow documentCase = new CaseSummaryDao(u.local).findActiveForDocuments(shaleClientId, caseId);
        if (documentCase == null) throw new IllegalStateException("Case is unavailable for document generation");
        var summary = documentCase.summary();
        CaseOverviewDto overview = caseDao.getOverview(caseId);
        CaseDetailDto detail = caseDao.getDetail(caseId);
        if (overview == null || detail == null) throw new IllegalStateException("Case not found for id=" + caseId);

        ContactDao.ContactDetailRow caller = loadContact(u,overview.getPrimaryCallerContactId(), shaleClientId);
        ContactDao.ContactDetailRow client = loadContact(u,overview.getPrimaryClientContactId(), shaleClientId);

        List<Entry> updates = caseDao.listCaseUpdates(caseId).stream()
                .sorted(Comparator
                        .comparing(CaseUpdateDto::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparingLong(CaseUpdateDto::getId))
                .map(this::toUpdateEntry)
                .toList();

        return new Summary(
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

    private ContactDao.ContactDetailRow loadContact(Unit u,Integer contactId, int shaleClientId) {
        if (contactId == null || contactId <= 0) {
            return null;
        }
        return new ContactDao(u.local).findById(contactId, shaleClientId);
    }

    private String coalesceName(String preferredName, ContactDao.ContactDetailRow detail) {
        if (preferredName != null && !preferredName.isBlank()) {
            return preferredName;
        }
        if (detail == null) {
            return "";
        }
        return detail.displayName();
    }

    private Entry toUpdateEntry(CaseUpdateDto dto) {
        return new Entry(dto.getCreatedAt(), dto.getCreatedByDisplayName(), dto.getNoteText());
    }


    private static void requireLifecycle(Unit u) throws SQLException {
        if(u.admin) return;
        try(var q=u.c.prepareStatement("SELECT is_attorney FROM dbo.Users WITH(HOLDLOCK) WHERE ShaleClientId=? AND Id=?")) {
            q.setInt(1,u.tenant);
            q.setInt(2,u.actor);
            try(var rows=q.executeQuery()) {
                if(!rows.next() || !rows.getBoolean(1)) throw new SecurityException();
            }
        }
    }

    @PostMapping("/restore/{key}")
    public ResponseEntity<Receipt> restore(@PathVariable("key") UUID key,@RequestBody Delete q) {
        return directory.write(key,"case-restore",q,false,u -> {
            requireLifecycle(u);
            if(!new CaseDao(u.local).restoreCase(q.id(),u.tenant,q.version())) throw conflict();
            return Math.toIntExact(q.id());
        });
    }

    @GetMapping("/confirmations")
    public ResponseEntity<Rows<String>> confirmations() {
        return directory.run(u -> new Rows<>(new FieldConfirmationDao(u.local).listPolicies(u.tenant,u.actor)
                .stream().filter(FieldConfirmationPolicyDto::requiresConfirmation)
                .map(FieldConfirmationPolicyDto::caseDateTypePolicyKey).toList()));
    }


    @GetMapping("/intake-users/{id}")
    public ResponseEntity<Rows<CaseDao.UserRow>> intakeUsers(@PathVariable("id") int id) {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new Rows<>(access(u,id,false).listUsersForTenant(u.tenant));
        });
    }

    @GetMapping("/presentation/{id}")
    public ResponseEntity<CaseOverviewAdministrationDto> presentation(@PathVariable("id") int id) {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new CaseServiceAdapter(access(u,id,false)).getCaseOverviewAdministration(id,u.tenant,u.actor);
        });
    }

    @PostMapping("/presentation/{key}")
    public ResponseEntity<Receipt> savePresentation(@PathVariable("key") UUID key,@RequestBody UpdateCaseOverviewCommand q) {
        return directory.write(key,"case-presentation",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            new CaseServiceAdapter(access(u,q.caseId(),true)).updateCaseOverview(q);
            return Math.toIntExact(q.caseId());
        });
    }

}
