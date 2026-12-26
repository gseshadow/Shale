package com.shale.ui.controller;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DirectoryPageGuardTest {
    @Test void rejectsShiftedDuplicateAndIncompletePages() {
        var first=List.of(1,2);
        assertTrue(DirectoryPageGuard.consistent(first,3,List.of(3),3,1,2,i->i));
        assertFalse(DirectoryPageGuard.consistent(first,3,List.of(3,4),4,1,2,i->i));
        assertFalse(DirectoryPageGuard.consistent(first,3,List.of(2),3,1,2,i->i));
        assertFalse(DirectoryPageGuard.consistent(first,3,List.<Integer>of(),3,1,2,i->i));
        assertFalse(DirectoryPageGuard.consistent(List.<Integer>of(),0,List.of(1,1),2,0,2,i->i));
    }
}
