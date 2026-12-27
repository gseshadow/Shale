package com.shale.server.controller;

import com.shale.core.dto.*;
import com.shale.core.runtime.DbSessionProvider;
import com.shale.core.service.CaseServicePort;
import com.shale.core.service.MaterialItemServicePort;
import com.shale.core.service.MaterialItemServicePort.*;
import com.shale.data.dao.AuditLogDao;
import com.shale.data.dao.MaterialItemDao;
import com.shale.data.service.adapter.MaterialItemServiceAdapter;
import com.shale.server.runtime.ServerRuntimeSessionState;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/cases/{caseId}/materials")
public final class MaterialInventoryController {
    private final ServerRuntimeSessionState session;
    private final CaseServicePort cases;
    private final MaterialItemServicePort materials;

    public MaterialInventoryController(ServerRuntimeSessionState session, CaseServicePort cases, DbSessionProvider db) {
        this.session=session;
        this.cases=cases;
        var audit=new AuditLogDao(db);
        materials=new MaterialItemServiceAdapter(new MaterialItemDao(db), (field,screen,type,id) ->
            audit.appendPhiWriteAudit(session.requireUserId(),type.equals("Case")?1:11,id,field,4,"action=READ;screen="+screen,null));
    }

    private int authorize(long caseId) {
        int tenant=session.requireShaleClientId();
        cases.getAuthoritativeCaseDetail(caseId,tenant,session.requireUserId())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        return tenant;
    }

    @GetMapping("/locations")
    public List<Location> locations(@PathVariable("caseId") long caseId,
            @RequestParam(value="offset",defaultValue="0") int offset) {
        return materials.locations(authorize(caseId),session.requireUserId(),false,null,offset);
    }

    @PostMapping("/search")
    public List<MaterialItemSummaryDto> search(@PathVariable("caseId") long caseId,@RequestBody Search filter) {
        return materials.search(caseId,authorize(caseId),filter);
    }

    @GetMapping("/identify/{key}")
    public MaterialItemDetailDto identify(@PathVariable("caseId") long caseId,@PathVariable("key") String key) {
        return materials.identify(caseId,authorize(caseId),key).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/{id}")
    public MaterialItemDetailDto detail(@PathVariable("caseId") long caseId,@PathVariable("id") long id) {
        return materials.getMaterialItem(caseId,id,authorize(caseId),session.requireUserId())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/{id}/history")
    public List<CustodyEvent> history(@PathVariable("caseId") long caseId,@PathVariable("id") long id,
            @RequestParam(value="after",defaultValue="0") long after) {
        return materials.history(caseId,id,authorize(caseId),after);
    }

    @ExceptionHandler(SecurityException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public void forbidden(){}

    @ExceptionHandler(IllegalStateException.class)
    public org.springframework.http.ResponseEntity<Void> conflict(IllegalStateException failure){
        boolean stale="Material item changed.".equals(failure.getMessage())
                || "Material changed".equals(failure.getMessage())
                || "Material changed.".equals(failure.getMessage())
                || "Request changed".equals(failure.getMessage());
        return org.springframework.http.ResponseEntity.status(stale ? HttpStatus.CONFLICT : HttpStatus.INTERNAL_SERVER_ERROR).build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void invalid() {}

    @PostMapping("/createMaterialItem")
    public MaterialItemDetailDto createMaterialItem(@PathVariable("caseId") long caseId,@RequestBody CreateMaterialItemCommand c) {
        int tenant=authorize(caseId);
        return materials.createMaterialItem(scoped(c,tenant,caseId));
    }

    @GetMapping("/request-counts")
    public List<RequestCount> counts(@PathVariable("caseId") long caseId){
        return materials.requestCounts(caseId,authorize(caseId));
    }

    @PostMapping("/receive")
    public Receipt receive(@PathVariable("caseId") long caseId,@RequestBody Receive receipt){
        int tenant=authorize(caseId);
        return materials.receive(new Receive(scoped(receipt.item(),tenant,caseId),receipt.token(),
                receipt.requestVersion(),receipt.choice()));
    }

    private CreateMaterialItemCommand scoped(CreateMaterialItemCommand c,int tenant,long caseId){
        return new CreateMaterialItemCommand(tenant,session.requireUserId(),caseId,
            c.materialRequestId(), c.materialTypeId(), c.format(), c.name(), c.description(), c.sourceContactId(), c.sourceOrganizationId(), c.sourceText(), c.receivedByUserId(), c.receivedAt(), c.relevantStartDate(), c.relevantEndDate(), c.completeness(), c.quantityCount(), c.pageCount(), c.fileCount(), c.storageLocation(), c.externalLinkId(), c.physicalCondition(), c.custodyStatus(), c.storageLocationId(), c.copyKind());
    }

    @PostMapping("/updateMaterialItem")
    public MaterialItemDetailDto updateMaterialItem(@PathVariable("caseId") long caseId,@RequestBody UpdateMaterialItemCommand c) {
        int tenant=authorize(caseId);
        return materials.updateMaterialItem(new UpdateMaterialItemCommand(tenant,session.requireUserId(),caseId,
            c.materialItemId(), c.materialTypeId(), c.format(), c.name(), c.description(), c.sourceContactId(), c.sourceOrganizationId(), c.sourceText(), c.relevantStartDate(), c.relevantEndDate(), c.completeness(), c.quantityCount(), c.pageCount(), c.fileCount(), c.physicalCondition(), c.expectedRowVer(), c.copyKind(), c.association()));
    }

    @PostMapping("/changeMaterialItemLocation")
    public MaterialItemDetailDto changeMaterialItemLocation(@PathVariable("caseId") long caseId,@RequestBody ChangeMaterialItemLocationCommand c) {
        int tenant=authorize(caseId);
        return materials.changeMaterialItemLocation(new ChangeMaterialItemLocationCommand(tenant,session.requireUserId(),caseId,
            c.materialItemId(), c.storageLocation(), c.externalLinkId(), c.expectedRowVer(), c.storageLocationId()));
    }

    @PostMapping("/linkMaterialItemToRequest")
    public MaterialItemDetailDto linkMaterialItemToRequest(@PathVariable("caseId") long caseId,@RequestBody LinkMaterialItemToRequestCommand c) {
        int tenant=authorize(caseId);
        return materials.linkMaterialItemToRequest(new LinkMaterialItemToRequestCommand(tenant,session.requireUserId(),caseId,
            c.materialItemId(), c.materialRequestId(), c.expectedRowVer()));
    }

    @PostMapping("/unlinkMaterialItemFromRequest")
    public MaterialItemDetailDto unlinkMaterialItemFromRequest(@PathVariable("caseId") long caseId,@RequestBody UnlinkMaterialItemFromRequestCommand c) {
        int tenant=authorize(caseId);
        return materials.unlinkMaterialItemFromRequest(new UnlinkMaterialItemFromRequestCommand(tenant,session.requireUserId(),caseId,
            c.materialItemId(), c.expectedRowVer()));
    }

    @PostMapping("/releaseOrReturnMaterialItem")
    public MaterialItemDetailDto releaseOrReturnMaterialItem(@PathVariable("caseId") long caseId,@RequestBody ReleaseOrReturnMaterialItemCommand c) {
        int tenant=authorize(caseId);
        return materials.releaseOrReturnMaterialItem(new ReleaseOrReturnMaterialItemCommand(tenant,session.requireUserId(),caseId,
            c.materialItemId(), c.custodyStatus(), c.returnedOrReleasedAt(), c.returnedOrReleasedToContactId(), c.returnedOrReleasedToOrganizationId(), c.returnedOrReleasedToText(), c.returnReleaseMethod(), c.returnReleaseNotes(), c.expectedRowVer(), c.trackingNumber()));
    }

    @PostMapping("/transfer")
    public MaterialItemDetailDto transfer(@PathVariable("caseId") long caseId,@RequestBody Transfer c) {
        int tenant=authorize(caseId);
        return materials.transfer(new Transfer(tenant,session.requireUserId(),caseId,
            c.id(), c.status(), c.user(), c.contact(), c.organization(), c.holder(), c.expectedReturn(), c.correctionReason(), c.version()));
    }

    @PostMapping("/softDeleteMaterialItem")
    public void softDeleteMaterialItem(@PathVariable("caseId") long caseId,@RequestBody SoftDeleteMaterialItemCommand c) {
        int tenant=authorize(caseId);
        materials.softDeleteMaterialItem(new SoftDeleteMaterialItemCommand(tenant,session.requireUserId(),caseId,
            c.materialItemId(), c.expectedRowVer()));
    }
}
