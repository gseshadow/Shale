package com.shale.server.controller;

import com.shale.contracts.*;

import com.shale.core.service.CaseServicePort.*;
import com.shale.data.dao.*;
import com.shale.contracts.CaseActivity.*;
import com.shale.contracts.Directory.Receipt;
import com.shale.data.service.adapter.CaseServiceAdapter;
import com.shale.server.controller.DirectoryController.Unit;
import com.shale.server.live.InvalidationPublisher;
import com.shale.server.runtime.ServerRuntimeSessionState;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/workspace/directory/activity")
public final class CaseActivityController {
    private final DirectoryController directory;

    private final InvalidationPublisher live;
    private final ServerRuntimeSessionState sessions;

    public CaseActivityController(DirectoryController directory, InvalidationPublisher live,
                                  ServerRuntimeSessionState sessions) {
        this.directory = directory;
        this.live = live;
        this.sessions = sessions;
    }

    private ResponseEntity<Receipt> write(UUID request, String operation, Object command,
                                           DirectoryController.Mutation mutation) {
        var actor=sessions.requirePrincipal();
        var result=directory.write(request,operation,command,false,mutation);
        var receipt=result.getBody();
        if (receipt!=null && !receipt.replayed()) {
            try {
                live.caseUpdateAdded(actor.shaleClientId(),actor.userId(),receipt.id());
            } catch (RuntimeException unavailable) {
                // Already committed. Case version polling also invalidates disconnected desktops.
            }
        }
        return result;
    }

    private static int authorize(Unit u, long id) throws SQLException {
        if (id<=0 || id>Integer.MAX_VALUE) throw new IllegalArgumentException();
        // The returned membership flag governs tasks, not case reads or update authorship.
        CaseProfileController.authorize(u.c,(int)id,u.tenant,u.actor,false);
        return (int)id;
    }

    private static void audit(Unit u, int id, String section) {
        new AuditLogDao(u.local).appendPhiWriteAudit(u.actor,1,(long)id,section+".Read",4,
                "action=READ;screen="+section,null);
    }

    private static CaseServiceAdapter service(Unit u) {
        return new CaseServiceAdapter(new CaseDao(u.local));
    }

    @PostMapping("/updates")
    public ResponseEntity<Page> updates(@RequestBody Filter filter) {
        return directory.run(u -> {
            int id=authorize(u,filter.caseId());
            var query=filter.query(u.tenant,u.actor);
            if (!u.admin && query.visibility()!=com.shale.core.dto.CaseUpdateQuery.Visibility.ACTIVE)
                throw new SecurityException();
            var page=service(u).searchCaseUpdates(query);
            audit(u,id,"Case.Updates");
            return new Page(page);
        });
    }

    @GetMapping("/{id}/authors")
    public ResponseEntity<Authors> authors(@PathVariable("id") int id) {
        return directory.run(u -> {
            authorize(u,id);
            return new Authors(service(u).listCaseUpdateAuthors(id,u.tenant,u.actor));
        });
    }

    @GetMapping("/{id}/timeline")
    public ResponseEntity<Timeline> timeline(@PathVariable("id") int id) {
        return directory.run(u -> {
            authorize(u,id);
            var events=new CaseDao(u.local).listCaseTimelineEvents(id);
            audit(u,id,"Case.Timeline");
            return new Timeline(events);
        });
    }

    @PostMapping("/add/{request}")
    public ResponseEntity<Receipt> add(@PathVariable("request") UUID request,@RequestBody AddCaseNoteCommand q) {
        return write(request,"case-update-add",q,u -> {
            int id=authorize(u,q.caseId());
            service(u).addCaseNote(new AddCaseNoteCommand(id,u.tenant,u.actor,q.noteText()));
            return id;
        });
    }

    @PostMapping("/edit/{request}")
    public ResponseEntity<Receipt> edit(@PathVariable("request") UUID request,@RequestBody UpdateCaseNoteCommand q) {
        return write(request,"case-update-edit",q,u -> {
            int id=authorize(u,q.caseId());
            if (!service(u).updateCaseNote(new UpdateCaseNoteCommand(q.id(),id,u.tenant,u.actor,
                    q.text(),q.expectedRowVersion()))) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return id;
        });
    }

    @PostMapping("/delete/{request}")
    public ResponseEntity<Receipt> delete(@PathVariable("request") UUID request,@RequestBody DeleteCaseUpdateCommand q) {
        return write(request,"case-update-delete",q,u -> {
            int id=authorize(u,q.caseId());
            if (!service(u).deleteCaseUpdate(new DeleteCaseUpdateCommand(q.id(),id,u.tenant,u.actor,
                    q.expectedRowVersion()))) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return id;
        });
    }
}
