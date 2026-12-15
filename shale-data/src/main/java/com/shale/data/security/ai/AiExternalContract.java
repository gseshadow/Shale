package com.shale.data.security.ai;

/** Trusted composition selects a reviewed SQL contract. Never selected by a request or fallback. */
public enum AiExternalContract {
    CIMD_V1, EXTERNAL_V2, DCR_V3, REMEMBERED_V1, UNTIL_REVOKED_V1;

    public boolean supportsDcrEndpoint() { return this==DCR_V3 || remembersConnections(); }

    public boolean remembersConnections() { return this==REMEMBERED_V1 || this==UNTIL_REVOKED_V1; }
    public boolean untilRevokedApproval() { return this==UNTIL_REVOKED_V1; }

    String procedure(String original) {
        if (!original.matches("AiCimd(?:LoadClient|LoadClientProof|BeginOAuth|FindOAuthIntent|ApproveOAuth|CompleteOAuth|DenyOAuth|ResolveCode|ResolveRefresh|ResolveRevocation|Redeem|Refresh|RevokeCredential|PublishMetadata|ResolvePublication|RevokeUnknown|GetOnboarding)V1"))
            throw new IllegalArgumentException("Unknown external application procedure.");
        if (remembersConnections()) {
            String suffix=original.substring("AiCimd".length(),original.length()-2);
            if (java.util.Set.of("LoadClientProof","Redeem","ResolveCode","ResolveRefresh","ResolveRevocation","RevokeCredential").contains(suffix))
                return (untilRevokedApproval()?"AiPersistentRemembered":"AiRemembered")+suffix+"V1";
            if (suffix.equals("Refresh")) return untilRevokedApproval()?"AiPersistentRememberedRefreshTokensV1":"AiRememberedRefreshTokensV1";
            if(untilRevokedApproval() && java.util.Set.of("LoadClient","BeginOAuth","FindOAuthIntent","ApproveOAuth","CompleteOAuth","DenyOAuth","GetOnboarding").contains(suffix))return "AiPersistent"+suffix+"V1";
        }
        return this == CIMD_V1 ? original : original.replaceFirst("AiCimd", "AiExternal").replaceFirst("V1$", "V2");
    }

    String registryResource() {
        return switch(this) { case CIMD_V1 -> "/ai/registry-confinement-v1-catalog.sql"; case EXTERNAL_V2 -> "/ai/registry-external-v2-catalog.sql"; case DCR_V3 -> "/ai/registry-dcr-v3-catalog.sql"; case REMEMBERED_V1 -> "/ai/registry-remembered-v1-catalog.sql"; case UNTIL_REVOKED_V1 -> "/ai/registry-until-revoked-disconnect-v2-catalog.sql"; };
    }

    String authorizationResource() {
        return switch(this) { case CIMD_V1 -> "/ai/cimd-authorization-v1-catalog.sql"; case EXTERNAL_V2 -> "/ai/external-authorization-v2-catalog.sql"; case DCR_V3 -> "/ai/authorization-dcr-v3-catalog.sql"; case REMEMBERED_V1 -> "/ai/authorization-remembered-v1-catalog.sql"; case UNTIL_REVOKED_V1 -> "/ai/authorization-until-revoked-disconnect-v2-catalog.sql"; };
    }

    /** Both immutable predecessor and additive graph are mandatory, in independently bounded batches. */
    java.util.List<String> registryResources() {return untilRevokedApproval()?java.util.List.of(REMEMBERED_V1.registryResource(),registryResource()):java.util.List.of(registryResource());}
    java.util.List<String> authorizationResources() {return untilRevokedApproval()?java.util.List.of(REMEMBERED_V1.authorizationResource(),authorizationResource()):java.util.List.of(authorizationResource());}

    void requireWireNamespace(String value) {
        if (value != null && value.startsWith("dcr.")) {
            if (this == CIMD_V1) throw new SecurityException("DCR requires the reviewed external contract.");
            new DcrClientIdentifier(value);
        }
    }
}
