package com.shale.data.config;

/** Full installation inspection only; never a user-request or tool-transaction budget. */
public final class InstallationVerificationBudget {
    private InstallationVerificationBudget() {}
    public static final long OPERATION_NANOS=600_000_000_000L;
    public static final int NETWORK_MILLIS=180_000;
    public static final int QUERY_SECONDS=180;
    public static long deadline() { return System.nanoTime()+OPERATION_NANOS; }
}
