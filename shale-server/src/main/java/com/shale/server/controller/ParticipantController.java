package com.shale.server.controller;

import com.shale.contracts.SuggestionBounds;

import com.shale.contracts.*;

import com.shale.core.service.CaseServicePort.*;
import com.shale.core.service.PartyAssignments.*;
import com.shale.data.dao.*;
import com.shale.contracts.Directory.Receipt;
import com.shale.contracts.ParticipantView.*;
import com.shale.data.service.adapter.CaseServiceAdapter;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** All participant work uses the directory transaction, including the final session fence. */
@RestController
@RequestMapping("/api/workspace/directory/participants")
public final class ParticipantController {
    private final DirectoryController directory;

    public ParticipantController(DirectoryController directory) {
        this.directory = directory;
    }

    private static CaseServiceAdapter service(DirectoryController.Unit u) {
        return new CaseServiceAdapter(new CaseDao(u.local));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ParticipantView> view(@PathVariable("id") int id) {
        return directory.run(u -> {
            // The legacy participant policy requires an active tenant user and an active case.
            var cases = new CaseDao(u.local);
            var api = service(u);
            var entries = api.participants(new Context(u.tenant, u.actor, id));
            var result = new ParticipantView(api.partyCatalog(u.tenant, u.actor), entries,
                    cases.listCaseParties(id, true), api.listCaseTeamMemberships(u.tenant, u.actor, id),
                    api.listAssignableTeamRoles(u.tenant, u.actor), api.removedTeamMembers(u.tenant, u.actor, id),
                    cases.listUsersForTenant(u.tenant), cases.listAttorneysForTenant(u.tenant));
            new AuditLogDao(u.local).appendPhiWriteAudit(u.actor, 1, (long) id, "Case.Parties.Read", 4,
                    "action=READ;screen=Case.Parties", null);
            return result;
        });
    }

    @PostMapping("/choices")
    public ResponseEntity<Directory.Links> choices(@RequestBody ParticipantView.Lookup q) {
        if (q.text()==null || q.text().isBlank() || q.text().length()>512) throw new IllegalArgumentException();
        return directory.run(u -> {
            var bound = new SuggestionBounds(5);
            var rows = q.firms()
                    ? u.firms.searchOrganizations(q.text(),bound).stream()
                        .map(o -> new Directory.Entry(o.getId(),o.getName(),o.getPhone(),o.getEmail())).toList()
                    : u.people.searchContacts(u.tenant,q.text(),bound).stream()
                        .map(p -> new Directory.Entry(p.id(),p.displayName(),p.phone(),p.email())).toList();
            return new Directory.Links(rows,false);
        });
    }

    @GetMapping("/catalog")
    public ResponseEntity<Catalog> catalog() {
        return directory.run(u -> service(u).partyCatalog(u.tenant, u.actor));
    }

    @GetMapping("/roles")
    public ResponseEntity<Definitions> roles() {
        return directory.run(u -> {
            if (!u.admin) throw new SecurityException();
            return new Definitions(service(u).listCaseTeamRolesForAdministration(u.tenant,u.actor));
        });
    }

    @PostMapping("/party/{request}")
    public ResponseEntity<Receipt> party(@PathVariable("request") UUID request, @RequestBody Change q) {
        return directory.write(request, "participant", q, false, u -> {
            int id = Math.toIntExact(q.context().caseId());
            service(u).changeParticipant(new Change(new Context(u.tenant, u.actor, id),
                    q.operation(), q.id(), q.expectedVersion(), q.value()));
            return id;
        });
    }

    @PostMapping("/team/{request}")
    public ResponseEntity<Receipt> team(@PathVariable("request") UUID request, @RequestBody CaseTeamUpdateCommand q) {
        return directory.write(request, "case-team", q, false, u -> {
            service(u).updateCaseTeam(new CaseTeamUpdateCommand(u.tenant,u.actor,q.caseId(),q.members(),q.baseline()));
            return Math.toIntExact(q.caseId());
        });
    }

    @PostMapping("/primary/{request}")
    public ResponseEntity<Receipt> primary(@PathVariable("request") UUID request, @RequestBody PrimaryChange q) {
        return directory.write(request, "case-primary", q, false, u -> {
            service(u).changePrimary(new PrimaryChange(u.tenant,u.actor,q.caseId(),q.responsibility(),
                    q.userId(),q.expectedUserId()));
            return Math.toIntExact(q.caseId());
        });
    }

    @PostMapping("/restore/{request}")
    public ResponseEntity<Receipt> restore(@PathVariable("request") UUID request,
                                            @RequestBody CaseTeamMemberLifecycleCommand q) {
        return directory.write(request, "team-restore", q, false, u -> {
            service(u).restoreTeamMember(new CaseTeamMemberLifecycleCommand(u.tenant,u.actor,q.caseId(),
                    q.membershipId(),q.rowVer()));
            return Math.toIntExact(q.caseId());
        });
    }

    @PostMapping("/lookup/{request}")
    public ResponseEntity<Receipt> lookup(@PathVariable("request") UUID request, @RequestBody DefinitionChange q) {
        return directory.write(request, "participant-lookup", q, true, u -> {
            service(u).configurePartyLookup(new DefinitionChange(u.tenant,u.actor,q.type(),q.previousRole(),
                    q.previousSide(),q.name(),q.description(),q.color(),q.order(),q.active(),
                    q.contacts(),q.organizations(),q.suggestion()));
            return u.tenant;
        });
    }

    @PostMapping("/role/{request}")
    public ResponseEntity<Receipt> role(@PathVariable("request") UUID request, @RequestBody CaseTeamRoleCommand q) {
        return directory.write(request, "team-role", q, true, u -> {
            var command = new CaseTeamRoleCommand(q.id(),u.tenant,u.actor,q.name(),q.description(),
                    q.color(),q.sortOrder(),q.active(),q.rowVer());
            var api = service(u);
            return (q.id()==null ? api.createCaseTeamRole(command) : api.updateCaseTeamRole(command)).id();
        });
    }

    public enum Lifecycle { REMOVE, RESTORE, RESET }

    @PostMapping("/role/{action}/{request}")
    public ResponseEntity<Receipt> lifecycle(@PathVariable("request") UUID request,
            @PathVariable("action") Lifecycle action, @RequestBody CaseTeamRoleLifecycleCommand q) {
        return directory.write(request, "team-role-" + action, q, true, u -> {
            var command = new CaseTeamRoleLifecycleCommand(u.tenant,u.actor,q.id(),q.rowVer());
            var api = service(u);
            switch (action) {
                case REMOVE -> api.removeCaseTeamRole(command);
                case RESTORE -> api.restoreCaseTeamRole(command);
                case RESET -> api.resetCaseTeamRoleOverride(command);
            }
            return q.id();
        });
    }

    @PostMapping("/contact/{request}")
    public ResponseEntity<Receipt> contact(@PathVariable("request") UUID request,
                                            @RequestBody ContactDao.CreateContactRequest q) {
        return directory.write(request, "participant-contact", q, false, u ->
                u.people.createContact(new ContactDao.CreateContactRequest(u.tenant,u.actor,null,
                        q.firstName(),q.lastName(),q.email(),q.phone(),null,null,null,false,q.client())));
    }
}
