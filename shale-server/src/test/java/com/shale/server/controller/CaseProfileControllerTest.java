package com.shale.server.controller;

import com.shale.data.dao.CaseProfile;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class CaseProfileControllerTest {
    @Test void overflowDoesNotReturnPartialResults() {
        assertEquals(1500, CaseProfileController.bounded(Collections.nCopies(1500, 1)).size());
        assertEquals(413, assertThrows(ResponseStatusException.class,
                () -> CaseProfileController.bounded(Collections.nCopies(1501, 1))).getStatusCode().value());
    }

    @Test void missingVersionOrFieldFailsBeforeDatabaseAccess() {
        var controller = new CaseProfileController(null, null);
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.edit(1,
                new CaseProfile.Edit(null, CaseProfile.Field.STATUS, null, 1))).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.edit(1,
                new CaseProfile.Edit("x", null, "x", null))).getStatusCode().value());
    }
}
