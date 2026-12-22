package com.shale.data.dao;

import com.shale.core.dto.*;
import com.shale.core.runtime.DbSessionProvider;
import com.shale.core.service.MaterialItemServicePort.*;
import java.sql.*;
import java.time.*;
import java.util.*;

public final class MaterialItemDao {
    private final DbSessionProvider db; private final EntityActionAuditDao actionDao=new EntityActionAuditDao(); private final PhiAuditService phi;
    public MaterialItemDao(DbSessionProvider db){this.db=Objects.requireNonNull(db);this.phi=new PhiAuditService(new AuditLogDao(db));}
    public List<MaterialItemSummaryDto> listMaterialItems(long caseId,int tenant){String sql=baseSelect(false)+" WHERE mi.ShaleClientId=? AND mi.CaseId=? AND mi.IsDeleted=0 AND ISNULL(c.IsDeleted,0)=0 ORDER BY mi.ReceivedAt DESC, mi.Id DESC";try(Connection con=db.requireConnection();PreparedStatement ps=con.prepareStatement(sql)){verifyTenant(con,tenant);ps.setInt(1,tenant);ps.setLong(2,caseId);try(ResultSet rs=ps.executeQuery()){List<MaterialItemSummaryDto> out=new ArrayList<>();while(rs.next())out.add(mapSummary(rs));return out;}}catch(SQLException e){throw sqlFailure(e);}}
    public MaterialItemDetailDto findMaterialItem(long caseId,long id,int tenant){String sql=baseSelect(true)+" WHERE mi.ShaleClientId=? AND mi.CaseId=? AND mi.Id=? AND mi.IsDeleted=0 AND ISNULL(c.IsDeleted,0)=0";try(Connection con=db.requireConnection();PreparedStatement ps=con.prepareStatement(sql)){verifyTenant(con,tenant);ps.setInt(1,tenant);ps.setLong(2,caseId);ps.setLong(3,id);try(ResultSet rs=ps.executeQuery()){return rs.next()?mapDetail(rs):null;}}catch(SQLException e){throw sqlFailure(e);}}
    public List<RequestCount> requestCounts(long caseId,int tenant){
        try(Connection con=db.requireConnection();var ps=con.prepareStatement("""
            SELECT mi.MaterialRequestId,COUNT(*) FROM dbo.MaterialItems mi
            JOIN dbo.MaterialRequests mr ON mr.Id=mi.MaterialRequestId AND mr.CaseId=mi.CaseId AND mr.ShaleClientId=mi.ShaleClientId
            JOIN dbo.Cases c ON c.Id=mi.CaseId AND c.ShaleClientId=mi.ShaleClientId
            WHERE mi.ShaleClientId=? AND mi.CaseId=? AND mi.IsDeleted=0 AND ISNULL(c.IsDeleted,0)=0
            GROUP BY mi.MaterialRequestId
            """)){
            verifyTenant(con,tenant);
            ps.setInt(1,tenant);ps.setLong(2,caseId);
            var out=new ArrayList<RequestCount>();
            try(var rs=ps.executeQuery()){while(rs.next())out.add(new RequestCount(rs.getLong(1),rs.getInt(2)));}
            return out;
        }catch(SQLException e){throw sqlFailure(e);}
    }

    public MaterialItemDetailDto create(CreateMaterialItemCommand c){
        var result=saveReceipt(c,null);
        return findMaterialItem(c.caseId(),result.id(),c.shaleClientId());
    }

    public Receipt receive(Receive command){return saveReceipt(command.item(),command);}

    private Receipt saveReceipt(CreateMaterialItemCommand c,Receive command){
        validateCreate(c);
        try(Connection con=db.requireConnection()){
            verifyTenant(con,c.shaleClientId());
            con.setAutoCommit(false);
            try{
                if(command==null)validateUser(con,c.shaleClientId(),c.actorUserId());
                else verifyActorAccess(con,c.shaleClientId(),c.actorUserId(),false);
                if(command!=null){
                    Long previous=priorReceipt(con,command);
                    if(previous!=null){
                        con.commit();
                        return new Receipt(previous,null,true);
                    }
                }
                validateRefs(con,c.shaleClientId(),c.caseId(),c.materialTypeId(),c.receivedByUserId(),
                        c.sourceContactId(),c.sourceOrganizationId(),c.externalLinkId());
                byte[] version=null;
                if(c.materialRequestId()!=null){
                    if(command==null)validateRequest(con,c.shaleClientId(),c.caseId(),c.materialRequestId());
                    else version=new MaterialRequestDao(db).applyReceipt(con,command);
                }
                if(c.storageLocationId()!=null) requireExists(con,"dbo.MaterialStorageLocations WITH (HOLDLOCK)",
                        "Id=? AND ShaleClientId=? AND IsActive=1",c.storageLocationId(),c.shaleClientId());
                long id=insert(con,c,command==null?null:command.token());
                touchCase(con,c.caseId(),c.shaleClientId());
                auditPhiCreate(con,c.actorUserId(),id,c);
                audit(con,c.shaleClientId(),c.actorUserId(),EntityActionAuditEvent.Action.CREATED,id,c.caseId(),
                        meta(c.materialTypeId(),c.materialRequestId(),c.format(),c.completeness(),c.custodyStatus(),
                            c.quantityCount(),c.pageCount(),c.fileCount(),c.externalLinkId()!=null));
                con.commit();
                return new Receipt(id,version,false);
            }catch(SQLException|RuntimeException ex){rollback(con);throw ex;}
        }catch(SQLException e){throw sqlFailure(e);}
    }

    private Long priorReceipt(Connection con,Receive command)throws SQLException{
        var c=command.item();
        try(var ps=con.prepareStatement("""
            SELECT Id,CaseId,MaterialRequestId,IsDeleted FROM dbo.MaterialItems WITH (UPDLOCK,HOLDLOCK)
            WHERE ShaleClientId=? AND CreatedByUserId=? AND ReceiptToken=CONVERT(uniqueidentifier,?)
              AND ReceiptToken IS NOT NULL
            """)){
            ps.setInt(1,c.shaleClientId());ps.setInt(2,c.actorUserId());ps.setString(3,command.token().toString());
            try(var rs=ps.executeQuery()){
                if(!rs.next())return null;
                if(rs.getLong(2)!=c.caseId()||!Objects.equals(rs.getObject(3),c.materialRequestId())||rs.getBoolean(4))
                    throw new IllegalStateException("Request changed");
                return rs.getLong(1);
            }
        }
    }

    public MaterialItemDetailDto update(UpdateMaterialItemCommand c){
        requireRowVer(c.expectedRowVer());validateUpdate(c);
        return mutate(c.shaleClientId(),c.actorUserId(),c.caseId(),c.materialItemId(),c.expectedRowVer(),EntityActionAuditEvent.Action.UPDATED, old->{
            validateRefs(old.con,c.shaleClientId(),c.caseId(),c.materialTypeId(),old.dto.receivedByUserId(),c.sourceContactId(),c.sourceOrganizationId(),null);
            Long previous=old.dto.materialRequestId();
            Long target=c.association()==null?previous:c.association().requestId();
            if(target!=null)validateRequest(old.con,c.shaleClientId(),c.caseId(),target);
            try(PreparedStatement ps=old.con.prepareStatement("UPDATE dbo.MaterialItems SET MaterialRequestId=?,MaterialTypeId=?,Format=?,Name=?,Description=?,SourceContactId=?,SourceOrganizationId=?,SourceText=?,RelevantStartDate=?,RelevantEndDate=?,Completeness=?,QuantityCount=?,PageCount=?,FileCount=?,PhysicalCondition=?,CopyKind=COALESCE(?,CopyKind),UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE ShaleClientId=? AND CaseId=? AND Id=? AND IsDeleted=0")){
                int i=1;setLong(ps,i++,target);
                ps.setInt(i++,c.materialTypeId());
                ps.setString(i++,norm(c.format()));
                ps.setString(i++,blank(c.name()));
                ps.setString(i++,blank(c.description()));
                setInt(ps,i++,c.sourceContactId());
                setInt(ps,i++,c.sourceOrganizationId());
                ps.setString(i++,blank(c.sourceText()));setDate(ps,i++,c.relevantStartDate());setDate(ps,i++,c.relevantEndDate());
                ps.setString(i++,norm(c.completeness()));
                setInt(ps,i++,c.quantityCount());
                setInt(ps,i++,c.pageCount());
                setInt(ps,i++,c.fileCount());
                ps.setString(i++,blank(c.physicalCondition()));
                ps.setString(i++,norm(c.copyKind()));
                ps.setInt(i++,c.actorUserId());
                ps.setInt(i++,c.shaleClientId());
                ps.setLong(i++,c.caseId());
                ps.setLong(i++,c.materialItemId());
                if(ps.executeUpdate()!=1)throw new IllegalStateException("Material changed");
            }
            auditPhiUpdate(old.con,c.actorUserId(),old.dto,c);
            if(!Objects.equals(previous,target)){
                if(previous!=null)associationAudit(old,c.actorUserId(),EntityActionAuditEvent.Action.UNLINKED,previous);
                if(target!=null)associationAudit(old,c.actorUserId(),EntityActionAuditEvent.Action.LINKED,target);
            }
            return meta(c.materialTypeId(),target,c.format(),c.completeness(),old.dto.custodyStatus(),
                c.quantityCount(),c.pageCount(),c.fileCount(),old.dto.externalLinkId()!=null);
        });
    }

    private void associationAudit(Tx old,int actor,EntityActionAuditEvent.Action action,long request)throws SQLException{
        audit(old.con,old.dto.shaleClientId(),actor,action,old.dto.id(),old.dto.caseId(),
            Map.of(EntityActionAuditEvent.MetadataKey.MATERIAL_REQUEST_ID,request));
    }
    public MaterialItemDetailDto changeLocation(ChangeMaterialItemLocationCommand c){requireRowVer(c.expectedRowVer());return mutate(c.shaleClientId(),c.actorUserId(),c.caseId(),c.materialItemId(),c.expectedRowVer(),EntityActionAuditEvent.Action.LOCATION_UPDATED, old->{if(Set.of("RETURNED","RELEASED","DESTROYED").contains(old.dto.custodyStatus()))throw new IllegalArgumentException("Disposition already recorded.");if(c.externalLinkId()!=null)validateExternalLink(old.con,c.shaleClientId(),c.caseId(),c.externalLinkId());try(PreparedStatement ps=old.con.prepareStatement("UPDATE dbo.MaterialItems SET StorageLocation=?,ExternalLinkId=?,StorageLocationId=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE ShaleClientId=? AND CaseId=? AND Id=? AND IsDeleted=0")){ps.setString(1,blank(c.storageLocation()));setInt(ps,2,c.externalLinkId());
            if(c.storageLocationId()!=null && !c.storageLocationId().equals(old.dto.storageLocationId()))
                requireExists(old.con,"dbo.MaterialStorageLocations WITH (HOLDLOCK)","Id=? AND ShaleClientId=? AND IsActive=1",c.storageLocationId(),c.shaleClientId());
            setInt(ps,3,c.storageLocationId());ps.setInt(4,c.actorUserId());ps.setInt(5,c.shaleClientId());ps.setLong(6,c.caseId());ps.setLong(7,c.materialItemId());ps.executeUpdate();}phi.auditUpdate(old.con,c.actorUserId(),"MaterialItems","StorageLocation",c.materialItemId(),old.dto.storageLocation(),c.storageLocation());return Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,c.caseId(),EntityActionAuditEvent.MetadataKey.HAS_EXTERNAL_LINK,c.externalLinkId()!=null);});}
    public MaterialItemDetailDto linkRequest(LinkMaterialItemToRequestCommand c){requireRowVer(c.expectedRowVer());return mutate(c.shaleClientId(),c.actorUserId(),c.caseId(),c.materialItemId(),c.expectedRowVer(),EntityActionAuditEvent.Action.LINKED, old->{validateRequest(old.con,c.shaleClientId(),c.caseId(),c.materialRequestId());
        if(Objects.equals(old.dto.materialRequestId(),c.materialRequestId()))throw new IllegalArgumentException("Already linked");
        if(old.dto.materialRequestId()!=null)associationAudit(old,c.actorUserId(),EntityActionAuditEvent.Action.UNLINKED,old.dto.materialRequestId());
        try(PreparedStatement ps=old.con.prepareStatement("UPDATE dbo.MaterialItems SET MaterialRequestId=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE ShaleClientId=? AND CaseId=? AND Id=? AND IsDeleted=0")){ps.setLong(1,c.materialRequestId());ps.setInt(2,c.actorUserId());ps.setInt(3,c.shaleClientId());ps.setLong(4,c.caseId());ps.setLong(5,c.materialItemId());ps.executeUpdate();}return Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,c.caseId(),EntityActionAuditEvent.MetadataKey.MATERIAL_REQUEST_ID,c.materialRequestId());});}
    public MaterialItemDetailDto unlinkRequest(UnlinkMaterialItemFromRequestCommand c){requireRowVer(c.expectedRowVer());return mutate(c.shaleClientId(),c.actorUserId(),c.caseId(),c.materialItemId(),c.expectedRowVer(),EntityActionAuditEvent.Action.UNLINKED, old->{if(old.dto.materialRequestId()==null)throw new IllegalArgumentException("Already unlinked");try(PreparedStatement ps=old.con.prepareStatement("UPDATE dbo.MaterialItems SET MaterialRequestId=NULL,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE ShaleClientId=? AND CaseId=? AND Id=? AND IsDeleted=0")){ps.setInt(1,c.actorUserId());ps.setInt(2,c.shaleClientId());ps.setLong(3,c.caseId());ps.setLong(4,c.materialItemId());ps.executeUpdate();}return old.dto.materialRequestId()==null?Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,c.caseId()):Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,c.caseId(),EntityActionAuditEvent.MetadataKey.MATERIAL_REQUEST_ID,old.dto.materialRequestId());});}
    public MaterialItemDetailDto releaseOrReturn(ReleaseOrReturnMaterialItemCommand c){requireRowVer(c.expectedRowVer());String st=norm(c.custodyStatus());if(st==null || !Set.of("RETURNED","RELEASED","DESTROYED").contains(st))throw new IllegalArgumentException("Invalid release custody status.");if(c.returnedOrReleasedAt()==null)throw new IllegalArgumentException("ReturnedOrReleasedAt is required.");if(st.equals("DESTROYED")&&(c.returnedOrReleasedToContactId()!=null||c.returnedOrReleasedToOrganizationId()!=null||blank(c.returnedOrReleasedToText())!=null))throw new IllegalArgumentException("Destruction has no recipient.");if(!st.equals("DESTROYED"))validateSource(c.returnedOrReleasedToContactId(),c.returnedOrReleasedToOrganizationId(),c.returnedOrReleasedToText());validateMethod(c.returnReleaseMethod());return mutate(c.shaleClientId(),c.actorUserId(),c.caseId(),c.materialItemId(),c.expectedRowVer(),EntityActionAuditEvent.Action.RELEASED, old->{if(c.returnedOrReleasedAt().isBefore(old.dto.receivedAt())||c.returnedOrReleasedAt().isAfter(LocalDateTime.now(ZoneOffset.UTC)))throw new IllegalArgumentException("Invalid disposition date.");if(Set.of("RETURNED","RELEASED","DESTROYED").contains(old.dto.custodyStatus()))throw new IllegalArgumentException("Material item has already been returned or released.");validateRecipient(old.con,c.shaleClientId(),c.returnedOrReleasedToContactId(),c.returnedOrReleasedToOrganizationId());try(PreparedStatement ps=old.con.prepareStatement("UPDATE dbo.MaterialItems SET CustodyStatus=?,ReturnedOrReleasedAt=?,ReturnedOrReleasedToContactId=?,ReturnedOrReleasedToOrganizationId=?,ReturnedOrReleasedToText=?,ReturnReleaseMethod=?,ReturnReleaseNotes=?,TrackingNumber=?,HolderUserId=NULL,HolderContactId=NULL,HolderOrganizationId=NULL,HolderText=NULL,ExpectedReturnDate=NULL,DispositionByUserId=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE ShaleClientId=? AND CaseId=? AND Id=? AND IsDeleted=0")){int i=1;ps.setString(i++,st);setTs(ps,i++,c.returnedOrReleasedAt());setInt(ps,i++,c.returnedOrReleasedToContactId());setInt(ps,i++,c.returnedOrReleasedToOrganizationId());ps.setString(i++,blank(c.returnedOrReleasedToText()));ps.setString(i++,norm(c.returnReleaseMethod()));ps.setString(i++,blank(c.returnReleaseNotes()));ps.setString(i++,blank(c.trackingNumber()));ps.setInt(i++,c.actorUserId());ps.setInt(i++,c.actorUserId());ps.setInt(i++,c.shaleClientId());ps.setLong(i++,c.caseId());ps.setLong(i++,c.materialItemId());ps.executeUpdate();}phi.auditUpdate(old.con,c.actorUserId(),"MaterialItems","TrackingNumber",c.materialItemId(),old.dto.trackingNumber(),c.trackingNumber());
        phi.auditUpdate(old.con,c.actorUserId(),"MaterialItems","ReturnedOrReleasedToText",c.materialItemId(),old.dto.returnedOrReleasedToText(),c.returnedOrReleasedToText());
        phi.auditUpdate(old.con,c.actorUserId(),"MaterialItems","ReturnReleaseNotes",c.materialItemId(),old.dto.returnReleaseNotes(),c.returnReleaseNotes());return Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,c.caseId(),EntityActionAuditEvent.MetadataKey.CUSTODY_STATUS,st);});}
    public void softDelete(SoftDeleteMaterialItemCommand c){requireRowVer(c.expectedRowVer());try(Connection con=db.requireConnection()){verifyTenant(con,c.shaleClientId());con.setAutoCommit(false);try{verifyActorAccess(con,c.shaleClientId(),c.actorUserId(),true);MaterialItemDetailDto old=findForUpdate(con,c.shaleClientId(),c.caseId(),c.materialItemId());if(old==null)throw new IllegalArgumentException("Material item not found.");assertRowVer(old.rowVer(),c.expectedRowVer());try(PreparedStatement ps=con.prepareStatement("UPDATE dbo.MaterialItems SET IsDeleted=1,DeletedAt=SYSUTCDATETIME(),DeletedByUserId=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE ShaleClientId=? AND CaseId=? AND Id=? AND IsDeleted=0")){ps.setInt(1,c.actorUserId());ps.setInt(2,c.actorUserId());ps.setInt(3,c.shaleClientId());ps.setLong(4,c.caseId());ps.setLong(5,c.materialItemId());ps.executeUpdate();}touchCase(con,c.caseId(),c.shaleClientId());audit(con,c.shaleClientId(),c.actorUserId(),EntityActionAuditEvent.Action.DELETED,c.materialItemId(),c.caseId(),Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,c.caseId()));con.commit();}catch(Exception ex){rollback(con);throw ex;}}catch(SQLException e){throw sqlFailure(e);}}
    private static void verifyActorAccess(Connection con,int tenant,int actor,boolean admin)throws SQLException {
        verifyTenant(con,tenant);
        try(PreparedStatement ps=con.prepareStatement("""
            SELECT 1 FROM dbo.Users WHERE Id=? AND ShaleClientId=? AND COALESCE(is_deleted,0)=0
            AND COALESCE(IsRemoved,0)=0 AND (?=0 OR is_admin=1)
            AND Id=CAST(SESSION_CONTEXT(N'PrincipalUserId') AS int)
            """)){
            ps.setInt(1,actor);ps.setInt(2,tenant);ps.setInt(3,admin?1:0);
            try(ResultSet rs=ps.executeQuery()){if(!rs.next()) throw new SecurityException("Material access denied");}
        }
    }

    public List<Location> locations(int tenant,int actor,boolean admin,Integer id,int offset){
        if(offset<0) throw new IllegalArgumentException("Invalid page");
        try(Connection con=db.requireConnection();PreparedStatement ps=con.prepareStatement("""
            SELECT Id,Name,Description,Color,Kind,DisplayOrder,IsActive,RowVer FROM dbo.MaterialStorageLocations
            WHERE ShaleClientId=? AND (IsActive=1 OR ?=1) AND (? IS NULL OR Id=?)
            ORDER BY DisplayOrder,Name,Id OFFSET ? ROWS FETCH NEXT 100 ROWS ONLY
            """)){
            verifyActorAccess(con,tenant,actor,admin);
            ps.setInt(1,tenant);ps.setInt(2,admin?1:0);setInt(ps,3,id);setInt(ps,4,id);ps.setInt(5,offset);
            List<Location> out=new ArrayList<>();
            try(ResultSet rs=ps.executeQuery()){
                while(rs.next()) out.add(new Location(rs.getInt(1),rs.getString(2),rs.getString(3),rs.getString(4),
                    rs.getString(5),rs.getInt(6),rs.getBoolean(7),rs.getBytes(8)));
            }
            return out;
        }catch(SQLException e){throw sqlFailure(e);}
    }

    public int saveLocation(int tenant,int actor,Location v){
        if(blank(v.name())==null || v.name().length()>150 || !Set.of("PHYSICAL","DIGITAL","BOTH").contains(v.kind())
            || (v.color()!=null && !v.color().matches("#[0-9a-fA-F]{6}")) || v.displayOrder()<0)
            throw new IllegalArgumentException("Invalid location");
        boolean create=v.id()==null;
        if(!create) requireRowVer(v.rowVer());
        String sql=create?"""
            INSERT dbo.MaterialStorageLocations(Name,Description,Color,Kind,DisplayOrder,IsActive,CreatedByUserId,ShaleClientId)
            OUTPUT inserted.Id VALUES(?,?,?,?,?,?,?,?)
            """:"""
            UPDATE dbo.MaterialStorageLocations SET Name=?,Description=?,Color=?,Kind=?,DisplayOrder=?,IsActive=?,
            UpdatedByUserId=?,UpdatedAt=SYSUTCDATETIME() OUTPUT inserted.Id,deleted.IsActive
            WHERE ShaleClientId=? AND Id=? AND RowVer=?
            """;
        try(Connection con=db.requireConnection()){
            con.setAutoCommit(false);
            try(PreparedStatement ps=con.prepareStatement(sql)){
                verifyActorAccess(con,tenant,actor,true);
                ps.setString(1,v.name().trim());ps.setString(2,blank(v.description()));ps.setString(3,v.color());
                ps.setString(4,v.kind());ps.setInt(5,v.displayOrder());ps.setBoolean(6,v.active());
                ps.setInt(7,actor);ps.setInt(8,tenant);
                if(!create){ps.setInt(9,v.id());ps.setBytes(10,v.rowVer());}
                int id;
                var action=create?EntityActionAuditEvent.Action.CREATED:EntityActionAuditEvent.Action.UPDATED;
                try(ResultSet rs=ps.executeQuery()){
                    if(!rs.next()) throw new IllegalStateException("Location changed");
                    id=rs.getInt(1);
                    if(!create && rs.getBoolean(2)!=v.active())
                        action=v.active()?EntityActionAuditEvent.Action.ACTIVATED:EntityActionAuditEvent.Action.DEACTIVATED;
                }
                actionDao.append(con,EntityActionAuditEvent.now(tenant,actor,
                    EntityActionAuditEvent.EntityType.MATERIAL_STORAGE_LOCATION,id,action,null,null,Map.of()));
                con.commit();
                return id;
            }catch(SQLException|RuntimeException ex){rollback(con);throw ex;}
        }catch(SQLException e){
            if(e.getErrorCode()==2601 || e.getErrorCode()==2627) throw new IllegalArgumentException("Duplicate location");
            throw sqlFailure(e);
        }
    }

    public List<MaterialItemSummaryDto> search(long caseId,int tenant,Search f){
        if(f.offset()<0 || f.offset()>100000 || (f.start()!=null && f.end()!=null && f.start().isAfter(f.end())))
            throw new IllegalArgumentException("Invalid material range");
        StringBuilder query=new StringBuilder(baseSelect(false)).append(
            " WHERE mi.ShaleClientId=? AND mi.CaseId=? AND mi.IsDeleted=0 AND ISNULL(c.IsDeleted,0)=0");
        List<Object> args=new ArrayList<>(List.of(tenant,caseId));
        if(blank(f.title())!=null){query.append(" AND CHARINDEX(?,mi.Name)>0");args.add(f.title());}
        if(f.type()!=null){query.append(" AND mi.MaterialTypeId=?");args.add(f.type());}
        if(f.format()!=null){query.append(" AND mi.Format=?");args.add(f.format());}
        if(f.status()!=null){query.append(" AND mi.CustodyStatus=?");args.add(f.status());}
        if(f.location()!=null){query.append(" AND mi.StorageLocationId=?");args.add(f.location());}
        if(f.request()!=null){query.append(" AND mi.MaterialRequestId=?");args.add(f.request());}
        if(f.start()!=null){query.append(" AND mi.ReceivedAt>=?");args.add(f.start());}
        if(f.end()!=null){query.append(" AND mi.ReceivedAt<?");args.add(f.end().plusDays(1));}
        query.append(" ORDER BY mi.ReceivedAt DESC, mi.Id DESC OFFSET ? ROWS FETCH NEXT 100 ROWS ONLY");
        args.add(f.offset());
        try(Connection con=db.requireConnection();PreparedStatement ps=con.prepareStatement(query.toString())){
            verifyTenant(con,tenant);
            for(int i=0;i<args.size();i++) ps.setObject(i+1,args.get(i));
            List<MaterialItemSummaryDto> result=new ArrayList<>();
            try(ResultSet rs=ps.executeQuery()){while(rs.next()) result.add(mapSummary(rs));}
            return result;
        }catch(SQLException e){throw sqlFailure(e);}
    }

    public MaterialItemDetailDto identify(long caseId,int tenant,String identifier){
        if(identifier.matches("MAT-[0-9]{6,19}")){
            long id=Long.parseLong(identifier.substring(4));
            if(!identifier.equals(String.format(Locale.ROOT,"MAT-%06d",id))) return null;
            return findMaterialItem(caseId,id,tenant);
        }
        UUID uuid=UUID.fromString(identifier);
        if(!uuid.toString().equalsIgnoreCase(identifier)) return null;
        try(Connection con=db.requireConnection();PreparedStatement ps=con.prepareStatement(baseSelect(true)+
                " WHERE mi.ShaleClientId=? AND mi.CaseId=? AND mi.PublicId=? AND mi.IsDeleted=0 AND ISNULL(c.IsDeleted,0)=0")){
            verifyTenant(con,tenant);
            ps.setInt(1,tenant);ps.setLong(2,caseId);ps.setString(3,uuid.toString());
            try(ResultSet rs=ps.executeQuery()){return rs.next()?mapDetail(rs):null;}
        }catch(SQLException e){throw sqlFailure(e);}
    }

    public List<CustodyEvent> history(long caseId,long id,int tenant,long after){
        String sql="""
            SELECT TOP (100) e.* FROM dbo.MaterialCustodyEvents e
            JOIN dbo.Cases c ON c.Id=e.CaseId AND c.ShaleClientId=e.ShaleClientId
            WHERE e.ShaleClientId=? AND e.CaseId=? AND e.MaterialItemId=? AND e.EventId>? AND ISNULL(c.IsDeleted,0)=0
            ORDER BY e.EventId
            """;
        try(Connection con=db.requireConnection();PreparedStatement ps=con.prepareStatement(sql)){
            verifyTenant(con,tenant);
            ps.setInt(1,tenant);ps.setLong(2,caseId);ps.setLong(3,id);ps.setLong(4,after);
            List<CustodyEvent> events=new ArrayList<>();
            try(ResultSet rs=ps.executeQuery()){
                while(rs.next()) events.add(new CustodyEvent(rs.getLong("EventId"),rs.getString("EventType"),
                    ldt(rs,"EffectiveAt"),ldt(rs,"RecordedAt"),rs.getInt("RecordedByUserId"),(Long)rs.getObject("CorrectsEventId"),
                    rs.getString("PreviousState"),rs.getString("NewState")));
            }
            return events;
        }catch(SQLException e){throw sqlFailure(e);}
    }

    public MaterialItemDetailDto transfer(Transfer c){
        String status=norm(c.status());
        String reason=blank(c.correctionReason());
        boolean external=c.contact()!=null || c.organization()!=null || blank(c.holder())!=null;
        if(external) validateSource(c.contact(),c.organization(),c.holder());
        if(status==null || !Set.of("CHECKED_OUT","WITH_REVIEWER","IN_FIRM_CUSTODY","UNKNOWN").contains(status)
                || status.equals("CHECKED_OUT")!=(c.user()!=null)
                || status.equals("WITH_REVIEWER")!=external
                || (status.equals("UNKNOWN") && reason==null)
                || (c.expectedReturn()!=null && ((!external && c.user()==null) || c.expectedReturn().isBefore(LocalDate.now(ZoneOffset.UTC)))))
            throw new IllegalArgumentException("Invalid transfer details.");
        requireRowVer(c.version());
        return mutate(c.tenant(),c.actor(),c.caseId(),c.id(),c.version(),EntityActionAuditEvent.Action.UPDATED,old->{
            String from=old.dto.custodyStatus();
            if(reason==null && (from.equals(status) || Set.of("RETURNED","RELEASED","DESTROYED").contains(from)
                    || (!status.equals("IN_FIRM_CUSTODY") && !from.equals("IN_FIRM_CUSTODY"))))
                throw new IllegalArgumentException("Invalid custody transition.");
            if(c.user()!=null) validateUser(old.con,c.tenant(),c.user());
            validateRecipient(old.con,c.tenant(),c.contact(),c.organization());
            try(PreparedStatement ps=old.con.prepareStatement("""
                UPDATE dbo.MaterialItems SET CustodyStatus=?,HolderUserId=?,HolderContactId=?,HolderOrganizationId=?,
                HolderText=?,ExpectedReturnDate=?,CorrectionReason=?,UpdatedByUserId=?,UpdatedAt=SYSUTCDATETIME(),
                ReturnedOrReleasedAt=NULL,ReturnedOrReleasedToText=NULL,ReturnedOrReleasedToContactId=NULL,
                ReturnedOrReleasedToOrganizationId=NULL,ReturnReleaseMethod=NULL,ReturnReleaseNotes=NULL,
                TrackingNumber=NULL,DispositionByUserId=NULL
                WHERE ShaleClientId=? AND CaseId=? AND Id=? AND IsDeleted=0
                """)){
                ps.setString(1,status);setInt(ps,2,c.user());setInt(ps,3,c.contact());setInt(ps,4,c.organization());
                ps.setString(5,blank(c.holder()));setDate(ps,6,c.expectedReturn());ps.setString(7,reason);
                ps.setInt(8,c.actor());ps.setInt(9,c.tenant());ps.setLong(10,c.caseId());ps.setLong(11,c.id());
                if(ps.executeUpdate()!=1) throw new IllegalStateException("Material changed.");
            }
            phi.auditUpdate(old.con,c.actor(),"MaterialItems","HolderText",c.id(),old.dto.holderText(),blank(c.holder()));
            if(reason!=null) phi.auditCreate(old.con,c.actor(),"MaterialItems","CorrectionReason",c.id(),reason);
            return Map.of(EntityActionAuditEvent.MetadataKey.CUSTODY_STATUS,status);
        });
    }
    private record Tx(Connection con,MaterialItemDetailDto dto){} private interface Body{Map<EntityActionAuditEvent.MetadataKey,?> run(Tx tx)throws Exception;}
    private MaterialItemDetailDto mutate(int t,int actor,long caseId,long id,byte[] rv,EntityActionAuditEvent.Action action,Body body){
        try(Connection con=db.requireConnection()){
            verifyTenant(con,t);
            con.setAutoCommit(false);
            try{
                MaterialItemDetailDto old=findForUpdate(con,t,caseId,id);
                if(old==null)throw new IllegalArgumentException("Material item not found.");
                assertRowVer(old.rowVer(),rv);
                var metadata=body.run(new Tx(con,old));
                touchCase(con,caseId,t);
                audit(con,t,actor,action,id,caseId,metadata);
                MaterialItemDetailDto refreshed=findForUpdate(con,t,caseId,id);
                if(refreshed==null)throw new IllegalStateException("Material unavailable");
                con.commit();
                return refreshed;
            }catch(Exception ex){
                rollback(con);
                if(ex instanceof RuntimeException re)throw re;
                throw new IllegalStateException(ex);
            }
        }catch(SQLException e){throw sqlFailure(e);}
    }
    private static String baseSelect(boolean detail){return """
SELECT ru.Color AS ReceiverColor, mt.Color AS TypeColor, sl.Name AS LocationName, mi.StorageLocation AS LocationDetail,
 LEFT(mi.Description,180) AS Preview, COALESCE(NULLIF(TRIM(CONCAT(hu.name_first,' ',hu.name_last)),''), NULLIF(TRIM(hc.Name),''),
 NULLIF(TRIM(CONCAT(hc.FirstName,' ',hc.LastName)),''), ho.Name,mi.HolderText) AS HolderName,
 mi.Id,mi.PublicId,mi.StorageLocationId,mi.CopyKind,mi.HolderUserId,mi.HolderContactId,mi.HolderOrganizationId,mi.HolderText,mi.ExpectedReturnDate,mi.DispositionByUserId,mi.TrackingNumber,mi.ShaleClientId,mi.CaseId,mi.MaterialRequestId,mr.Title AS MaterialRequestTitle,mi.MaterialTypeId,mt.Name AS MaterialTypeName,mt.SystemKey AS MaterialTypeSystemKey,mi.Format,mi.Name,%s mi.SourceContactId,%s AS SourceContactDisplayName,mi.SourceOrganizationId,so.Name AS SourceOrganizationName,mi.SourceText,mi.ReceivedByUserId,%s AS ReceivedByDisplayName,mi.ReceivedAt,mi.RelevantStartDate,mi.RelevantEndDate,mi.Completeness,mi.QuantityCount,mi.PageCount,mi.FileCount,%s mi.ExternalLinkId,el.DisplayName AS ExternalLinkDisplayName,%s mi.CustodyStatus,mi.ReturnedOrReleasedAt,mi.ReturnedOrReleasedToContactId,%s AS ReturnedOrReleasedToContactDisplayName,mi.ReturnedOrReleasedToOrganizationId,ro.Name AS ReturnedOrReleasedToOrganizationName,mi.ReturnedOrReleasedToText,mi.ReturnReleaseMethod,%s mi.CreatedAt,mi.CreatedByUserId,mi.UpdatedAt,mi.UpdatedByUserId,mi.RowVer
FROM dbo.MaterialItems mi JOIN dbo.Cases c ON c.Id=mi.CaseId AND c.ShaleClientId=mi.ShaleClientId JOIN dbo.MaterialTypes mt ON mt.Id=mi.MaterialTypeId AND (mt.ShaleClientId=mi.ShaleClientId OR mt.ShaleClientId IS NULL) LEFT JOIN dbo.MaterialStorageLocations sl ON sl.Id=mi.StorageLocationId AND sl.ShaleClientId=mi.ShaleClientId
 LEFT JOIN dbo.Users hu ON hu.Id=mi.HolderUserId AND hu.ShaleClientId=mi.ShaleClientId
 LEFT JOIN dbo.Contacts hc ON hc.Id=mi.HolderContactId AND hc.ShaleClientId=mi.ShaleClientId
 LEFT JOIN dbo.Organizations ho ON ho.Id=mi.HolderOrganizationId AND ho.ShaleClientId=mi.ShaleClientId
 LEFT JOIN dbo.Users ru ON ru.Id=mi.ReceivedByUserId AND ru.ShaleClientId=mi.ShaleClientId AND ISNULL(ru.is_deleted,0)=0 LEFT JOIN dbo.MaterialRequests mr ON mr.Id=mi.MaterialRequestId AND mr.ShaleClientId=mi.ShaleClientId AND mr.CaseId=mi.CaseId AND mr.IsDeleted=0 LEFT JOIN dbo.Contacts sc ON sc.Id=mi.SourceContactId AND sc.ShaleClientId=mi.ShaleClientId AND ISNULL(sc.IsDeleted,0)=0 LEFT JOIN dbo.Organizations so ON so.Id=mi.SourceOrganizationId AND so.ShaleClientId=mi.ShaleClientId AND ISNULL(so.IsDeleted,0)=0 LEFT JOIN dbo.ExternalLinks el ON el.Id=mi.ExternalLinkId AND el.ShaleClientId=mi.ShaleClientId AND ISNULL(el.IsDeleted,0)=0 LEFT JOIN dbo.Contacts rc ON rc.Id=mi.ReturnedOrReleasedToContactId AND rc.ShaleClientId=mi.ShaleClientId AND ISNULL(rc.IsDeleted,0)=0 LEFT JOIN dbo.Organizations ro ON ro.Id=mi.ReturnedOrReleasedToOrganizationId AND ro.ShaleClientId=mi.ShaleClientId AND ISNULL(ro.IsDeleted,0)=0
""".formatted(detail?"mi.Description,":"CAST(NULL AS nvarchar(max)) AS Description,", contactDisplayName("sc"), userDisplayName("ru"), detail?"mi.StorageLocation,":"CAST(NULL AS nvarchar(500)) AS StorageLocation,", detail?"mi.PhysicalCondition,":"CAST(NULL AS nvarchar(500)) AS PhysicalCondition,", contactDisplayName("rc"), detail?"mi.ReturnReleaseNotes,":"CAST(NULL AS nvarchar(max)) AS ReturnReleaseNotes,");}
    private static String userDisplayName(String alias){return "LTRIM(RTRIM(COALESCE("+alias+".name_first, '') + CASE WHEN COALESCE("+alias+".name_first, '') = '' OR COALESCE("+alias+".name_last, '') = '' THEN '' ELSE ' ' END + COALESCE("+alias+".name_last, '')))";}
    private static String contactDisplayName(String alias){return "COALESCE(NULLIF(LTRIM(RTRIM("+alias+".Name)), ''), NULLIF(LTRIM(RTRIM(CONCAT("+alias+".FirstName, ' ', "+alias+".LastName))), ''), NULLIF(LTRIM(RTRIM("+alias+".WorkName)), ''))";}
    private static MaterialItemSummaryDto mapSummary(ResultSet rs)throws SQLException{return new MaterialItemSummaryDto(rs.getLong("Id"),UUID.fromString(rs.getString("PublicId")),rs.getInt("ShaleClientId"),rs.getLong("CaseId"),(Long)rs.getObject("MaterialRequestId"),rs.getInt("MaterialTypeId"),rs.getString("MaterialTypeName"),rs.getString("MaterialTypeSystemKey"),rs.getString("Format"),rs.getString("Name"),(Integer)rs.getObject("ReceivedByUserId"),rs.getString("ReceivedByDisplayName"),ldt(rs,"ReceivedAt"),rs.getString("Completeness"),(Integer)rs.getObject("QuantityCount"),(Integer)rs.getObject("PageCount"),(Integer)rs.getObject("FileCount"),rs.getString("CustodyStatus"),ldt(rs,"UpdatedAt"),rs.getBytes("RowVer"),new MaterialItemSummaryDto.Card(rs.getString("TypeColor"),
        java.util.stream.Stream.of(rs.getString("SourceContactDisplayName"),rs.getString("SourceOrganizationName"),rs.getString("SourceText")).filter(v->v!=null&&!v.isBlank()).findFirst().orElse(null),
        rs.getString("LocationName"),rs.getString("LocationDetail"),rs.getString("HolderName"),
        ld(rs,"ExpectedReturnDate"),rs.getString("MaterialRequestTitle"),rs.getString("Preview"),rs.getString("ReceiverColor"),
        (Integer)rs.getObject("StorageLocationId"),(Integer)rs.getObject("SourceContactId"),(Integer)rs.getObject("SourceOrganizationId")));}
    private static MaterialItemDetailDto mapDetail(ResultSet rs)throws SQLException{return new MaterialItemDetailDto(rs.getLong("Id"),UUID.fromString(rs.getString("PublicId")),
        (Integer)rs.getObject("StorageLocationId"),rs.getString("CopyKind"),(Integer)rs.getObject("HolderUserId"),
        (Integer)rs.getObject("HolderContactId"),(Integer)rs.getObject("HolderOrganizationId"),rs.getString("HolderText"),
        ld(rs,"ExpectedReturnDate"),(Integer)rs.getObject("DispositionByUserId"),rs.getString("TrackingNumber"),rs.getInt("ShaleClientId"),rs.getLong("CaseId"),(Long)rs.getObject("MaterialRequestId"),rs.getString("MaterialRequestTitle"),rs.getInt("MaterialTypeId"),rs.getString("MaterialTypeName"),rs.getString("MaterialTypeSystemKey"),rs.getString("Format"),rs.getString("Name"),rs.getString("Description"),(Integer)rs.getObject("SourceContactId"),rs.getString("SourceContactDisplayName"),(Integer)rs.getObject("SourceOrganizationId"),rs.getString("SourceOrganizationName"),rs.getString("SourceText"),rs.getInt("ReceivedByUserId"),rs.getString("ReceivedByDisplayName"),ldt(rs,"ReceivedAt"),ld(rs,"RelevantStartDate"),ld(rs,"RelevantEndDate"),rs.getString("Completeness"),(Integer)rs.getObject("QuantityCount"),(Integer)rs.getObject("PageCount"),(Integer)rs.getObject("FileCount"),rs.getString("StorageLocation"),(Integer)rs.getObject("ExternalLinkId"),rs.getString("ExternalLinkDisplayName"),rs.getString("PhysicalCondition"),rs.getString("CustodyStatus"),ldt(rs,"ReturnedOrReleasedAt"),(Integer)rs.getObject("ReturnedOrReleasedToContactId"),rs.getString("ReturnedOrReleasedToContactDisplayName"),(Integer)rs.getObject("ReturnedOrReleasedToOrganizationId"),rs.getString("ReturnedOrReleasedToOrganizationName"),rs.getString("ReturnedOrReleasedToText"),rs.getString("ReturnReleaseMethod"),rs.getString("ReturnReleaseNotes"),ldt(rs,"CreatedAt"),rs.getInt("CreatedByUserId"),ldt(rs,"UpdatedAt"),(Integer)rs.getObject("UpdatedByUserId"),rs.getBytes("RowVer"));}
    private MaterialItemDetailDto findForUpdate(Connection con,int t,long caseId,long id)throws SQLException{try(PreparedStatement ps=con.prepareStatement(baseSelect(true).replace("MaterialItems mi JOIN","MaterialItems mi WITH (UPDLOCK,HOLDLOCK) JOIN")+" WHERE ISNULL(c.IsDeleted,0)=0 AND mi.ShaleClientId=? AND mi.CaseId=? AND mi.Id=? AND mi.IsDeleted=0")){ps.setInt(1,t);ps.setLong(2,caseId);ps.setLong(3,id);try(ResultSet rs=ps.executeQuery()){return rs.next()?mapDetail(rs):null;}}}
    private long insert(Connection con,CreateMaterialItemCommand c,UUID token)throws SQLException{try(PreparedStatement ps=con.prepareStatement("DECLARE @ids TABLE(Id bigint); INSERT dbo.MaterialItems (ShaleClientId,CaseId,MaterialRequestId,MaterialTypeId,Format,Name,Description,SourceContactId,SourceOrganizationId,SourceText,ReceivedByUserId,ReceivedAt,RelevantStartDate,RelevantEndDate,Completeness,QuantityCount,PageCount,FileCount,StorageLocation,ExternalLinkId,PhysicalCondition,CustodyStatus,CreatedByUserId,StorageLocationId,CopyKind,ReceiptToken) OUTPUT INSERTED.Id INTO @ids VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,CONVERT(uniqueidentifier,?)); SELECT Id FROM @ids")){int i=1;ps.setInt(i++,c.shaleClientId());ps.setLong(i++,c.caseId());setLong(ps,i++,c.materialRequestId());ps.setInt(i++,c.materialTypeId());ps.setString(i++,norm(c.format()));ps.setString(i++,blank(c.name()));ps.setString(i++,blank(c.description()));setInt(ps,i++,c.sourceContactId());setInt(ps,i++,c.sourceOrganizationId());ps.setString(i++,blank(c.sourceText()));ps.setInt(i++,c.receivedByUserId());setTs(ps,i++,c.receivedAt());setDate(ps,i++,c.relevantStartDate());setDate(ps,i++,c.relevantEndDate());ps.setString(i++,norm(c.completeness()));setInt(ps,i++,c.quantityCount());setInt(ps,i++,c.pageCount());setInt(ps,i++,c.fileCount());ps.setString(i++,blank(c.storageLocation()));setInt(ps,i++,c.externalLinkId());ps.setString(i++,blank(c.physicalCondition()));ps.setString(i++,norm(c.custodyStatus()));ps.setInt(i++,c.actorUserId());
        setInt(ps,i++,c.storageLocationId());
        ps.setString(i++,norm(c.copyKind()));
        ps.setString(i++,token==null?null:token.toString());
        boolean rows=ps.execute();
        while(!rows && ps.getUpdateCount()!=-1) rows=ps.getMoreResults();
        if(!rows) throw new SQLException("Receipt did not return an identifier");
        try(ResultSet rs=ps.getResultSet()){if(!rs.next()) throw new SQLException("Receipt missing");return rs.getLong(1);}}}
    private void validateRefs(Connection con,int t,long caseId,int mt,int user,Integer contact,Integer org,Integer link)throws SQLException{requireExists(con,"dbo.Cases","Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0",caseId,t);validateMaterialType(con,t,mt);validateUser(con,t,user);if(contact!=null)requireExists(con,"dbo.Contacts","Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0",contact,t);if(org!=null)requireExists(con,"dbo.Organizations","Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0",org,t);if(link!=null)validateExternalLink(con,t,caseId,link);}
    private void validateRecipient(Connection con,int t,Integer contact,Integer org)throws SQLException{if(contact!=null)requireExists(con,"dbo.Contacts","Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0",contact,t);if(org!=null)requireExists(con,"dbo.Organizations","Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0",org,t);}
    private void validateRequest(Connection con,int t,long caseId,long req)throws SQLException{try(PreparedStatement ps=con.prepareStatement("SELECT Id FROM dbo.MaterialRequests WITH (HOLDLOCK) WHERE Id=? AND ShaleClientId=? AND CaseId=? AND IsDeleted=0")){ps.setLong(1,req);ps.setInt(2,t);ps.setLong(3,caseId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())throw new IllegalArgumentException("Material request not found.");}}}
    private void validateExternalLink(Connection con,int t,long caseId,int link)throws SQLException{try(PreparedStatement ps=con.prepareStatement("SELECT 1 FROM dbo.ExternalLinks el WHERE el.Id=? AND el.ShaleClientId=? AND ISNULL(el.IsDeleted,0)=0 AND EXISTS (SELECT 1 FROM dbo.CaseLinks cl WHERE cl.ExternalLinkId=el.Id AND cl.ShaleClientId=el.ShaleClientId AND cl.CaseId=? AND ISNULL(cl.IsDeleted,0)=0)")){ps.setInt(1,link);ps.setInt(2,t);ps.setLong(3,caseId);try(ResultSet rs=ps.executeQuery()){if(!rs.next())throw new IllegalArgumentException("External link not found for this case.");}}}
    private void validateMaterialType(Connection con,int t,int id)throws SQLException{try(PreparedStatement ps=con.prepareStatement("SELECT ShaleClientId,SystemKey,IsActive,IsDeleted FROM dbo.MaterialTypes WHERE Id=? AND (ShaleClientId=? OR ShaleClientId IS NULL)")){ps.setInt(1,id);ps.setInt(2,t);try(ResultSet rs=ps.executeQuery()){if(!rs.next()||!rs.getBoolean("IsActive")||rs.getBoolean("IsDeleted"))throw new IllegalArgumentException("Material type is not active for this tenant.");String key=rs.getString("SystemKey");Integer owner=(Integer)rs.getObject("ShaleClientId");if(owner==null&&key!=null)try(PreparedStatement m=con.prepareStatement("SELECT 1 FROM dbo.MaterialTypes WHERE ShaleClientId=? AND SystemKey=?")){m.setInt(1,t);m.setString(2,key);try(ResultSet mr=m.executeQuery()){if(mr.next())throw new IllegalArgumentException("Material type is masked by tenant override.");}}}}}
    private static void validateCreate(CreateMaterialItemCommand c){if(c.copyKind()!=null && !Set.of("ORIGINAL","COPY","UNKNOWN").contains(norm(c.copyKind()))) throw new IllegalArgumentException("Invalid copy classification.");
        validateFormat(c.format());validateName(c.name());validateSource(c.sourceContactId(),c.sourceOrganizationId(),c.sourceText());validateDates(c.relevantStartDate(),c.relevantEndDate());validateCompleteness(c.completeness());validateCounts(c.quantityCount(),c.pageCount(),c.fileCount());validateCustody(c.custodyStatus());if(!Set.of("IN_FIRM_CUSTODY","UNKNOWN").contains(norm(c.custodyStatus())))throw new IllegalArgumentException("Receive before transfer or disposition.");if(c.receivedAt()!=null && c.receivedAt().isAfter(LocalDateTime.now(ZoneOffset.UTC)))throw new IllegalArgumentException("Future receipt date.");if(c.receivedAt()==null)throw new IllegalArgumentException("ReceivedAt is required.");}
    private static void validateUpdate(UpdateMaterialItemCommand c){if(c.copyKind()!=null && !Set.of("ORIGINAL","COPY","UNKNOWN").contains(norm(c.copyKind()))) throw new IllegalArgumentException("Invalid copy classification.");
        validateFormat(c.format());validateName(c.name());validateSource(c.sourceContactId(),c.sourceOrganizationId(),c.sourceText());validateDates(c.relevantStartDate(),c.relevantEndDate());validateCompleteness(c.completeness());validateCounts(c.quantityCount(),c.pageCount(),c.fileCount());}
    private static void validateFormat(String s){if(s==null || !Set.of("ELECTRONIC_FILE","PAPER","CD_DVD","EMAIL","PORTAL_ACCESS","PHYSICAL_OBJECT","OTHER").contains(norm(s)))throw new IllegalArgumentException("Invalid material item format.");}
    private static void validateCompleteness(String s){if(s==null || !Set.of("COMPLETE","PARTIAL","UNKNOWN","DUPLICATE","UNUSABLE","SUPERSEDED").contains(norm(s)))throw new IllegalArgumentException("Invalid completeness.");}
    private static void validateCustody(String s){if(s==null || !Set.of("IN_FIRM_CUSTODY","WITH_REVIEWER","RETURNED","RELEASED","DESTROYED","UNKNOWN").contains(norm(s)))throw new IllegalArgumentException("Invalid custody status.");}
    private static void validateMethod(String m){if(m==null || !Set.of("EMAIL","PHONE","FAX","MAIL","PORTAL","IN_PERSON","OTHER").contains(norm(m)))throw new IllegalArgumentException("Invalid return/release method.");}
    private static void validateName(String s){String b=blank(s);if(b==null)throw new IllegalArgumentException("Name is required.");if(b.length()>255)throw new IllegalArgumentException("Name is too long.");}
    private static void validateSource(Integer c,Integer o,String text){if((c==null?0:1)+(o==null?0:1)+(blank(text)==null?0:1)!=1)throw new IllegalArgumentException("Choose exactly one party.");if(blank(text)!=null&&blank(text).length()>255)throw new IllegalArgumentException("Source text is too long.");}
    private static void validateDates(LocalDate s,LocalDate e){if(s!=null&&e!=null&&s.isAfter(e))throw new IllegalArgumentException("Relevant start date must be on or before end date.");}
    private static void validateCounts(Integer... vals){if(vals[0]!=null&&vals[0]==0)throw new IllegalArgumentException("Quantity must be positive.");for(Integer v:vals)if(v!=null&&v<0)throw new IllegalArgumentException("Counts must be nonnegative.");}
    private void auditPhiCreate(Connection con,int actor,long id,CreateMaterialItemCommand c){phi.auditCreate(con,actor,"MaterialItems","Name",id,c.name());phi.auditCreate(con,actor,"MaterialItems","Description",id,c.description());phi.auditCreate(con,actor,"MaterialItems","SourceText",id,c.sourceText());phi.auditCreate(con,actor,"MaterialItems","RelevantStartDate",id,c.relevantStartDate());phi.auditCreate(con,actor,"MaterialItems","RelevantEndDate",id,c.relevantEndDate());phi.auditCreate(con,actor,"MaterialItems","StorageLocation",id,c.storageLocation());phi.auditCreate(con,actor,"MaterialItems","PhysicalCondition",id,c.physicalCondition());}
    private void auditPhiUpdate(Connection con,int actor,MaterialItemDetailDto o,UpdateMaterialItemCommand c){phi.auditUpdate(con,actor,"MaterialItems","Name",o.id(),o.name(),c.name());phi.auditUpdate(con,actor,"MaterialItems","Description",o.id(),o.description(),c.description());phi.auditUpdate(con,actor,"MaterialItems","SourceText",o.id(),o.sourceText(),c.sourceText());phi.auditUpdate(con,actor,"MaterialItems","RelevantStartDate",o.id(),o.relevantStartDate(),c.relevantStartDate());phi.auditUpdate(con,actor,"MaterialItems","RelevantEndDate",o.id(),o.relevantEndDate(),c.relevantEndDate());phi.auditUpdate(con,actor,"MaterialItems","PhysicalCondition",o.id(),o.physicalCondition(),c.physicalCondition());}
    private static Map<EntityActionAuditEvent.MetadataKey,Object> meta(int mt,Long req,String f,String comp,String cust,Integer q,Integer p,Integer files,boolean hasLink){var m=new EnumMap<EntityActionAuditEvent.MetadataKey,Object>(EntityActionAuditEvent.MetadataKey.class);m.put(EntityActionAuditEvent.MetadataKey.MATERIAL_TYPE_ID,mt);if(req!=null)m.put(EntityActionAuditEvent.MetadataKey.MATERIAL_REQUEST_ID,req);m.put(EntityActionAuditEvent.MetadataKey.ITEM_FORMAT,norm(f));m.put(EntityActionAuditEvent.MetadataKey.COMPLETENESS,norm(comp));m.put(EntityActionAuditEvent.MetadataKey.CUSTODY_STATUS,norm(cust));if(q!=null)m.put(EntityActionAuditEvent.MetadataKey.QUANTITY_COUNT,q);if(p!=null)m.put(EntityActionAuditEvent.MetadataKey.PAGE_COUNT,p);if(files!=null)m.put(EntityActionAuditEvent.MetadataKey.FILE_COUNT,files);m.put(EntityActionAuditEvent.MetadataKey.HAS_EXTERNAL_LINK,hasLink);return m;}
    private void audit(Connection con,int t,int actor,EntityActionAuditEvent.Action a,long id,long caseId,Map<EntityActionAuditEvent.MetadataKey,?> md)throws SQLException{var m=new EnumMap<EntityActionAuditEvent.MetadataKey,Object>(EntityActionAuditEvent.MetadataKey.class);m.put(EntityActionAuditEvent.MetadataKey.CASE_ID,caseId);if(md!=null)m.putAll(md);actionDao.append(con,EntityActionAuditEvent.now(t,actor,EntityActionAuditEvent.EntityType.MATERIAL_ITEM,id,a,EntityActionAuditEvent.EntityType.MATERIAL_ITEM,id,m));}
    private static void requireExists(Connection con,String table,String where,Object a,Object b)throws SQLException{try(PreparedStatement ps=con.prepareStatement("SELECT 1 FROM "+table+" WHERE "+where)){ps.setObject(1,a);ps.setObject(2,b);try(ResultSet rs=ps.executeQuery()){if(!rs.next())throw new IllegalArgumentException("Referenced record not found.");}}}
    private void validateUser(Connection con,int t,int u)throws SQLException{requireExists(con,"dbo.Users","Id=? AND ShaleClientId=? AND ISNULL(is_deleted,0)=0",u,t);} private static void touchCase(Connection con,long caseId,int t)throws SQLException{try(PreparedStatement ps=con.prepareStatement("UPDATE dbo.Cases SET UpdatedAt=SYSUTCDATETIME() WHERE Id=? AND ShaleClientId=?")){ps.setLong(1,caseId);ps.setInt(2,t);ps.executeUpdate();}}
    private static void verifyTenant(Connection con,int t)throws SQLException{try(PreparedStatement ps=con.prepareStatement("SELECT CAST(SESSION_CONTEXT(N'ShaleClientId') AS INT)");ResultSet rs=ps.executeQuery()){if(!rs.next()||rs.getInt(1)!=t)throw new IllegalStateException("ShaleClientId session context mismatch.");}}
    private static void assertRowVer(byte[] a,byte[] e){if(!Arrays.equals(a,e))throw new IllegalStateException("Material item changed.");} private static void requireRowVer(byte[] rv){if(rv==null||rv.length==0)throw new IllegalArgumentException("expectedRowVer is required.");}
    private static RuntimeException sqlFailure(SQLException e){return new IllegalStateException("Database operation failed.",e);} private static void rollback(Connection c){try{c.rollback();}catch(Exception ignored){}}
    private static String norm(String s){return s==null?null:s.trim().toUpperCase(Locale.ROOT);} private static String blank(String s){return s==null||s.trim().isEmpty()?null:s.trim();}
    private static LocalDateTime ldt(ResultSet rs,String c)throws SQLException{Timestamp t=rs.getTimestamp(c);return t==null?null:t.toLocalDateTime();} private static LocalDate ld(ResultSet rs,String c)throws SQLException{java.sql.Date d=rs.getDate(c);return d==null?null:d.toLocalDate();}
    private static void setTs(PreparedStatement ps,int i,LocalDateTime v)throws SQLException{if(v==null)ps.setNull(i,Types.TIMESTAMP);else ps.setTimestamp(i,Timestamp.valueOf(v));} private static void setDate(PreparedStatement ps,int i,LocalDate v)throws SQLException{if(v==null)ps.setNull(i,Types.DATE);else ps.setDate(i,java.sql.Date.valueOf(v));} private static void setInt(PreparedStatement ps,int i,Integer v)throws SQLException{if(v==null)ps.setNull(i,Types.INTEGER);else ps.setInt(i,v);} private static void setLong(PreparedStatement ps,int i,Long v)throws SQLException{if(v==null)ps.setNull(i,Types.BIGINT);else ps.setLong(i,v);} 
}
