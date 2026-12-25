package com.shale.server.controller;

import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class DashboardControllerTest {
    @Test void fullBoardIsNeverSilentlyTruncated() {
        var full = Collections.nCopies(1000, 1);
        assertSame(full, DashboardController.bounded(full));
        assertEquals(413, assertThrows(ResponseStatusException.class,
                () -> DashboardController.bounded(Collections.nCopies(1001, 1))).getStatusCode().value());
    }
}
