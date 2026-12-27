package com.shale.server.controller;

import com.shale.contracts.RolePermission;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class RolePermissionControllerTest {
    @Test void onlyAdministratorSystemKeyIsPermanent() {
        assertTrue(new RolePermission(7, "Owner", "ADMIN", true, true, "v").permanent());
        assertFalse(new RolePermission(8, "Administrator", "CUSTOM", true, false, "v").permanent());
        assertEquals("CASE_OVERVIEW_EDIT", RolePermission.OVERVIEW);
    }

    @Test void missingStateOrVersionCannotDefaultToRevocation() {
        var controller = new RolePermissionController(null, null);
        for (var change : new RolePermission.Change[]{
                new RolePermission.Change(null,"v"), new RolePermission.Change(false,null), null}) {
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> controller.change(7, change)).getStatusCode().value());
        }
    }
}
