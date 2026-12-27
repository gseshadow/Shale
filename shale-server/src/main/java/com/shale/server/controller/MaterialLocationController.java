package com.shale.server.controller;

import com.shale.core.runtime.DbSessionProvider;
import com.shale.core.service.MaterialItemServicePort.Location;
import com.shale.data.dao.MaterialItemDao;
import com.shale.data.service.adapter.MaterialItemServiceAdapter;
import com.shale.server.runtime.ServerRuntimeSessionState;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/material-locations")
public final class MaterialLocationController {
    private final ServerRuntimeSessionState session;
    private final MaterialItemServiceAdapter materials;

    public MaterialLocationController(ServerRuntimeSessionState session, DbSessionProvider db) {
        this.session=session;
        materials=new MaterialItemServiceAdapter(new MaterialItemDao(db));
    }

    @GetMapping
    public List<Location> list(@RequestParam(value="id",required=false) Integer id,
            @RequestParam(value="offset",defaultValue="0") int offset) {
        return materials.locations(session.requireShaleClientId(),session.requireUserId(),true,id,offset);
    }

    @PostMapping
    public int save(@RequestBody Location location) {
        return materials.saveLocation(session.requireShaleClientId(),session.requireUserId(),location);
    }

    @ExceptionHandler(IllegalStateException.class)
    public org.springframework.http.ResponseEntity<Void> conflict(IllegalStateException failure){
        boolean stale="Location changed".equals(failure.getMessage());
        return org.springframework.http.ResponseEntity.status(stale ? HttpStatus.CONFLICT : HttpStatus.INTERNAL_SERVER_ERROR).build();
    }

    @ExceptionHandler(SecurityException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public void forbidden() {}

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void invalid() {}
}
