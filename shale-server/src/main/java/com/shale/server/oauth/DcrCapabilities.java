package com.shale.server.oauth;

import com.shale.data.security.ai.*;
import java.util.Objects;

/** Explicit operator-supplied capabilities; no credentials, datasource fallback or pool construction. */
public record DcrCapabilities(AiDcrApplicationStore registrar,AiDcrApplicationStore metadata,AiDcrAdmissionStore admission) {
    public DcrCapabilities {
        Objects.requireNonNull(registrar);Objects.requireNonNull(metadata);Objects.requireNonNull(admission);
        var contract=registrar.contract();
        if(contract==null || !contract.supportsDcrEndpoint() || metadata.contract()!=contract)
            throw new IllegalArgumentException("Consistent reviewed DCR capabilities required.");
    }
    @Override public String toString(){return "DcrCapabilities[redacted]";}
}
