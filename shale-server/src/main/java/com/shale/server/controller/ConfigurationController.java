package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.core.dto.*;
import com.shale.core.service.*;
import com.shale.core.service.CaseServicePort.*;
import com.shale.core.service.ContactServicePort.*;
import com.shale.core.service.OrganizationServicePort.*;
import com.shale.core.service.TaskPolicyConfigurationServicePort.*;
import com.shale.core.service.UserDictionaryServicePort.UserDictionaryWord;
import java.util.*;
import com.shale.data.dao.*;
import com.shale.contracts.Directory.Receipt;
import com.shale.data.dao.EntityActionAuditEvent.Action;
import com.shale.data.dao.EntityActionAuditEvent.EntityType;
import com.shale.contracts.ConfigurationWorkspace.*;
import com.shale.data.service.adapter.*;
import com.shale.server.controller.DirectoryController.Unit;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/workspace/directory/config")
public final class ConfigurationController {
    private final DirectoryController directory;
    private final ObjectMapper json;
    public ConfigurationController(DirectoryController directory,ObjectMapper json){
        this.directory=directory;
        this.json=json;
    }
    private static void admin(Unit u){
        if(!u.admin)throw new SecurityException();
    }
    private static void scope(Unit u,int tenant,int actor){
        if(tenant!=u.tenant || actor!=u.actor)throw new SecurityException();
    }
    private static void check(boolean current){
        if(!current)throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    private static int audit(Unit u,EntityType type,int id,Action action)throws java.sql.SQLException{
        new EntityActionAuditDao().append(u.c,EntityActionAuditEvent.now(u.tenant,u.actor,type,id,
                action,null,null,Map.of()));
        return id;
    }

    private String digest(Object values) throws Exception {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsBytes(values)));
    }

    @GetMapping("/contacts/{category}")
    public ResponseEntity<Contacts> contacts(@PathVariable("category") DefinitionCategory category){
        return directory.run(u->{
            admin(u);
            return new Contacts(new ContactServiceAdapter(u.people)
                    .listDefinitionsForAdministration(category,u.tenant,u.actor));
        });
    }

    @GetMapping("/organizations")
    public ResponseEntity<Organizations> organizations(){
        return directory.run(u->{
            admin(u);
            return new Organizations(new OrganizationServiceAdapter(u.firms,u.cases)
                    .listOrganizationTypesForAdministration(u.tenant,u.actor));
        });
    }

    @GetMapping("/mappings")
    public ResponseEntity<Mappings> mappings(){
        return directory.run(u->{
            admin(u);
            return new Mappings(new CaseServiceAdapter(new CaseDao(u.local))
                    .listCaseDateSemanticRoleMappings(u.tenant,u.actor));
        });
    }

    @PostMapping("/map/{key}")
    public ResponseEntity<Receipt> map(@PathVariable("key") UUID key,@RequestBody SaveCaseDateSemanticRoleMappingCommand q){
        return directory.write(key,"config-map",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new CaseServiceAdapter(new CaseDao(u.local)).saveCaseDateSemanticRoleMapping(q).effectiveTypeId();
        });
    }

    @PostMapping("/reset/{key}")
    public ResponseEntity<Receipt> reset(@PathVariable("key") UUID key,@RequestBody ResetCaseDateSemanticRoleMappingCommand q){
        return directory.write(key,"config-reset",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            new CaseServiceAdapter(new CaseDao(u.local)).resetCaseDateSemanticRoleMapping(q);
            return u.actor;
        });
    }

    @GetMapping("/policy")
    public ResponseEntity<TaskPolicyConfiguration> policy(){
        return directory.run(u->{
            admin(u);
            return new TaskPolicyConfigurationDao(u.local).load(u.tenant,u.actor);
        });
    }

    @PostMapping("/policy/{key}")
    public ResponseEntity<Receipt> policy(@PathVariable("key") UUID key,@RequestBody UpdateTaskPolicyCommand q){
        return directory.write(key,"config-policy",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return Math.toIntExact(new TaskPolicyConfigurationDao(u.local).update(q).id());
        });
    }

    @GetMapping("/words")
    public ResponseEntity<Words> words(){
        return directory.run(u->new Words(new UserDictionaryWordDao(u.local).listWords(u.tenant,u.actor,u.actor)));
    }
    @PostMapping("/addWord/{key}")
    public ResponseEntity<Receipt> addWord(@PathVariable("key") UUID key,@RequestBody Word q){
        return directory.write(key,"config-word-add",q,false,u->Math.toIntExact(
                new UserDictionaryWordDao(u.local).addWord(u.tenant,u.actor,q.word(),u.actor).id()));
    }
    @PostMapping("/removeWord/{key}")
    public ResponseEntity<Receipt> removeWord(@PathVariable("key") UUID key,@RequestBody Word q){
        return directory.write(key,"config-word-remove",q,false,u->{
            var dao=new UserDictionaryWordDao(u.local);
            try(var p=u.c.prepareStatement("SELECT Id FROM dbo.UserDictionaryWords WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=? AND UserId=? AND Id=?")){
                p.setInt(1,u.tenant);p.setInt(2,u.actor);p.setLong(3,q.id());
                try(var r=p.executeQuery()){check(r.next());}
            }
            check(dao.listWords(u.tenant,u.actor,u.actor).stream().anyMatch(w->w.id()==q.id() && w.normalizedWord().equals(q.word())));
            dao.removeWord(u.tenant,u.actor,q.word(),u.actor);
            return u.actor;
        });
    }

    @PostMapping("/createDefinition/{key}")
    public ResponseEntity<Receipt> createDefinition(@PathVariable("key") UUID key,@RequestBody CreateDefinitionCommand q){
        return directory.write(key,"config-createDefinition",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new ContactServiceAdapter(u.people).createDefinition(q).definitionId();
        });
    }

    @PostMapping("/updateDefinition/{key}")
    public ResponseEntity<Receipt> updateDefinition(@PathVariable("key") UUID key,@RequestBody UpdateDefinitionCommand q){
        return directory.write(key,"config-updateDefinition",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new ContactServiceAdapter(u.people).updateDefinition(q).definitionId();
        });
    }

    @PostMapping("/setDefinitionActive/{key}")
    public ResponseEntity<Receipt> setDefinitionActive(@PathVariable("key") UUID key,@RequestBody DefinitionLifecycleCommand q){
        return directory.write(key,"config-setDefinitionActive",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new ContactServiceAdapter(u.people).setDefinitionActive(q).definitionId();
        });
    }

    @PostMapping("/removeDefinition/{key}")
    public ResponseEntity<Receipt> removeDefinition(@PathVariable("key") UUID key,@RequestBody DefinitionLifecycleCommand q){
        return directory.write(key,"config-removeDefinition",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new ContactServiceAdapter(u.people).removeDefinition(q).definitionId();
        });
    }

    @PostMapping("/restoreDefinition/{key}")
    public ResponseEntity<Receipt> restoreDefinition(@PathVariable("key") UUID key,@RequestBody DefinitionLifecycleCommand q){
        return directory.write(key,"config-restoreDefinition",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new ContactServiceAdapter(u.people).restoreDefinition(q).definitionId();
        });
    }

    @PostMapping("/createOrganizationType/{key}")
    public ResponseEntity<Receipt> createOrganizationType(@PathVariable("key") UUID key,@RequestBody CreateOrganizationTypeCommand q){
        return directory.write(key,"config-createOrganizationType",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new OrganizationServiceAdapter(u.firms,u.cases).createOrganizationType(q).organizationTypeId();
        });
    }

    @PostMapping("/updateOrganizationType/{key}")
    public ResponseEntity<Receipt> updateOrganizationType(@PathVariable("key") UUID key,@RequestBody UpdateOrganizationTypeCommand q){
        return directory.write(key,"config-updateOrganizationType",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new OrganizationServiceAdapter(u.firms,u.cases).updateOrganizationType(q).organizationTypeId();
        });
    }

    @PostMapping("/setOrganizationTypeActive/{key}")
    public ResponseEntity<Receipt> setOrganizationTypeActive(@PathVariable("key") UUID key,@RequestBody OrganizationTypeLifecycleCommand q){
        return directory.write(key,"config-setOrganizationTypeActive",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new OrganizationServiceAdapter(u.firms,u.cases).setOrganizationTypeActive(q).organizationTypeId();
        });
    }

    @PostMapping("/removeOrganizationType/{key}")
    public ResponseEntity<Receipt> removeOrganizationType(@PathVariable("key") UUID key,@RequestBody OrganizationTypeLifecycleCommand q){
        return directory.write(key,"config-removeOrganizationType",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new OrganizationServiceAdapter(u.firms,u.cases).removeOrganizationType(q).organizationTypeId();
        });
    }

    @PostMapping("/restoreOrganizationType/{key}")
    public ResponseEntity<Receipt> restoreOrganizationType(@PathVariable("key") UUID key,@RequestBody OrganizationTypeLifecycleCommand q){
        return directory.write(key,"config-restoreOrganizationType",q,true,u->{
            scope(u,q.shaleClientId(),q.actorUserId());
            return new OrganizationServiceAdapter(u.firms,u.cases).restoreOrganizationType(q).organizationTypeId();
        });
    }

    private StatusesPage statusesSnapshot(Unit u,boolean lock) throws Exception {
        admin(u);
        if(lock) {
            try(var p=u.c.prepareStatement("SELECT COUNT_BIG(*) FROM dbo.Statuses WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=? OR ShaleClientId IS NULL")){
                p.setInt(1,u.tenant);
                try(var r=p.executeQuery()){r.next();}
            }
        }
        var service=new CaseServiceAdapter(new CaseDao(u.local));
        var effective=service.listCaseStatuses(u.tenant,true);
        var tenant=service.listTenantCaseStatuses(u.tenant,true);
        return new StatusesPage(effective,tenant,digest(List.of(effective,tenant)));
    }

    @GetMapping("/statuses")
    public ResponseEntity<StatusesPage> statuses(){
        return directory.run(u->statusesSnapshot(u,false));
    }

    @PostMapping("/createCaseStatus/{key}")
    public ResponseEntity<Receipt> createCaseStatus(@PathVariable("key") UUID key,@RequestBody Change<CaseStatusCommand> value){
        return directory.write(key,"config-createCaseStatus",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            scope(u,q.shaleClientId(),u.actor);
            check(statusesSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return audit(u,EntityType.CASE_STATUS,service.createCaseStatus(q).id(),Action.CREATED);
        });
    }

    @PostMapping("/updateCaseStatus/{key}")
    public ResponseEntity<Receipt> updateCaseStatus(@PathVariable("key") UUID key,@RequestBody Change<CaseStatusCommand> value){
        return directory.write(key,"config-updateCaseStatus",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            scope(u,q.shaleClientId(),u.actor);
            check(statusesSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return audit(u,EntityType.CASE_STATUS,service.updateCaseStatus(q).id(),Action.UPDATED);
        });
    }

    @PostMapping("/restoreCaseStatus/{key}")
    public ResponseEntity<Receipt> restoreCaseStatus(@PathVariable("key") UUID key,@RequestBody Change<StatusLifecycleCommand> value){
        return directory.write(key,"config-restoreCaseStatus",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            scope(u,q.shaleClientId(),q.actorUserId());
            check(statusesSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return service.restoreCaseStatus(q).id();
        });
    }

    @PostMapping("/removeCaseStatus/{key}")
    public ResponseEntity<Receipt> removeCaseStatus(@PathVariable("key") UUID key,@RequestBody Change<StatusLifecycleCommand> value){
        return directory.write(key,"config-removeCaseStatus",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            scope(u,q.shaleClientId(),q.actorUserId());
            check(statusesSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            service.removeCaseStatus(q);
            return u.actor;
        });
    }

    @PostMapping("/reorderCaseStatuses/{key}")
    public ResponseEntity<Receipt> reorderCaseStatuses(@PathVariable("key") UUID key,@RequestBody Change<Order> value){
        return directory.write(key,"config-reorderCaseStatuses",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            check(statusesSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            if(q.first()==q.second())throw new IllegalArgumentException();
            service.reorderCaseStatuses(u.tenant,q.first(),q.second());
            audit(u,EntityType.CASE_STATUS,q.first(),Action.REORDERED);
            return audit(u,EntityType.CASE_STATUS,q.second(),Action.REORDERED);
        });
    }

    private AreasPage areasSnapshot(Unit u,boolean lock) throws Exception {
        admin(u);
        if(lock) {
            try(var p=u.c.prepareStatement("SELECT COUNT_BIG(*) FROM dbo.PracticeAreas WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=? OR ShaleClientId IS NULL")){
                p.setInt(1,u.tenant);
                try(var r=p.executeQuery()){r.next();}
            }
        }
        var service=new CaseServiceAdapter(new CaseDao(u.local));
        var effective=service.listPracticeAreas(u.tenant,true);
        var tenant=service.listTenantPracticeAreas(u.tenant,true);
        return new AreasPage(effective,tenant,digest(List.of(effective,tenant)));
    }

    @GetMapping("/areas")
    public ResponseEntity<AreasPage> areas(){
        return directory.run(u->areasSnapshot(u,false));
    }

    @PostMapping("/createPracticeArea/{key}")
    public ResponseEntity<Receipt> createPracticeArea(@PathVariable("key") UUID key,@RequestBody Change<PracticeAreaCommand> value){
        return directory.write(key,"config-createPracticeArea",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            scope(u,q.shaleClientId(),u.actor);
            check(areasSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return audit(u,EntityType.PRACTICE_AREA,service.createPracticeArea(q).id(),Action.CREATED);
        });
    }

    @PostMapping("/updatePracticeArea/{key}")
    public ResponseEntity<Receipt> updatePracticeArea(@PathVariable("key") UUID key,@RequestBody Change<PracticeAreaCommand> value){
        return directory.write(key,"config-updatePracticeArea",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            scope(u,q.shaleClientId(),u.actor);
            check(areasSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            return audit(u,EntityType.PRACTICE_AREA,service.updatePracticeArea(q).id(),Action.UPDATED);
        });
    }

    @PostMapping("/deactivatePracticeArea/{key}")
    public ResponseEntity<Receipt> deactivatePracticeArea(@PathVariable("key") UUID key,@RequestBody Change<Integer> value){
        return directory.write(key,"config-deactivatePracticeArea",value,true,u->{
            var q=Objects.requireNonNull(value.command());
            check(areasSnapshot(u,true).version().equals(value.version()));
            var service=new CaseServiceAdapter(new CaseDao(u.local));
            service.deactivatePracticeArea(u.tenant,q);
            return audit(u,EntityType.PRACTICE_AREA,q,Action.DEACTIVATED);
        });
    }

    private static final Map<String,String> NOTIFICATIONS=Map.ofEntries(
            Map.entry("TASK_ASSIGNED_TO_ME","notifications.task.assigned.enabled"),
            Map.entry("TASK_DUE_OVERDUE","notifications.task.overdue.enabled"),
            Map.entry("TASK_DUE_TODAY","notifications.task.due_today.enabled"),
            Map.entry("TASK_DUE_TOMORROW","notifications.task.due_tomorrow.enabled"),
            Map.entry("APP_UPDATES","notifications.app_updates.enabled"),
            Map.entry("CONNECTIVITY_STATUS","notifications.connectivity.enabled"),
            Map.entry("TASK_DUE_OVERDUE_BANNER","notifications.task.overdue.banner"),
            Map.entry("TASK_DUE_TODAY_BANNER","notifications.task.due_today.banner"),
            Map.entry("APP_UPDATES_BANNER","notifications.app_updates.banner"),
            Map.entry("CONNECTIVITY_BANNER","notifications.connectivity.banner"),
            Map.entry("CASE_ACTIVITY","notifications.case.activity.enabled"));

    private Notifications preferences(Unit u,boolean lock)throws Exception {
        if(lock){
            try(var p=u.c.prepareStatement("SELECT COUNT_BIG(*) FROM dbo.UserPreferences WITH(UPDLOCK,HOLDLOCK) WHERE ShaleClientId=? AND UserId=?")){
                p.setInt(1,u.tenant);p.setInt(2,u.actor);
                try(var r=p.executeQuery()){r.next();}
            }
        }
        var values=new TreeMap<String,Boolean>();
        for(var row:new UserPreferencesDao(u.local).listPreferencesForUser(u.tenant,u.actor)){
            NOTIFICATIONS.forEach((name,key)->{
                if(key.equals(row.preferenceKey()))values.put(name,Boolean.valueOf(row.preferenceValue()));
            });
        }
        return new Notifications(values,digest(values));
    }

    @GetMapping("/notifications")
    public ResponseEntity<Notifications> preferences(){
        return directory.run(u->preferences(u,false));
    }

    @PostMapping("/notifications/{key}")
    public ResponseEntity<Receipt> preferences(@PathVariable("key") UUID key,@RequestBody Notifications q){
        return directory.write(key,"config-notifications",q,false,u->{
            check(preferences(u,true).version().equals(q.version()));
            if(q.values()==null || q.values().isEmpty())throw new IllegalArgumentException();
            var changes=new TreeMap<String,UserPreferencesDao.PreferenceValue>();
            q.values().forEach((name,value)->{
                if(!NOTIFICATIONS.containsKey(name)||value==null)throw new IllegalArgumentException();
                changes.put(NOTIFICATIONS.get(name),new UserPreferencesDao.PreferenceValue(value.toString(),"BOOLEAN"));
            });
            new UserPreferencesDao(u.local).upsertPreferences(u.tenant,u.actor,changes,u.actor);
            return u.actor;
        });
    }
}
