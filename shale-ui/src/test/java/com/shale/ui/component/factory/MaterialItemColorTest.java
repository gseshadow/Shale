package com.shale.ui.component.factory;

import org.junit.jupiter.api.Test;
import static com.shale.ui.component.factory.MaterialItemCardFactory.*;
import static org.junit.jupiter.api.Assertions.*;

class MaterialItemColorTest {
    @Test void fallbackAndCustodyPalette(){
        assertEquals("#64748B",typeColor(null));
        assertEquals("#64748B",typeColor("invalid"));
        assertEquals("#123456",typeColor("#123456"));
        assertEquals("#187451",stateColor("IN_FIRM_CUSTODY"));
        assertEquals("#EBAC39",stateColor("CHECKED_OUT"));
        assertEquals("#2864AB",stateColor("RETURNED"));
        assertEquals("#754DA7",stateColor("RELEASED"));
        assertEquals("#754DA7",stateColor("WITH_REVIEWER"));
        assertEquals("#586577",stateColor("DESTROYED"));
        assertEquals("#586577",stateColor("UNKNOWN"));
    }
    @Test void availableSpaceDeterminesColumns(){
        assertFalse(twoColumns(420));
        assertTrue(twoColumns(740));
    }
}
