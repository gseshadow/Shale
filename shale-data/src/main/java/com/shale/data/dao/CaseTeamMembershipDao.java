package com.shale.data.dao;

import static com.shale.data.dao.EntityActionAuditEvent.Action.*;
import static com.shale.data.dao.EntityActionAuditEvent.EntityType.*;

import java.sql.*;
import java.time.Instant;
import java.util.*;

import com.shale.core.dto.CaseTeamMemberRoleDto;
import com.shale.core.dto.CaseTeamMembershipDto;
import com.shale.core.runtime.DbSessionProvider;
import com.shale.core.service.CaseServicePort.*;

/** Owns atomic membership/role mutations. CaseUsers remains membership authority. */
public final class CaseTeamMembershipDao {
	private static final String RESPONSIBLE_ATTORNEY = "responsible_attorney";
	private final DbSessionProvider db;
	private final EntityActionAuditDao audit = new EntityActionAuditDao();
	public CaseTeamMembershipDao(DbSessionProvider db) { this.db=Objects.requireNonNull(db); }

	public List<CaseTeamMembershipDto> list(int tenant,int actor,long caseId) {
        return list(tenant,actor,caseId,false);
    }
    public List<CaseTeamMembershipDto> listRemoved(int tenant,int actor,long caseId) {
        return list(tenant,actor,caseId,true);
    }
    private List<CaseTeamMembershipDto> list(int tenant,int actor,long caseId,boolean removed) {
		try(Connection c=db.requireConnection()) { requireContext(c,tenant); requireActor(c,tenant,actor); requireCase(c,tenant,caseId);
			var members=new LinkedHashMap<Long,Mutable>();
			try(var p=c.prepareStatement("""
				SELECT cu.Id,cu.CaseId,cu.UserId,cu.RoleId,cu.IsPrimary,cu.RowVer,
				 LTRIM(RTRIM(CONCAT(u.name_first,' ',u.name_last))) DisplayName
				FROM dbo.CaseUsers cu JOIN dbo.Users u ON u.id=cu.UserId AND u.ShaleClientId=cu.ShaleClientId
				WHERE cu.ShaleClientId=? AND cu.CaseId=? AND cu.TeamRemovedAt IS %s NULL ORDER BY cu.Id""".formatted(removed?"NOT":""))) {
				p.setInt(1,tenant);p.setLong(2,caseId);try(var r=p.executeQuery()){while(r.next()){long id=r.getLong("Id");members.put(id,new Mutable(id,r.getLong("CaseId"),r.getInt("UserId"),r.getString("DisplayName"),(Integer)r.getObject("RoleId"),r.getBoolean("IsPrimary"),r.getBytes("RowVer")));}}
			}
			if(!members.isEmpty())try(var p=c.prepareStatement("""
				SELECT a.Id,a.CaseUserId,a.CaseTeamRoleDefinitionId,d.SystemKey,d.Name,d.IsActive,d.IsDeleted,
				 a.IsDeleted,a.CreatedAt,a.UpdatedAt,a.RowVer
				FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId
				WHERE a.ShaleClientId=? AND a.CaseId=? ORDER BY d.SortOrder,d.Id,a.Id""")) {
				p.setInt(1,tenant);p.setLong(2,caseId);try(var r=p.executeQuery()){while(r.next()){var m=members.get(r.getLong("CaseUserId"));if(m!=null)m.roles.add(new CaseTeamMemberRoleDto(r.getLong("Id"),r.getInt("CaseTeamRoleDefinitionId"),r.getString("SystemKey"),r.getString("Name"),r.getBoolean(6),r.getBoolean(7),r.getBoolean(8),instant(r,"CreatedAt"),instant(r,"UpdatedAt"),r.getBytes("RowVer")));}}
			}
			return members.values().stream().map(Mutable::dto).toList();
		}catch(SQLException e){throw failure("list case team",e);}
	}

	public CaseTeamMembershipDto add(CaseTeamMemberCommand x){long membershipId=tx(x.tenantId(),c->{requireActor(c,x.tenantId(),x.actorUserId());requireCase(c,x.tenantId(),x.caseId());requireUser(c,x.tenantId(),x.userId());lockResponsible(c,x.tenantId(),x.caseId());try(var p=c.prepareStatement("SELECT 1 FROM dbo.CaseUsers WHERE ShaleClientId=? AND CaseId=? AND UserId=?")){p.setInt(1,x.tenantId());p.setLong(2,x.caseId());p.setInt(3,x.userId());try(var r=p.executeQuery()){if(r.next())throw new IllegalStateException("User is already a case-team member.");}}
		try(var p=c.prepareStatement("INSERT dbo.CaseUsers(CaseId,UserId,RoleId,IsPrimary,Notes,CreatedAt,UpdatedAt,ShaleClientId) OUTPUT inserted.Id VALUES(?,?,NULL,0,NULL,SYSUTCDATETIME(),SYSUTCDATETIME(),?)")){p.setLong(1,x.caseId());p.setInt(2,x.userId());p.setInt(3,x.tenantId());try(var r=p.executeQuery()){r.next();long id=r.getLong(1);event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER,id,ADDED,x.caseId());timeline(c,x.caseId(),x.tenantId(),x.actorUserId(),CaseTimelineWriter.CASE_TEAM_MEMBER_ADDED,"Team member added");}}
		try(var p=c.prepareStatement("SELECT Id FROM dbo.CaseUsers WHERE ShaleClientId=? AND CaseId=? AND UserId=?")){p.setInt(1,x.tenantId());p.setLong(2,x.caseId());p.setInt(3,x.userId());try(var r=p.executeQuery()){r.next();return r.getLong(1);}}});return list(x.tenantId(),x.actorUserId(),x.caseId()).stream().filter(m->m.membershipId()==membershipId).findFirst().orElseThrow();}

	public void assign(CaseTeamMemberRoleCommand x){tx(x.tenantId(),c->{requireActor(c,x.tenantId(),x.actorUserId());membership(c,x.tenantId(),x.caseId(),x.membershipId(),null);Def d=effectiveDefinition(c,x.tenantId(),x.roleDefinitionId());
			lockResponsible(c,x.tenantId(),x.caseId());
            if(RESPONSIBLE_ATTORNEY.equals(d.key)) throw new IllegalArgumentException("Change Responsible Attorney in Overview.");
			Long deleted=null;try(var p=c.prepareStatement("SELECT Id FROM dbo.CaseTeamMemberRoles WHERE ShaleClientId=? AND CaseUserId=? AND CaseTeamRoleDefinitionId=?")){p.setInt(1,x.tenantId());p.setLong(2,x.membershipId());p.setInt(3,x.roleDefinitionId());try(var r=p.executeQuery()){if(r.next())deleted=r.getLong(1);}}
			long id;if(deleted!=null){try(var p=c.prepareStatement("UPDATE dbo.CaseTeamMemberRoles SET IsDeleted=0,DeletedAt=NULL,DeletedByUserId=NULL,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE Id=? AND IsDeleted=1")){p.setInt(1,x.actorUserId());p.setLong(2,deleted);if(p.executeUpdate()!=1)throw new IllegalStateException("Role is already assigned.");}id=deleted;event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER_ROLE,id,RESTORED,x.caseId());}
			else try(var p=c.prepareStatement("INSERT dbo.CaseTeamMemberRoles(ShaleClientId,CaseId,CaseUserId,CaseTeamRoleDefinitionId,RoleDefinitionTenantKey,CreatedByUserId) OUTPUT inserted.Id VALUES(?,?,?,?,?,?)")){p.setInt(1,x.tenantId());p.setLong(2,x.caseId());p.setLong(3,x.membershipId());p.setInt(4,x.roleDefinitionId());p.setInt(5,d.owner==null?0:d.owner);p.setInt(6,x.actorUserId());try(var r=p.executeQuery()){r.next();id=r.getLong(1);}event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER_ROLE,id,ADDED,x.caseId());}
			if(d.legacy!=null)syncLegacyOnAssign(c,x.membershipId(),d.legacy,RESPONSIBLE_ATTORNEY.equals(d.key));
			timeline(c,x.caseId(),x.tenantId(),x.actorUserId(),RESPONSIBLE_ATTORNEY.equals(d.key)?CaseTimelineWriter.RESPONSIBLE_ATTORNEY_CHANGED:CaseTimelineWriter.CASE_TEAM_ROLE_ASSIGNED,RESPONSIBLE_ATTORNEY.equals(d.key)?"Responsible Attorney changed":"Team role assigned");return null;});}

	public void removeRole(CaseTeamMemberRoleLifecycleCommand x){tx(x.tenantId(),c->{requireActor(c,x.tenantId(),x.actorUserId());membership(c,x.tenantId(),x.caseId(),x.membershipId(),null);String key;Integer legacy;
		try(var p=c.prepareStatement("SELECT d.SystemKey,d.LegacyRoleId FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId WHERE a.Id=? AND a.ShaleClientId=? AND a.CaseUserId=? AND a.IsDeleted=0 AND a.RowVer=?")){p.setLong(1,x.assignmentId());p.setInt(2,x.tenantId());p.setLong(3,x.membershipId());p.setBytes(4,x.rowVer());try(var r=p.executeQuery()){if(!r.next())throw new IllegalStateException("Role assignment changed or was removed.");key=r.getString(1);legacy=(Integer)r.getObject(2);}}
        protect(c,x.tenantId(),x.caseId(),x.membershipId(),key);
		try(var p=c.prepareStatement("UPDATE dbo.CaseTeamMemberRoles SET IsDeleted=1,DeletedAt=SYSUTCDATETIME(),DeletedByUserId=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE Id=? AND RowVer=?")){p.setInt(1,x.actorUserId());p.setInt(2,x.actorUserId());p.setLong(3,x.assignmentId());p.setBytes(4,x.rowVer());if(p.executeUpdate()!=1)throw new IllegalStateException("Role assignment changed or was removed.");}
		if(legacy!=null)try(var p=c.prepareStatement("UPDATE dbo.CaseUsers SET RoleId=NULL,IsPrimary=0,UpdatedAt=SYSUTCDATETIME() WHERE Id=? AND RoleId=?")){p.setLong(1,x.membershipId());p.setInt(2,legacy);p.executeUpdate();}
		event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER_ROLE,x.assignmentId(),REMOVED,x.caseId());timeline(c,x.caseId(),x.tenantId(),x.actorUserId(),RESPONSIBLE_ATTORNEY.equals(key)?CaseTimelineWriter.RESPONSIBLE_ATTORNEY_CHANGED:CaseTimelineWriter.CASE_TEAM_ROLE_REMOVED,RESPONSIBLE_ATTORNEY.equals(key)?"Responsible Attorney changed":"Team role removed");return null;});}

	public void removeMember(CaseTeamMemberLifecycleCommand x) { lifecycle(x,false); }
    public void restoreMember(CaseTeamMemberLifecycleCommand x) { lifecycle(x,true); }

    private void lifecycle(CaseTeamMemberLifecycleCommand x,boolean restore) {
        tx(x.tenantId(),c->{
            requireActor(c,x.tenantId(),x.actorUserId());
            requireCase(c,x.tenantId(),x.caseId());
            lockResponsible(c,x.tenantId(),x.caseId());
            changeRemoval(c,x,restore);
            return null;
        });
    }

    private void changeRemoval(Connection c,CaseTeamMemberLifecycleCommand x,boolean restore) throws SQLException {
        String operation=restore ? "TeamRemovedAt=NULL,TeamRemovedByUserId=NULL" :
                "TeamRemovedAt=SYSUTCDATETIME(),TeamRemovedByUserId=?";
        String condition=restore ? """
            AND m.TeamRemovedAt IS NOT NULL
            AND EXISTS(SELECT 1 FROM dbo.Users u WHERE u.id=m.UserId AND u.ShaleClientId=m.ShaleClientId AND ISNULL(u.is_deleted,0)=0)
            AND NOT EXISTS(SELECT 1 FROM dbo.ActiveCaseUsers a WHERE a.ShaleClientId=m.ShaleClientId
                 AND a.CaseId=m.CaseId AND a.UserId=m.UserId)
            """ : "AND m.TeamRemovedAt IS NULL AND ISNULL(m.IsPrimary,0)=0";
        try(var p=c.prepareStatement("UPDATE m SET "+operation+",UpdatedAt=SYSUTCDATETIME() FROM dbo.CaseUsers m "
                +"WHERE m.ShaleClientId=? AND m.CaseId=? AND m.Id=? AND m.RowVer=? "+condition)) {
            int i=1;
            if(!restore)p.setInt(i++,x.actorUserId());
            p.setInt(i++,x.tenantId());
            p.setLong(i++,x.caseId());
            p.setLong(i++,x.membershipId());
            p.setBytes(i,x.rowVer());
            if(p.executeUpdate()!=1) throw new IllegalStateException("Membership changed or required by a primary assignment. Check Overview.");
        }
        event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER,x.membershipId(),restore?RESTORED:REMOVED,x.caseId());
        timeline(c,x.caseId(),x.tenantId(),x.actorUserId(),restore?CaseTimelineWriter.CASE_TEAM_MEMBER_ADDED:
                CaseTimelineWriter.CASE_TEAM_MEMBER_REMOVED,restore?"Team member restored":"Team member removed");
    }


	/** Complete-team reconciliation. All validation, compatibility writes, audit and timeline writes share this transaction. */
	public List<CaseTeamMembershipDto> updateTeam(CaseTeamUpdateCommand x){
		Objects.requireNonNull(x,"command");
		Set<Integer> users=new HashSet<>();
		for(var m:x.members()){if(!users.add(m.userId()))throw new IllegalArgumentException("A user may appear only once in the staged team.");if(m.membershipId()<0)throw new IllegalArgumentException("Invalid membership identity.");if(new HashSet<>(m.roleDefinitionIds()).size()!=m.roleDefinitionIds().size())throw new IllegalArgumentException("A role may be assigned only once per member.");}
		tx(x.tenantId(),c->{requireActor(c,x.tenantId(),x.actorUserId());requireCase(c,x.tenantId(),x.caseId());lockResponsible(c,x.tenantId(),x.caseId());
			verifySnapshot(c,x);
            validateStaged(c,x);
			Map<Long,byte[]> existing=new LinkedHashMap<>();try(var p=c.prepareStatement("SELECT Id,RowVer FROM dbo.ActiveCaseUsers WITH (UPDLOCK,HOLDLOCK) WHERE ShaleClientId=? AND CaseId=?")){p.setInt(1,x.tenantId());p.setLong(2,x.caseId());try(var r=p.executeQuery()){while(r.next())existing.put(r.getLong(1),r.getBytes(2));}}
			Set<Long> retained=new HashSet<>();
			for(var desired:x.members()){
				requireUser(c,x.tenantId(),desired.userId()); long memberId=desired.membershipId();
				if(memberId==0){rejectRemoved(c,x.tenantId(),x.caseId(),desired.userId());try(var p=c.prepareStatement("INSERT dbo.CaseUsers(CaseId,UserId,RoleId,IsPrimary,Notes,CreatedAt,UpdatedAt,ShaleClientId) OUTPUT inserted.Id VALUES(?,?,NULL,0,NULL,SYSUTCDATETIME(),SYSUTCDATETIME(),?)")){p.setLong(1,x.caseId());p.setInt(2,desired.userId());p.setInt(3,x.tenantId());try(var r=p.executeQuery()){r.next();memberId=r.getLong(1);}}event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER,memberId,ADDED,x.caseId());timeline(c,x.caseId(),x.tenantId(),x.actorUserId(),CaseTimelineWriter.CASE_TEAM_MEMBER_ADDED,"Team member added");}
				else {byte[] current=existing.get(memberId);if(current==null||!Arrays.equals(current,desired.membershipRowVer()))throw new IllegalStateException("Team membership changed. Reload and try again.");try(var p=c.prepareStatement("SELECT 1 FROM dbo.ActiveCaseUsers WHERE Id=? AND UserId=?")){p.setLong(1,memberId);p.setInt(2,desired.userId());try(var r=p.executeQuery()){if(!r.next())throw new IllegalStateException("Team membership identity changed.");}}}
				retained.add(memberId); reconcileRoles(c,x,memberId,desired.roleDefinitionIds());
			}
			for(var entry:existing.entrySet()) if(!retained.contains(entry.getKey())) {
                changeRemoval(c,new CaseTeamMemberLifecycleCommand(x.tenantId(),x.actorUserId(),x.caseId(),entry.getKey(),entry.getValue()),false);
            }
			return null;});return list(x.tenantId(),x.actorUserId(),x.caseId());
	}

	private void reconcileRoles(Connection c,CaseTeamUpdateCommand x,long memberId,List<Integer> desiredIds)throws SQLException{
		Map<Integer,RoleCurrent> current=new HashMap<>();try(var p=c.prepareStatement("SELECT a.Id,a.CaseTeamRoleDefinitionId,a.IsDeleted,d.SystemKey,d.LegacyRoleId FROM dbo.CaseTeamMemberRoles a JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId WHERE a.ShaleClientId=? AND a.CaseUserId=? ORDER BY a.IsDeleted DESC,a.Id")){p.setInt(1,x.tenantId());p.setLong(2,memberId);try(var r=p.executeQuery()){while(r.next())current.put(r.getInt(2),new RoleCurrent(r.getLong(1),r.getBoolean(3),r.getString(4),(Integer)r.getObject(5)));}}
		Set<Integer> desired=new LinkedHashSet<>(desiredIds);
		for(var e:current.entrySet())if(!e.getValue().deleted&&!desired.contains(e.getKey())){RoleCurrent old=e.getValue();try(var p=c.prepareStatement("UPDATE dbo.CaseTeamMemberRoles SET IsDeleted=1,DeletedAt=SYSUTCDATETIME(),DeletedByUserId=?,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE Id=? AND IsDeleted=0")){p.setInt(1,x.actorUserId());p.setInt(2,x.actorUserId());p.setLong(3,old.id);p.executeUpdate();}if(old.legacy!=null)try(var p=c.prepareStatement("UPDATE dbo.CaseUsers SET RoleId=NULL,IsPrimary=0,UpdatedAt=SYSUTCDATETIME() WHERE Id=? AND RoleId=?")){p.setLong(1,memberId);p.setInt(2,old.legacy);p.executeUpdate();}event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER_ROLE,old.id,REMOVED,x.caseId());timeline(c,x.caseId(),x.tenantId(),x.actorUserId(),RESPONSIBLE_ATTORNEY.equals(old.key)?CaseTimelineWriter.RESPONSIBLE_ATTORNEY_CHANGED:CaseTimelineWriter.CASE_TEAM_ROLE_REMOVED,RESPONSIBLE_ATTORNEY.equals(old.key)?"Responsible Attorney changed":"Team role removed");}
		for(int roleId:desired){RoleCurrent old=current.get(roleId);if(old!=null&&!old.deleted)continue;Def d=effectiveDefinition(c,x.tenantId(),roleId);long id;if(old!=null){try(var p=c.prepareStatement("UPDATE dbo.CaseTeamMemberRoles SET IsDeleted=0,DeletedAt=NULL,DeletedByUserId=NULL,UpdatedAt=SYSUTCDATETIME(),UpdatedByUserId=? WHERE Id=? AND IsDeleted=1")){p.setInt(1,x.actorUserId());p.setLong(2,old.id);p.executeUpdate();}id=old.id;event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER_ROLE,id,RESTORED,x.caseId());}else{try(var p=c.prepareStatement("INSERT dbo.CaseTeamMemberRoles(ShaleClientId,CaseId,CaseUserId,CaseTeamRoleDefinitionId,RoleDefinitionTenantKey,CreatedByUserId) OUTPUT inserted.Id VALUES(?,?,?,?,?,?)")){p.setInt(1,x.tenantId());p.setLong(2,x.caseId());p.setLong(3,memberId);p.setInt(4,roleId);p.setInt(5,d.owner==null?0:d.owner);p.setInt(6,x.actorUserId());try(var r=p.executeQuery()){r.next();id=r.getLong(1);}}event(c,x.tenantId(),x.actorUserId(),CASE_TEAM_MEMBER_ROLE,id,ADDED,x.caseId());}if(d.legacy!=null)syncLegacyOnAssign(c,memberId,d.legacy,RESPONSIBLE_ATTORNEY.equals(d.key));timeline(c,x.caseId(),x.tenantId(),x.actorUserId(),RESPONSIBLE_ATTORNEY.equals(d.key)?CaseTimelineWriter.RESPONSIBLE_ATTORNEY_CHANGED:CaseTimelineWriter.CASE_TEAM_ROLE_ASSIGNED,RESPONSIBLE_ATTORNEY.equals(d.key)?"Responsible Attorney changed":"Team role assigned");}
	}
	private record RoleCurrent(long id,boolean deleted,String key,Integer legacy){}

	public void changePrimary(PrimaryChange change) {
        tx(change.tenantId(), c -> { changePrimary(c, change); return null; });
    }

    void changePracticeAndAttorney(long id,int tenant,int actor,int practice,int user) {
        tx(tenant,c->{
            requireActor(c,tenant,actor);
            requireCase(c,tenant,id);
            Integer expected=seats(c,tenant,id).stream()
                    .filter(s->s.primary && "attorney".equals(requiredKey(s.role)))
                    .map(Seat::user).findFirst().orElse(null);
            try(var p=c.prepareStatement("""
                UPDATE dbo.Cases SET PracticeAreaId=?,UpdatedAt=SYSUTCDATETIME()
                WHERE Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0 AND EXISTS(
                    SELECT 1 FROM dbo.PracticeAreas WHERE Id=? AND (ShaleClientId=? OR ShaleClientId IS NULL)
                    AND IsActive=1 AND IsDeleted=0)""")) {
                p.setInt(1,practice);
                p.setLong(2,id);
                p.setInt(3,tenant);
                p.setInt(4,practice);
                p.setInt(5,tenant);
                if(p.executeUpdate()!=1) throw new IllegalArgumentException("Case or practice area unavailable.");
            }
            changePrimary(c,new PrimaryChange(tenant,actor,id,PrimaryResponsibility.RESPONSIBLE_ATTORNEY,user,expected));
            return null;
        });
    }

    private static void rejectRemoved(Connection c,int tenant,long caseId,int user) throws SQLException {
        try(var p=c.prepareStatement("SELECT 1 FROM dbo.CaseUsers WHERE ShaleClientId=? AND CaseId=? AND UserId=? AND TeamRemovedAt IS NOT NULL")) {
            p.setInt(1,tenant);
            p.setLong(2,caseId);
            p.setInt(3,user);
            try(var r=p.executeQuery()) {
                if(r.next())throw new IllegalStateException("Restore this member from Parties before assigning them.");
            }
        }
    }

    private static void protect(Connection c,int tenant,long caseId,long member,String key) throws SQLException {
        if (RESPONSIBLE_ATTORNEY.equals(key)) throw new IllegalArgumentException("Change Responsible Attorney in Overview.");
        for (Seat seat:seats(c,tenant,caseId)) {
            if (seat.id==member && seat.primary && key!=null && Objects.equals(key,requiredKey(seat.role)))
                throw new IllegalArgumentException("Change the primary assignment in Overview first.");
        }
    }

    static String requiredKey(Integer role) {
        if (Objects.equals(role,com.shale.core.semantics.RoleSemantics.ROLE_RESPONSIBLE_ATTORNEY)) return "attorney";
        if (Objects.equals(role,com.shale.core.semantics.RoleSemantics.ROLE_LEGAL_ASSISTANT)) return "legal_assistant";
        return null;
    }

    private static void verifySnapshot(Connection c,CaseTeamUpdateCommand x) throws SQLException {
        Map<Long,byte[]> members=new HashMap<>(), assignments=new HashMap<>();
        for(var row:x.baseline()) {
            members.put(row.membershipId(),row.rowVer());
            for(var role:row.roles()) assignments.put(role.id(),role.rowVer());
        }
        verifyVersions(c,x,members,"SELECT Id,RowVer FROM dbo.ActiveCaseUsers WITH (UPDLOCK,HOLDLOCK) WHERE ShaleClientId=? AND CaseId=?");
        verifyVersions(c,x,assignments,"SELECT Id,RowVer FROM dbo.CaseTeamMemberRoles WITH (UPDLOCK,HOLDLOCK) WHERE ShaleClientId=? AND CaseId=? AND CaseUserId IN (SELECT Id FROM dbo.ActiveCaseUsers)");
    }

    private static void verifyVersions(Connection c,CaseTeamUpdateCommand x,Map<Long,byte[]> expected,String sql) throws SQLException {
        try(var p=c.prepareStatement(sql)) {
            p.setInt(1,x.tenantId());
            p.setLong(2,x.caseId());
            try(var r=p.executeQuery()) {
                while(r.next()) {
                    if(!Arrays.equals(expected.remove(r.getLong(1)),r.getBytes(2)))
                        throw new IllegalStateException("Team changed. Reload before saving.");
                }
            }
        }
        if(!expected.isEmpty()) throw new IllegalStateException("Team changed. Reload before saving.");
    }

    private static void validateStaged(Connection c,CaseTeamUpdateCommand x) throws SQLException {
        var seats=seats(c,x.tenantId(),x.caseId());
        for (Seat seat:seats) {
            var desired=x.members().stream().filter(m->m.membershipId()==seat.id).findFirst().orElse(null);
            if (desired==null && seat.primary) throw new IllegalArgumentException("Change the primary assignment in Overview first.");
            if (x.members().stream().anyMatch(m->m.membershipId()==0 && m.userId()==seat.user))
                throw new IllegalStateException("This member is already on the case. Reload the team.");
        }
        for(var m:x.members()) {
            Seat seat=seats.stream().filter(row->row.id==m.membershipId()).findFirst().orElse(null);
            String required=seat!=null && seat.primary ? requiredKey(seat.role) : null;
            boolean responsible=false, ordinary=false;
            for(int id:m.roleDefinitionIds()) {
                try(var p=c.prepareStatement("SELECT SystemKey FROM dbo.CaseTeamRoleDefinitions WHERE Id=? AND (ShaleClientId=? OR ShaleClientId IS NULL)")) {
                    p.setInt(1,id);
                    p.setInt(2,x.tenantId());
                    try(var r=p.executeQuery()) {
                        if(!r.next()) throw new IllegalArgumentException("A staged role is inaccessible.");
                        responsible |= RESPONSIBLE_ATTORNEY.equals(r.getString(1));
                        ordinary |= required!=null && required.equals(r.getString(1));
                    }
                }
            }
            if (responsible != "attorney".equals(required) || (required!=null && !ordinary))
                throw new IllegalArgumentException("Change primary assignments in Overview first.");
        }
    }

    private record Seat(long id, int user, Integer role, boolean primary) {}

    private static List<Seat> seats(Connection c, int tenant, long caseId) throws SQLException {
        lockResponsible(c,tenant,caseId);
        List<Seat> rows = new ArrayList<>();
        try (var p = c.prepareStatement("""
                SELECT Id,UserId,RoleId,IsPrimary FROM dbo.ActiveCaseUsers WITH (UPDLOCK,HOLDLOCK)
                WHERE ShaleClientId=? AND CaseId=? ORDER BY Id""")) {
            p.setInt(1,tenant);
            p.setLong(2,caseId);
            try (var r = p.executeQuery()) {
                while (r.next()) rows.add(new Seat(r.getLong(1),r.getInt(2),(Integer)r.getObject(3),r.getBoolean(4)));
            }
        }
        return rows;
    }

    // Intake calls this overload inside its existing transaction.
    void changePrimary(Connection c, PrimaryChange x) throws SQLException {
        int t=x.tenantId(), actor=x.actorUserId();
        long id=x.caseId();
        requireContext(c,t);
        requireActor(c,t,actor);
        requireCase(c,t,id);
        boolean attorney=x.responsibility()==PrimaryResponsibility.RESPONSIBLE_ATTORNEY;
        int role=attorney ? com.shale.core.semantics.RoleSemantics.ROLE_RESPONSIBLE_ATTORNEY
                          : com.shale.core.semantics.RoleSemantics.ROLE_LEGAL_ASSISTANT;
        String ordinary=attorney ? "attorney" : "legal_assistant";
        Seat old=null, target=null;
        for (Seat row:seats(c,t,id)) {
            if (row.primary && Objects.equals(row.role,role)) {
                if (old!=null) throw new IllegalStateException("Resolve duplicate primary assignments first.");
                old=row;
            }
            if (Objects.equals(row.user,x.userId())) {
                if (target!=null || (row.primary && !Objects.equals(row.role,role)))
                    throw new IllegalStateException("Review conflicting memberships before changing this assignment.");
                target=row;
            }
        }
        if (!Objects.equals(old==null ? null : old.user,x.expectedUserId()))
            throw new IllegalStateException("Primary assignment changed. Reload the case.");
        var context=new CaseTeamUpdateCommand(t,actor,id,List.of(),List.of());
        if (x.userId()!=null) {
            requireUser(c,t,x.userId());
            if (attorney) try (var p=c.prepareStatement("SELECT 1 FROM dbo.Users WHERE ShaleClientId=? AND id=? AND is_attorney=1")) {
                p.setInt(1,t);
                p.setInt(2,x.userId());
                try(var r=p.executeQuery()) {
                    if (!r.next()) throw new IllegalArgumentException("Select an eligible attorney.");
                }
            }
        }
        if (old!=null && old!=target) {
            inherit(c,context,old,ordinary,false);
            project(c,t,id,old.id,attorney ? com.shale.core.semantics.RoleSemantics.ROLE_ATTORNEY : role,false);
        }
        if (x.userId()!=null) {
            if (target==null) {
                rejectRemoved(c,t,id,x.userId());
                try (var p=c.prepareStatement("""
                        INSERT dbo.CaseUsers(ShaleClientId,CaseId,UserId,RoleId,IsPrimary,CreatedAt,UpdatedAt)
                        OUTPUT inserted.Id VALUES(?,?,?,NULL,0,SYSUTCDATETIME(),SYSUTCDATETIME())""")) {
                    p.setInt(1,t);
                    p.setLong(2,id);
                    p.setInt(3,x.userId());
                    try(var r=p.executeQuery()) {
                        if (!r.next()) throw new SQLException("Membership insert failed.");
                        target=new Seat(r.getLong(1),x.userId(),null,false);
                    }
                }
                event(c,t,actor,CASE_TEAM_MEMBER,target.id,ADDED,id);
            }
            inherit(c,context,target,ordinary,attorney);
            project(c,t,id,target.id,role,true);
        }
        try (var p=c.prepareStatement("UPDATE dbo.Cases SET UpdatedAt=SYSUTCDATETIME() WHERE ShaleClientId=? AND Id=?")) {
            p.setInt(1,t);
            p.setLong(2,id);
            if(p.executeUpdate()!=1) throw new SQLException("Case changed.");
        }
        if(old!=null && old!=target) auditResponsibility(c,x,old.user,false);
        if(target!=null && old!=target) auditResponsibility(c,x,target.user,true);
    }

    private void auditResponsibility(Connection c,PrimaryChange change,int user,boolean primary) throws SQLException {
        audit.append(c,EntityActionAuditEvent.now(change.tenantId(),change.actorUserId(),CASE,change.caseId(),
                EntityActionAuditEvent.Action.UPDATED,null,null,Map.of(
                    EntityActionAuditEvent.MetadataKey.CASE_ID,change.caseId(),
                    EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,user,
                    EntityActionAuditEvent.MetadataKey.SEMANTIC_ROLE,change.responsibility().name(),
                    EntityActionAuditEvent.MetadataKey.PRIMARY,primary)));
    }

    private static void project(Connection c,int tenant,long caseId,long member,int role,boolean primary) throws SQLException {
        try(var p=c.prepareStatement("""
                UPDATE dbo.CaseUsers SET RoleId=?,IsPrimary=?,UpdatedAt=SYSUTCDATETIME()
                WHERE ShaleClientId=? AND CaseId=? AND Id=?""")) {
            p.setInt(1,role);
            p.setBoolean(2,primary);
            p.setInt(3,tenant);
            p.setLong(4,caseId);
            p.setLong(5,member);
            if(p.executeUpdate()!=1) throw new SQLException("Membership changed.");
        }
    }

    private void inherit(Connection c,CaseTeamUpdateCommand x,Seat seat,String ordinary,boolean responsible) throws SQLException {
        List<Integer> ids=new ArrayList<>();
        Set<String> keys=new HashSet<>();
        boolean legacyCovered=seat.role==null || seat.primary;
        try(var p=c.prepareStatement("""
                SELECT d.Id,d.SystemKey,d.LegacyRoleId FROM dbo.CaseTeamMemberRoles a
                JOIN dbo.CaseTeamRoleDefinitions d ON d.Id=a.CaseTeamRoleDefinitionId
                WHERE a.ShaleClientId=? AND a.CaseId=? AND a.CaseUserId=? AND a.IsDeleted=0""")) {
            p.setInt(1,x.tenantId());
            p.setLong(2,x.caseId());
            p.setLong(3,seat.id);
            try(var r=p.executeQuery()) {
                while(r.next()) {
                    String key=r.getString(2);
                    if (RESPONSIBLE_ATTORNEY.equals(key) && !responsible && ordinary.equals("attorney")) continue;
                    ids.add(r.getInt(1));
                    keys.add(key);
                    legacyCovered |= Objects.equals(seat.role,r.getObject(3));
                }
            }
        }
        if (!legacyCovered) ids.add(resolve(c,x.tenantId(),null,seat.role));
        if (!keys.contains(ordinary)) ids.add(resolve(c,x.tenantId(),ordinary,null));
        if (responsible && !keys.contains(RESPONSIBLE_ATTORNEY))
            ids.add(resolve(c,x.tenantId(),RESPONSIBLE_ATTORNEY,null));
        reconcileRoles(c,x,seat.id,ids);
    }

    private static int resolve(Connection c,int tenant,String key,Integer legacy) throws SQLException {
        try(var p=c.prepareStatement("""
                SELECT TOP (1) Id FROM dbo.CaseTeamRoleDefinitions
                WHERE (ShaleClientId=? OR ShaleClientId IS NULL) AND IsDeleted=0
                  AND (SystemKey=? OR LegacyRoleId=?) ORDER BY ShaleClientId DESC,Id""")) {
            p.setInt(1,tenant);
            p.setString(2,key);
            p.setObject(3,legacy,java.sql.Types.INTEGER);
            try(var r=p.executeQuery()) {
                if(!r.next()) throw new IllegalStateException("Required team role is unavailable.");
                return r.getInt(1);
            }
        }
    }

    private static void lockResponsible(Connection c,int tenant,long caseId)throws SQLException{try(var p=c.prepareStatement("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=10000; IF @r<0 THROW 56641,'Responsible Attorney assignment is busy.',1;")){p.setString(1,"CASE_RESPONSIBLE_ATTORNEY:"+tenant+":"+caseId);p.executeUpdate();}}
	private static void syncLegacyOnAssign(Connection c,long member,int role,boolean primary)throws SQLException{try(var p=c.prepareStatement("UPDATE dbo.CaseUsers SET RoleId=CASE WHEN ?=1 OR RoleId IS NULL OR RoleId=? THEN ? ELSE RoleId END,IsPrimary=CASE WHEN ?=1 THEN 1 ELSE IsPrimary END,UpdatedAt=SYSUTCDATETIME() WHERE Id=?")){p.setBoolean(1,primary);p.setInt(2,role);p.setInt(3,role);p.setBoolean(4,primary);p.setLong(5,member);p.executeUpdate();}}
	private Def effectiveDefinition(Connection c,int t,int id)throws SQLException{try(var p=c.prepareStatement("""
		SELECT d.ShaleClientId,d.SystemKey,d.LegacyRoleId FROM dbo.CaseTeamRoleDefinitions d WHERE d.Id=? AND (d.ShaleClientId=? OR d.ShaleClientId IS NULL) AND d.IsActive=1 AND d.IsDeleted=0
		AND (d.ShaleClientId IS NOT NULL OR NOT EXISTS(SELECT 1 FROM dbo.CaseTeamRoleDefinitions o WHERE o.ShaleClientId=? AND o.SystemKey=d.SystemKey AND o.IsDeleted=0))""")){p.setInt(1,id);p.setInt(2,t);p.setInt(3,t);try(var r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Role definition is inactive, deleted, inaccessible, or overridden.");return new Def((Integer)r.getObject(1),r.getString(2),(Integer)r.getObject(3));}}}
	private static void membership(Connection c,int t,long caseId,long id,byte[] ver)throws SQLException{String sql="SELECT 1 FROM dbo.ActiveCaseUsers WHERE Id=? AND ShaleClientId=? AND CaseId=?"+(ver==null?"":" AND RowVer=?");try(var p=c.prepareStatement(sql)){p.setLong(1,id);p.setInt(2,t);p.setLong(3,caseId);if(ver!=null)p.setBytes(4,ver);try(var r=p.executeQuery()){if(!r.next())throw new IllegalStateException("Team membership was not found or changed.");}}}
	private static void requireContext(Connection c,int t)throws SQLException{try(var p=c.prepareStatement("SELECT CAST(SESSION_CONTEXT(N'ShaleClientId') AS int)" );var r=p.executeQuery()){if(!r.next()||r.getInt(1)!=t)throw new IllegalStateException("Requested tenant does not match session context.");}}
	private static void requireActor(Connection c,int tenant,int actor) throws SQLException {
        requireUser(c,tenant,actor);
        try(var p=c.prepareStatement("SELECT TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'))");var r=p.executeQuery()) {
            if(!r.next() || r.getInt(1)!=actor) throw new SecurityException("Authenticated actor required.");
        }
    }
    private static void requireUser(Connection c,int tenant,int user) throws SQLException {
        try(var p=c.prepareStatement("SELECT 1 FROM dbo.Users WHERE id=? AND ShaleClientId=? AND ISNULL(is_deleted,0)=0")) {
            p.setInt(1,user);
            p.setInt(2,tenant);
            try(var r=p.executeQuery()) {
                if(!r.next()) throw new IllegalArgumentException("Select an available tenant user.");
            }
        }
    }
    private static void requireCase(Connection c,int t,long id)throws SQLException{try(var p=c.prepareStatement("SELECT 1 FROM dbo.Cases WHERE Id=? AND ShaleClientId=? AND ISNULL(IsDeleted,0)=0")){p.setLong(1,id);p.setInt(2,t);try(var r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Case is unavailable for tenant.");}}}
	private void event(Connection c,int t,int actor,EntityActionAuditEvent.EntityType type,long id,EntityActionAuditEvent.Action action,long caseId)throws SQLException{audit.append(c,EntityActionAuditEvent.now(t,actor,type,id,action,CASE,caseId,Map.of(EntityActionAuditEvent.MetadataKey.CASE_ID,caseId)));}
	private static void timeline(Connection c,long id,int t,int a,String type,String title)throws SQLException{CaseTimelineWriter.append(c,id,t,a,type,title,null);}
	private <T>T tx(int tenant,SqlWork<T>w){try(Connection c=db.requireConnection()){requireContext(c,tenant);c.setAutoCommit(false);try{T out=w.run(c);c.commit();return out;}catch(SQLException e){c.rollback();throw e;}catch(RuntimeException e){c.rollback();throw e;}finally{c.setAutoCommit(true);}}catch(SQLException e){throw failure("change case team",e);}}
	private static RuntimeException failure(String operation,SQLException e){return new RuntimeException("Failed to "+operation,e);}
	private static Instant instant(ResultSet r,String n)throws SQLException{Timestamp t=r.getTimestamp(n);return t==null?null:t.toInstant();}
	private interface SqlWork<T>{T run(Connection c)throws SQLException;}
	private record Def(Integer owner,String key,Integer legacy){}
	private static final class Mutable{final long id,caseId;final int user;final String name;final Integer legacy;final boolean primary;final byte[] version;final List<CaseTeamMemberRoleDto> roles=new ArrayList<>();Mutable(long i,long c,int u,String n,Integer l,boolean p,byte[]v){id=i;caseId=c;user=u;name=n;legacy=l;primary=p;version=v;}CaseTeamMembershipDto dto(){return new CaseTeamMembershipDto(id,caseId,user,name,legacy,primary,version,roles);}}
}
