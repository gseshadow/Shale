package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.core.dto.*;
import com.shale.core.service.MaterialRequestServicePort.*;
import com.shale.data.dao.*;
import com.shale.contracts.MaterialWorkspace.*;
import com.shale.contracts.Directory.Receipt;
import com.shale.data.service.adapter.MaterialRequestServiceAdapter;
import com.shale.server.controller.DirectoryController.Unit;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workspace/directory/requests")
public final class MaterialRequestsController {
    private final DirectoryController directory;

    public MaterialRequestsController(DirectoryController directory) {
        this.directory=directory;
    }

    private static MaterialRequestServiceAdapter service(Unit u,long id) throws java.sql.SQLException {
        if(id<=0 || id>Integer.MAX_VALUE) throw new IllegalArgumentException();
        CaseProfileController.authorize(u.c,(int)id,u.tenant,u.actor,false);
        return new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local),
            (field,screen,type,entity)->new AuditLogDao(u.local).appendPhiWriteAudit(
                u.actor,type.equals("Case")?1:9,entity,field,4,"action=READ;screen="+screen,null));
    }

    @GetMapping("/{id}/choices")
    public ResponseEntity<Choices> choices(@PathVariable("id") long id) {
        return directory.run(u -> {
            service(u,id);
            var cases=new CaseDao(u.local);
            return new Choices(cases.findSelectableContactsForTenant(),cases.findSelectableOrganizationsForTenant(),
                u.firms.findOrganizationTypes(),cases.listRequestedFromCaseParties(id,u.tenant));
        });
    }

    @PostMapping("/{id}/source/{key}")
    public ResponseEntity<Receipt> source(@PathVariable("id") long id,@PathVariable("key") UUID key,@RequestBody Source q) {
        return directory.write(key,"request-source",List.of(id,q),false,u -> {
            service(u,id);
            if(q.organization()==null)
                return u.people.createContact(new ContactDao.CreateContactRequest(u.tenant,null,null,q.first(),q.last(),null,null,null,null,null,false,false));
            return u.firms.create(new OrganizationDao.OrganizationCreateRequest(u.tenant,q.type(),q.organization(),null,null,null,null,null,null,null,null,null,null,null));
        });
    }

    @GetMapping("/{id}/detail/{item}")
    public ResponseEntity<MaterialRequestDetailDto> detail(@PathVariable("id") long id,@PathVariable("item") long item) {
        return directory.run(u -> service(u,id).getMaterialRequest(id,item,u.tenant,u.actor).orElseThrow(IllegalArgumentException::new));
    }

    @GetMapping("/{id}/employees")
    public ResponseEntity<Rows<TaskWorkflow.AssignableUserOption>> employees(@PathVariable("id") long id) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(new UserDao(u.local).listUsersForTenant(u.tenant).stream().map(r -> new TaskWorkflow.AssignableUserOption(r.id(),r.displayName(),r.color())).toList());
        });
    }

    @GetMapping("/{id}/links")
    public ResponseEntity<Rows<CaseLinkDto>> links(@PathVariable("id") long id) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(new CaseDao(u.local).listCaseLinks(id,u.tenant));
        });
    }

    @GetMapping("/{id}/listEffectiveMaterialTypes")
    public ResponseEntity<Rows<MaterialTypeDto>> listEffectiveMaterialTypes(@PathVariable("id") long id) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(svc.listEffectiveMaterialTypes(u.tenant));
        });
    }

    @GetMapping("/{id}/listEffectiveRequestMethods")
    public ResponseEntity<Rows<RequestMethodDto>> listEffectiveRequestMethods(@PathVariable("id") long id) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(svc.listEffectiveRequestMethods(u.tenant));
        });
    }

    @GetMapping("/{id}/listEffectiveRequestStatuses")
    public ResponseEntity<Rows<RequestStatusDto>> listEffectiveRequestStatuses(@PathVariable("id") long id) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(svc.listEffectiveRequestStatuses(u.tenant));
        });
    }

    @GetMapping("/{id}/listMaterialRequests/{deleted}")
    public ResponseEntity<Rows<MaterialRequestSummaryDto>> listMaterialRequests(@PathVariable("id") long id,@PathVariable("deleted") boolean deleted) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(svc.listMaterialRequests(id,u.tenant,deleted));
        });
    }

    @GetMapping("/{id}/listUpdates/{item}")
    public ResponseEntity<Rows<MaterialRequestUpdateDto>> listUpdates(@PathVariable("id") long id,@PathVariable("item") long item) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(svc.listUpdates(id,item,u.tenant,u.actor));
        });
    }

    @GetMapping("/{id}/listFollowUps/{item}")
    public ResponseEntity<Rows<MaterialRequestFollowUpDto>> listFollowUps(@PathVariable("id") long id,@PathVariable("item") long item) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(svc.listFollowUps(id,item,u.tenant,u.actor));
        });
    }

    @PostMapping("/{id}/listStatusHistory")
    public ResponseEntity<Rows<MaterialRequestStatusHistoryDto>> listStatusHistory(@PathVariable("id") long id,@RequestBody List<Long> ids) {
        return directory.run(u -> {
            var svc=service(u,id);
            return new Rows<>(svc.listStatusHistory(id,ids,u.tenant));
        });
    }

    @PostMapping("/{id}/create/{key}")
    public ResponseEntity<Receipt> createMaterialRequest(@PathVariable("id") long id,@PathVariable("key") UUID key,@RequestBody CreateMaterialRequestCommand q) {
        return directory.write(key,"request-create",q,false,u -> {
            if(id!=q.caseId()) throw new IllegalArgumentException();
            var svc=service(u,id);
            return Math.toIntExact(svc.createMaterialRequest(new CreateMaterialRequestCommand(u.tenant,u.actor,q.caseId(),q.materialTypeId(),
                q.title(),q.description(),q.requestedFromContactId(),q.requestedFromOrganizationId(),
                q.requestedFromText(),q.requestMethod(),q.status(),q.requestedByUserId(),
                q.assignedToUserId(),q.requestedAt(),q.requestedRangeStartDate(),q.requestedRangeEndDate(),
                q.expectedResponseDate(),q.nextFollowUpAt(),q.followUpIntervalDays())).id());
        });
    }

    @PostMapping("/{id}/edit/{key}")
    public ResponseEntity<Receipt> updateMaterialRequest(@PathVariable("id") long id,@PathVariable("key") UUID key,@RequestBody UpdateMaterialRequestCommand q) {
        return directory.write(key,"request-edit",q,false,u -> {
            if(id!=q.caseId()) throw new IllegalArgumentException();
            var svc=service(u,id);
            return Math.toIntExact(svc.updateMaterialRequest(new UpdateMaterialRequestCommand(u.tenant,u.actor,q.caseId(),q.materialRequestId(),
                q.materialTypeId(),q.title(),q.description(),q.requestedFromContactId(),
                q.requestedFromOrganizationId(),q.requestedFromText(),q.requestMethod(),q.status(),
                q.requestedByUserId(),q.assignedToUserId(),q.requestedAt(),q.requestedRangeStartDate(),
                q.requestedRangeEndDate(),q.expectedResponseDate(),q.nextFollowUpAt(),q.followUpIntervalDays(),
                q.firstReceivedAt(),q.fullyReceivedAt(),q.closedAt(),q.closedByUserId(),
                q.closureReason(),q.notes(),q.rowVer())).id());
        });
    }

    @PostMapping("/{id}/delete/{key}")
    public ResponseEntity<Receipt> deleteMaterialRequest(@PathVariable("id") long id,@PathVariable("key") UUID key,@RequestBody DeleteMaterialRequestCommand q) {
        return directory.write(key,"request-delete",q,false,u -> {
            if(id!=q.caseId()) throw new IllegalArgumentException();
            var svc=service(u,id);
            svc.deleteMaterialRequest(new DeleteMaterialRequestCommand(u.tenant,u.actor,q.caseId(),q.materialRequestId(),
                q.rowVer()));
            return Math.toIntExact(q.materialRequestId());
        });
    }

    @PostMapping("/{id}/note/{key}")
    public ResponseEntity<Receipt> addNote(@PathVariable("id") long id,@PathVariable("key") UUID key,@RequestBody AddMaterialRequestNoteCommand q) {
        return directory.write(key,"request-note",q,false,u -> {
            if(id!=q.caseId()) throw new IllegalArgumentException();
            var svc=service(u,id);
            return Math.toIntExact(svc.addNote(new AddMaterialRequestNoteCommand(u.tenant,u.actor,q.caseId(),q.materialRequestId(),
                q.body())).id());
        });
    }

    @GetMapping("/settings/listMaterialTypesForAdministration")
    public ResponseEntity<Rows<MaterialTypeDto>> listMaterialTypesForAdministration() {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new Rows<>(new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local))
                .listMaterialTypesForAdministration(u.tenant,u.actor));
        });
    }

    @PostMapping("/settings/createMaterialType/{key}")
    public ResponseEntity<Receipt> createMaterialType(@PathVariable("key") UUID key,@RequestBody MaterialTypeCommand q) {
        return directory.write(key,"createMaterialType",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.createMaterialType(new MaterialTypeCommand(
                q.id(),u.tenant,u.actor,q.name(),q.description(),q.color(),q.active(),q.systemKey(),q.sortOrder(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/updateMaterialType/{key}")
    public ResponseEntity<Receipt> updateMaterialType(@PathVariable("key") UUID key,@RequestBody MaterialTypeCommand q) {
        return directory.write(key,"updateMaterialType",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.updateMaterialType(new MaterialTypeCommand(
                q.id(),u.tenant,u.actor,q.name(),q.description(),q.color(),q.active(),q.systemKey(),q.sortOrder(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/setMaterialTypeActive/{key}")
    public ResponseEntity<Receipt> setMaterialTypeActive(@PathVariable("key") UUID key,@RequestBody SetLookupActiveCommand q) {
        return directory.write(key,"setMaterialTypeActive",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.setMaterialTypeActive(new SetLookupActiveCommand(
                u.tenant,u.actor,q.id(),q.active(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/resetMaterialTypeOverride/{key}")
    public ResponseEntity<Receipt> resetMaterialTypeOverride(@PathVariable("key") UUID key,@RequestBody ResetLookupOverrideCommand q) {
        return directory.write(key,"resetMaterialTypeOverride",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            svc.resetMaterialTypeOverride(new ResetLookupOverrideCommand(
                u.tenant,u.actor,q.id()));
            return q.id();
        });
    }

    @GetMapping("/settings/listRequestMethodsForAdministration")
    public ResponseEntity<Rows<RequestMethodDto>> listRequestMethodsForAdministration() {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new Rows<>(new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local))
                .listRequestMethodsForAdministration(u.tenant,u.actor));
        });
    }

    @PostMapping("/settings/createRequestMethod/{key}")
    public ResponseEntity<Receipt> createRequestMethod(@PathVariable("key") UUID key,@RequestBody RequestMethodCommand q) {
        return directory.write(key,"createRequestMethod",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.createRequestMethod(new RequestMethodCommand(
                q.id(),u.tenant,u.actor,q.name(),q.color(),q.active(),q.systemKey(),q.sortOrder(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/updateRequestMethod/{key}")
    public ResponseEntity<Receipt> updateRequestMethod(@PathVariable("key") UUID key,@RequestBody RequestMethodCommand q) {
        return directory.write(key,"updateRequestMethod",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.updateRequestMethod(new RequestMethodCommand(
                q.id(),u.tenant,u.actor,q.name(),q.color(),q.active(),q.systemKey(),q.sortOrder(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/setRequestMethodActive/{key}")
    public ResponseEntity<Receipt> setRequestMethodActive(@PathVariable("key") UUID key,@RequestBody SetLookupActiveCommand q) {
        return directory.write(key,"setRequestMethodActive",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.setRequestMethodActive(new SetLookupActiveCommand(
                u.tenant,u.actor,q.id(),q.active(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/resetRequestMethodOverride/{key}")
    public ResponseEntity<Receipt> resetRequestMethodOverride(@PathVariable("key") UUID key,@RequestBody ResetLookupOverrideCommand q) {
        return directory.write(key,"resetRequestMethodOverride",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            svc.resetRequestMethodOverride(new ResetLookupOverrideCommand(
                u.tenant,u.actor,q.id()));
            return q.id();
        });
    }

    @GetMapping("/settings/listRequestStatusesForAdministration")
    public ResponseEntity<Rows<RequestStatusDto>> listRequestStatusesForAdministration() {
        return directory.run(u -> {
            if(!u.admin) throw new SecurityException();
            return new Rows<>(new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local))
                .listRequestStatusesForAdministration(u.tenant,u.actor));
        });
    }

    @PostMapping("/settings/createRequestStatus/{key}")
    public ResponseEntity<Receipt> createRequestStatus(@PathVariable("key") UUID key,@RequestBody RequestStatusCommand q) {
        return directory.write(key,"createRequestStatus",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.createRequestStatus(new RequestStatusCommand(
                q.id(),u.tenant,u.actor,q.name(),q.color(),q.active(),q.systemKey(),q.sortOrder(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/updateRequestStatus/{key}")
    public ResponseEntity<Receipt> updateRequestStatus(@PathVariable("key") UUID key,@RequestBody RequestStatusCommand q) {
        return directory.write(key,"updateRequestStatus",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.updateRequestStatus(new RequestStatusCommand(
                q.id(),u.tenant,u.actor,q.name(),q.color(),q.active(),q.systemKey(),q.sortOrder(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/setRequestStatusActive/{key}")
    public ResponseEntity<Receipt> setRequestStatusActive(@PathVariable("key") UUID key,@RequestBody SetLookupActiveCommand q) {
        return directory.write(key,"setRequestStatusActive",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            return svc.setRequestStatusActive(new SetLookupActiveCommand(
                u.tenant,u.actor,q.id(),q.active(),q.expectedRowVer())).id();
        });
    }

    @PostMapping("/settings/resetRequestStatusOverride/{key}")
    public ResponseEntity<Receipt> resetRequestStatusOverride(@PathVariable("key") UUID key,@RequestBody ResetLookupOverrideCommand q) {
        return directory.write(key,"resetRequestStatusOverride",q,true,u -> {
            var svc=new MaterialRequestServiceAdapter(new MaterialRequestDao(u.local));
            svc.resetRequestStatusOverride(new ResetLookupOverrideCommand(
                u.tenant,u.actor,q.id()));
            return q.id();
        });
    }
}
