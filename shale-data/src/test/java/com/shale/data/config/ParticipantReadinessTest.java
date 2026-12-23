package com.shale.data.config;

import org.junit.jupiter.api.Test;
import static com.shale.data.config.ParticipantReadiness.*;
import static com.shale.data.config.ParticipantReadiness.State.*;
import static org.junit.jupiter.api.Assertions.*;

class ParticipantReadinessTest {
    @Test void onlyAnAttestedSupportedRevisionAdmitsTraffic() {
        assertEquals(VERIFIED, decode(2, "VERIFIED", true));
        assertEquals(INCOMPLETE, decode(2, "VERIFIED", false));
        assertEquals(INCOMPLETE, decode(1, "VERIFIED", true));
        assertEquals(INCOMPLETE, decode(2, "CONVERTING", false));
        assertEquals(INCOMPLETE, decode(2, null, false));
        assertEquals(EXPANDED, decode(2, "EXPANDED", false));
        assertEquals(MAINTENANCE, decode(2, "MAINTENANCE", true));
    }
}
