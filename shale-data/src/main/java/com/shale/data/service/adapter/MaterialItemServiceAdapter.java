package com.shale.data.service.adapter;

import com.shale.core.dto.*;
import com.shale.core.service.MaterialItemServicePort;
import com.shale.data.dao.MaterialItemDao;
import java.util.*;

public final class MaterialItemServiceAdapter implements MaterialItemServicePort {
    public interface SensitiveReadAuditSink { void auditRead(String fieldName, String screenName, String objectType, Long objectId); }
    private final MaterialItemDao dao;
    private final SensitiveReadAuditSink readAuditSink;
    public MaterialItemServiceAdapter(MaterialItemDao dao){this(dao,null);}
    public MaterialItemServiceAdapter(MaterialItemDao dao, SensitiveReadAuditSink readAuditSink){this.dao=Objects.requireNonNull(dao,"dao");this.readAuditSink=readAuditSink;}
    public List<MaterialItemSummaryDto> listMaterialItems(long caseId,int shaleClientId){return dao.listMaterialItems(caseId,shaleClientId);}    
    public Optional<MaterialItemDetailDto> getMaterialItem(long caseId,long materialItemId,int shaleClientId,int actorUserId){MaterialItemDetailDto item=dao.findMaterialItem(caseId,materialItemId,shaleClientId); if(item!=null&&readAuditSink!=null) readAuditSink.auditRead("MaterialItem.Detail","CASE_MATERIALS_ITEM_DETAIL","MaterialItem",materialItemId); return Optional.ofNullable(item);}    
    public MaterialItemDetailDto createMaterialItem(CreateMaterialItemCommand command){return dao.create(Objects.requireNonNull(command));}
    public MaterialItemDetailDto updateMaterialItem(UpdateMaterialItemCommand command){return dao.update(Objects.requireNonNull(command));}
    public MaterialItemDetailDto changeMaterialItemLocation(ChangeMaterialItemLocationCommand command){return dao.changeLocation(Objects.requireNonNull(command));}
    public MaterialItemDetailDto linkMaterialItemToRequest(LinkMaterialItemToRequestCommand command){return dao.linkRequest(Objects.requireNonNull(command));}
    public MaterialItemDetailDto unlinkMaterialItemFromRequest(UnlinkMaterialItemFromRequestCommand command){return dao.unlinkRequest(Objects.requireNonNull(command));}
    public MaterialItemDetailDto releaseOrReturnMaterialItem(ReleaseOrReturnMaterialItemCommand command){return dao.releaseOrReturn(Objects.requireNonNull(command));}
    public List<Location> locations(int tenant,int actor,boolean admin,Integer id,int offset){
        return dao.locations(tenant,actor,admin,id,offset);
    }
    public List<Location> selections(long caseId,int tenant,int actor,int offset){
        return dao.locations(tenant,actor,false,null,offset);
    }
    public int saveLocation(int tenant,int actor,Location value){return dao.saveLocation(tenant,actor,value);}
    public List<MaterialItemSummaryDto> search(long caseId,int tenant,Search filter){
        if(readAuditSink==null) throw new IllegalStateException("Read auditing required");
        var results=dao.search(caseId,tenant,filter);
        if(!results.isEmpty()) readAuditSink.auditRead("Case.Materials","CASE_MATERIALS","Case",caseId);
        return results;
    }
    public Receipt receive(Receive command){return dao.receive(command);}
    public List<RequestCount> requestCounts(long caseId,int tenant){
        if(readAuditSink==null) throw new IllegalStateException("Read auditing required");
        var counts=dao.requestCounts(caseId,tenant);
        if(!counts.isEmpty()) readAuditSink.auditRead("Case.Materials","CASE_MATERIALS","Case",caseId);
        return counts;
    }
    public MaterialItemDetailDto transfer(Transfer command){return dao.transfer(command);}
    public List<CustodyEvent> history(long caseId,long id,int tenant,long after){
        if(readAuditSink==null) throw new IllegalStateException("Read auditing required");
        var events=dao.history(caseId,id,tenant,after);
        if(!events.isEmpty()) readAuditSink.auditRead("MaterialItem.Detail","CASE_MATERIALS_ITEM_DETAIL","MaterialItem",id);
        return events;
    }
    public Optional<MaterialItemDetailDto> identify(long caseId,int tenant,String identifier){
        if(readAuditSink==null) throw new IllegalStateException("Read auditing required");
        var item=dao.identify(caseId,tenant,identifier);
        if(item!=null) readAuditSink.auditRead("MaterialItem.Detail","CASE_MATERIALS_ITEM_DETAIL","MaterialItem",item.id());
        return Optional.ofNullable(item);
    }
    public void softDeleteMaterialItem(SoftDeleteMaterialItemCommand command){dao.softDelete(Objects.requireNonNull(command));}
}
