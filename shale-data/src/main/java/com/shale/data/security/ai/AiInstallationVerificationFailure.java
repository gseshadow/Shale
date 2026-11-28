package com.shale.data.security.ai;

import java.util.Objects;

/** Sanitized verification outcome only. No original exception, credentials, SQL or identity values. */
public final class AiInstallationVerificationFailure extends IllegalStateException {
    public enum Stage { UNKNOWN, PLATFORM, IDENTITY, TOKENS, DATABASE_AUTHORITY, SERVER_PERMISSION_VISIBILITY,
        SERVER_TOKEN_GRANTS, PUBLIC_DDL_GRANTS, CROSS_DATABASE, CATALOG_RECEIPT, REGISTRY_COMPATIBILITY,
        SOURCE_RECEIPT, MODULE_BODIES, OWNERSHIP, OBJECT_AUTHORITY, DEPLOYMENT_TIMEZONE, PREDECESSOR, REVIEWER, CATALOG, READINESS }
    public enum Step { NONE, CALLER_CONNECT, VERIFIER_CONNECT, CALLER_PLATFORM, VERIFIER_PLATFORM, CALLER_IDENTITY,
        VERIFIER_IDENTITY, AUTH_CONNECT, AUTH_PLATFORM, AUTH_IDENTITY, AUTH_CLOSE,
        RUNTIME_CONNECT, RUNTIME_PLATFORM, RUNTIME_IDENTITY, RUNTIME_CLOSE,
        BOOTSTRAP_CONNECT, BOOTSTRAP_PLATFORM, BOOTSTRAP_IDENTITY, BOOTSTRAP_CLOSE,
        EXTRA_CONNECT, EXTRA_PLATFORM, EXTRA_IDENTITY, EXTRA_CLOSE, VERIFIER_VISIBILITY,
        CALLER_CONTAINED_AUTH, VERIFIER_CONTAINED_AUTH, AZURE_ISOLATION, PUBLIC_AUTHORITY,
        VERIFIER_TOKENS, VERIFIER_DIRECT_GRANTS, VERIFIER_OWNERSHIP }
    public enum Kind { UNKNOWN, DEADLINE, QUERY_TIMEOUT, CONNECTION, SQL, REFUSED, UNEXPECTED, DEPENDENCY }
    public enum Origin { UNCLASSIFIED, DNS, TLS, NETWORK_TIMEOUT, NETWORK_CONNECT, NETWORK_SOCKET }
    public record Diagnostic(Stage stage, Step step, Kind kind, Origin origin, int sqlCode, long elapsedMillis) {
        public Diagnostic {
            Objects.requireNonNull(stage);Objects.requireNonNull(step);Objects.requireNonNull(kind);Objects.requireNonNull(origin);
            elapsedMillis=Math.max(0,Math.min(600000,elapsedMillis));
        }
    }
    private final Diagnostic diagnostic, predecessor;
    AiInstallationVerificationFailure(String safeMessage,Diagnostic diagnostic,Diagnostic predecessor) {
        super(safeMessage,null);
        this.diagnostic=Objects.requireNonNull(diagnostic);this.predecessor=predecessor;
    }
    public Diagnostic diagnostic(){return diagnostic;}
    public Diagnostic predecessor(){return predecessor;}
    static Diagnostic diagnostic(String stage,String step,String kind,String origin,int code,long elapsedMillis) {
        return new Diagnostic(category(Stage.class,stage,Stage.UNKNOWN),category(Step.class,step,Step.NONE),
                category(Kind.class,kind,Kind.UNKNOWN),category(Origin.class,origin,Origin.UNCLASSIFIED),code,elapsedMillis);
    }
    private static <T extends Enum<T>> T category(Class<T> type,String value,T fallback) {
        try{return Enum.valueOf(type,value);}catch(IllegalArgumentException|NullPointerException ignored){return fallback;}
    }
}
