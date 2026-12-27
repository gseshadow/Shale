package com.shale.server.controller;

import com.shale.core.dto.UserReleaseStateView;
import com.shale.core.model.ClientType;
import com.shale.core.model.ReleaseChannel;
import com.shale.data.dao.UserReleaseStateDao;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workspace/release-state")
public final class DesktopReleaseStateController {
    private final DirectoryController directory;

    public DesktopReleaseStateController(DirectoryController directory) {
        this.directory = directory;
    }

    public record State(UserReleaseStateView current) {}
    public record Acknowledgment(long releaseId, byte[] expectedRowVersion) {}

    @GetMapping
    public ResponseEntity<State> current() {
        return directory.run(u -> new State(new UserReleaseStateDao(u.local)
                .findCurrent(u.tenant, u.actor, ClientType.DESKTOP, ReleaseChannel.PRODUCTION).orElse(null)));
    }

    @PostMapping
    public ResponseEntity<State> acknowledge(@RequestBody Acknowledgment request) {
        return directory.run(u -> {
            if (request.releaseId() <= 0 || (request.expectedRowVersion() != null
                    && request.expectedRowVersion().length != 8)) throw new IllegalArgumentException();
            return new State(new UserReleaseStateDao(u.local).acknowledge(u.tenant, u.actor,
                    ClientType.DESKTOP, ReleaseChannel.PRODUCTION, request.releaseId(), request.expectedRowVersion()));
        });
    }
}
