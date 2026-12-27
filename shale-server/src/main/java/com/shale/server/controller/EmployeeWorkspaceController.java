package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.core.service.UserServicePort.*;
import com.shale.data.dao.*;
import com.shale.contracts.Directory.Receipt;
import com.shale.contracts.EmployeeWorkspace.*;
import com.shale.contracts.UserRecords.*;
import com.shale.server.controller.DirectoryController.Unit;
import java.util.*;
import java.sql.SQLException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/workspace/directory/employees")
public final class EmployeeWorkspaceController {
    private final DirectoryController directory;
    public EmployeeWorkspaceController(DirectoryController directory) { this.directory=directory; }

    private static void admin(Unit u) {
        if(!u.admin) throw new SecurityException();
    }

    private static UserDetailRow target(Unit u,int id) {
        var user=new UserDao(u.local).findById(id,u.tenant);
        if(user==null || user.shaleClientId()!=u.tenant || user.deleted())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return user;
    }

    @GetMapping("/team")
    public ResponseEntity<Team> team() {
        return directory.run(u -> new Team(new UserDao(u.local).listUsersForTenant(u.tenant)));
    }

    @GetMapping("/detail/{id}")
    public ResponseEntity<UserDetailRow> detail(@PathVariable("id") int id) {
        return directory.run(u -> target(u,id));
    }

    @GetMapping("/management/{inactive}")
    public ResponseEntity<Managed> management(@PathVariable("inactive") boolean inactive) {
        return directory.run(u -> {
            admin(u);
            var dao=new UserDao(u.local);
            return new Managed(dao.listUsersForManagement(inactive),
                    dao.listFirmWideRolesForAdministration(u.tenant,u.actor),
                    dao.listTenantUserFirmWideRoleAssignments(u.tenant,u.actor,inactive));
        });
    }

    @GetMapping("/cases/{id}")
    public ResponseEntity<Cases> cases(@PathVariable("id") int id) {
        return directory.run(u -> {
            target(u,id);
            return new Cases(u.cases.listActiveAssignedForUserDetail(u.tenant,id,Integer.MAX_VALUE));
        });
    }

    @GetMapping("/tasks/{id}")
    public ResponseEntity<Tasks> tasks(@PathVariable("id") int id) {
        return directory.run(u -> {
            target(u,id);
            var dao=new TaskDao(u.local);
            var rows=dao.listActiveTasksForAssigneeInTenant(u.tenant,id);
            var ids=rows.stream().map(TaskDao.AssignedUserTaskRow::taskId).toList();
            var people=new ArrayList<TaskDao.TaskAssignedTaskUserRow>();
            for(int i=0;i<ids.size();i+=500)
                people.addAll(dao.listAssignedUsersForTasks(ids.subList(i,Math.min(i+500,ids.size())),u.tenant));
            return new Tasks(rows,people);
        });
    }

    @GetMapping("/roles")
    public ResponseEntity<Definitions> roles() {
        return directory.run(u -> new Definitions(new UserDao(u.local).listFirmWideRolesForUserView(u.tenant,u.actor)));
    }

    @GetMapping("/definitions")
    public ResponseEntity<Definitions> definitions() {
        return directory.run(u -> {
            admin(u);
            return new Definitions(new UserDao(u.local).listFirmWideRolesForAdministration(u.tenant,u.actor));
        });
    }

    @GetMapping("/assignments/{id}")
    public ResponseEntity<Assignments> assignments(@PathVariable("id") int id) {
        return directory.run(u -> {
            target(u,id);
            return new Assignments(new UserDao(u.local).listUserFirmWideRoleAssignmentsForView(u.tenant,u.actor,id));
        });
    }

    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT); }

    private static boolean lock(Unit u,Version target) throws SQLException {
        if(target==null || target.userId()<=0 || target.rowVer()==null || target.rowVer().length!=8) throw new IllegalArgumentException();
        try(var q=u.c.prepareStatement("""
                SELECT RowVer,is_deleted FROM dbo.Users WITH(UPDLOCK,HOLDLOCK)
                WHERE ShaleClientId=? AND Id=? AND ISNULL(IsRemoved,0)=0
                """)) {
            q.setInt(1,u.tenant);
            q.setInt(2,target.userId());
            try(var r=q.executeQuery()) {
                if(!r.next() || !Arrays.equals(r.getBytes(1),target.rowVer())) throw conflict();
                return r.getBoolean(2);
            }
        }
    }

    @PostMapping("/profile/{key}")
    public ResponseEntity<Receipt> profile(@PathVariable("key") UUID key,@RequestBody UserProfileUpdateRequest q) {
        return directory.write(key,"employee-profile",q,false,u -> {
            if(q.shaleClientId()!=u.tenant || (!u.admin && q.userId()!=u.actor)) throw new SecurityException();
            lock(u,new Version(q.userId(),q.expectedRowVer()));
            target(u,q.userId());
            if(!new UserDao(u.local).updateBasicProfile(q)) throw conflict();
            return q.userId();
        });
    }

    @PostMapping("/create/{key}")
    public ResponseEntity<Receipt> create(@PathVariable("key") UUID key,@RequestBody Creation q) {
        requireNonce(q.nonce());
        return directory.write(key,"employee-create",q,true,u -> new UserDao(u.local).createUser(q.user(),true).id());
    }

    // The random nonce is part of the payload hash but never stored alongside it.
    private static void requireNonce(byte[] nonce) {
        if(nonce==null || nonce.length!=32) throw new IllegalArgumentException();
    }

    @PostMapping("/flags/{key}")
    public ResponseEntity<Receipt> flags(@PathVariable("key") UUID key,@RequestBody UserUpdateRequest q) {
        return directory.write(key,"employee-flags",q,true,u -> {
            lock(u,new Version(q.userId(),q.expectedRowVer()));
            new UserDao(u.local).updateManagedUser(q);
            return q.userId();
        });
    }

    @PostMapping("/edit/{key}")
    public ResponseEntity<Receipt> edit(@PathVariable("key") UUID key,@RequestBody Edit q) {
        return directory.write(key,"employee-edit",q,true,u -> {
            if(q.profile()==null || q.desired()==null || q.baseline()==null) throw new IllegalArgumentException();
            var user=q.profile();
            int id=user.userId();
            lock(u,new Version(id,user.expectedRowVer()));
            var dao=new UserDao(u.local);
            // Keep even the empty assignment range stable through reconciliation.
            try(var lock=u.c.prepareStatement("""
                    SELECT COUNT_BIG(*) FROM dbo.UserFirmWideRoleAssignments WITH(UPDLOCK,HOLDLOCK)
                    WHERE ShaleClientId=? AND UserId=?
                    """)) {
                lock.setInt(1,u.tenant);
                lock.setInt(2,id);
                try(var result=lock.executeQuery()){ result.next(); }
            }
            var previous=dao.listUserFirmWideRoleAssignments(u.tenant,u.actor,id);
            verifyAssignments(previous,q.baseline());
            var definitions=dao.listFirmWideRolesForAdministration(u.tenant,u.actor);
            var desired=new HashSet<>(q.desired());
            dao.updateManagedUser(user);
            for(var role:definitions) {
                if(role.builtIn() || role.deleted()) continue;
                var row=previous.stream().filter(a->a.definitionId()==role.id())
                        .min(Comparator.comparing(FirmWideRoleAssignment::deleted)).orElse(null);
                if(desired.remove(role.id())) {
                    if(row!=null && !row.deleted()) continue;
                    if(!role.active()) throw conflict();
                    if(row==null) dao.assignFirmWideRole(new FirmWideRoleAssignmentCommand(u.tenant,u.actor,id,role.id()));
                    else dao.restoreFirmWideRoleAssignment(lifecycle(u,row));
                } else if(row!=null && !row.deleted()) dao.removeFirmWideRoleAssignment(lifecycle(u,row));
            }
            if(!desired.isEmpty()) throw conflict();
            return id;
        });
    }

    static void verifyAssignments(List<FirmWideRoleAssignment> actual,List<FirmWideRoleAssignment> baseline) {
        if(baseline==null || actual.size()!=baseline.size()) throw conflict();
        var seen=new HashMap<Long,byte[]>();
        for(var row:actual) seen.put(row.id(),row.rowVer());
        for(var row:baseline) {
            if(row==null) throw conflict();
            var expected=seen.remove(row.id());
            if(expected==null || !Arrays.equals(row.rowVer(),expected)) throw conflict();
        }
    }

    private static FirmWideRoleAssignmentLifecycleCommand lifecycle(Unit u,FirmWideRoleAssignment row) {
        return new FirmWideRoleAssignmentLifecycleCommand(u.tenant,u.actor,row.id(),row.rowVer());
    }

    private static int audited(Unit u,int id,boolean changed,EntityActionAuditEvent.Action action) throws SQLException {
        if(!changed) throw conflict();
        new EntityActionAuditDao().append(u.c,EntityActionAuditEvent.now(u.tenant,u.actor,
                EntityActionAuditEvent.EntityType.USER,id,action,null,null,
                Map.of(EntityActionAuditEvent.MetadataKey.TARGET_USER_ID,id)));
        return id;
    }

    @PostMapping("/reset/{key}")
    public ResponseEntity<Receipt> reset(@PathVariable("key") UUID key,@RequestBody Reset q) {
        requireNonce(q.nonce());
        return directory.write(key,"employee-reset",q,true,u -> {
            if(lock(u,q.target())) throw conflict();
            int id=q.target().userId();
            return audited(u,id,new UserDao(u.local).resetPassword(id,q.password(),true),EntityActionAuditEvent.Action.UPDATED);
        });
    }

    @PostMapping("/remove/{key}")
    public ResponseEntity<Receipt> remove(@PathVariable("key") UUID key,@RequestBody Version q) {
        return directory.write(key,"employee-remove",q,true,u -> {
            lock(u,q);
            if(!new UserDao(u.local).removeUserFromTenant(q.userId(),q.rowVer())) throw conflict();
            return q.userId();
        });
    }

    @PostMapping("/deactivate/{key}")
    public ResponseEntity<Receipt> deactivate(@PathVariable("key") UUID key,@RequestBody Version q) {
        return directory.write(key,"employee-deactivate",q,true,u -> {
            if(lock(u,q)==true) throw conflict();
            return audited(u,q.userId(),new UserDao(u.local).deactivateUser(q.userId()),EntityActionAuditEvent.Action.DEACTIVATED);
        });
    }

    @PostMapping("/reactivate/{key}")
    public ResponseEntity<Receipt> reactivate(@PathVariable("key") UUID key,@RequestBody Version q) {
        return directory.write(key,"employee-reactivate",q,true,u -> {
            if(lock(u,q)==false) throw conflict();
            return audited(u,q.userId(),new UserDao(u.local).reactivateUser(q.userId()),EntityActionAuditEvent.Action.ACTIVATED);
        });
    }

    @PostMapping("/role-add/{key}")
    public ResponseEntity<Receipt> addRole(@PathVariable("key") UUID key,@RequestBody CreateFirmWideRoleCommand q) {
        return directory.write(key,"employee-role-add",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            return new UserDao(u.local).createFirmWideRole(q).id();
        });
    }

    @PostMapping("/role-rename/{key}")
    public ResponseEntity<Receipt> renameRole(@PathVariable("key") UUID key,@RequestBody RenameFirmWideRoleCommand q) {
        return directory.write(key,"employee-role-rename",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            return new UserDao(u.local).renameFirmWideRole(q).id();
        });
    }

    @PostMapping("/role-enable/{key}")
    public ResponseEntity<Receipt> enableRole(@PathVariable("key") UUID key,@RequestBody FirmWideRoleLifecycleCommand q) {
        return directory.write(key,"employee-role-enable",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            return new UserDao(u.local).setFirmWideRoleActive(q,true).id();
        });
    }

    @PostMapping("/role-disable/{key}")
    public ResponseEntity<Receipt> disableRole(@PathVariable("key") UUID key,@RequestBody FirmWideRoleLifecycleCommand q) {
        return directory.write(key,"employee-role-disable",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            return new UserDao(u.local).setFirmWideRoleActive(q,false).id();
        });
    }

    @PostMapping("/role-delete/{key}")
    public ResponseEntity<Receipt> deleteRole(@PathVariable("key") UUID key,@RequestBody FirmWideRoleLifecycleCommand q) {
        return directory.write(key,"employee-role-delete",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            new UserDao(u.local).deleteFirmWideRole(q);
            return u.actor;
        });
    }

    @PostMapping("/role-assign/{key}")
    public ResponseEntity<Receipt> assignRole(@PathVariable("key") UUID key,@RequestBody FirmWideRoleAssignmentCommand q) {
        return directory.write(key,"employee-role-assign",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            return Math.toIntExact(new UserDao(u.local).assignFirmWideRole(q).id());
        });
    }

    @PostMapping("/role-unassign/{key}")
    public ResponseEntity<Receipt> unassignRole(@PathVariable("key") UUID key,@RequestBody FirmWideRoleAssignmentLifecycleCommand q) {
        return directory.write(key,"employee-role-unassign",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            new UserDao(u.local).removeFirmWideRoleAssignment(q);
            return u.actor;
        });
    }

    @PostMapping("/role-restore/{key}")
    public ResponseEntity<Receipt> restoreRole(@PathVariable("key") UUID key,@RequestBody FirmWideRoleAssignmentLifecycleCommand q) {
        return directory.write(key,"employee-role-restore",q,true,u -> {
            if(q.shaleClientId()!=u.tenant || q.actorUserId()!=u.actor) throw new SecurityException();
            return Math.toIntExact(new UserDao(u.local).restoreFirmWideRoleAssignment(q).id());
        });
    }
}
