package com.shale.server.mcp;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import com.shale.data.security.ai.AiInstallationVerificationFailure;
import com.shale.data.security.ai.AiInstallationReadiness;
import com.shale.data.security.ai.AiInstallationVerificationFailure.*;
import org.slf4j.LoggerFactory;

/** One background integrity check at a time; each attempt runs the full configured proof. */
final class McpInstallationMonitor implements AutoCloseable {
    enum Scope { CASE, CASE_AND_EXTERNAL }

    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(McpInstallationMonitor.class);
    private final ScheduledExecutorService executor;
    private final Runnable verify,shutdown;
    private final Scope scope;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile boolean closed;
    private boolean withdrawn; // Accessed only by the single refresh in progress.
    McpInstallationMonitor(Scope scope,Runnable verify,Runnable shutdown) {
        this(scope,verify,shutdown,Executors.newSingleThreadScheduledExecutor(task->{
            var thread=new Thread(task,"mcp-installation-verification");thread.setDaemon(true);return thread;
        }));
    }
    McpInstallationMonitor(Scope scope,Runnable verify,Runnable shutdown,ScheduledExecutorService executor) {
        this.scope=scope;
        this.verify=verify;this.shutdown=shutdown;this.executor=executor;
        try { executor.scheduleWithFixedDelay(this::refresh,5,5,TimeUnit.MINUTES); }
        catch(RuntimeException failure) { close();throw failure; }
    }
    void refresh() {
        if(closed || !running.compareAndSet(false,true))return;
        long started=System.nanoTime();
        try {
            if(closed)return;
            verify.run();
            if(!closed)LOG.info("MCP_INSTALLATION_VERIFICATION result=PASSED scope={} elapsedMillis={} recovered={} readiness=READY",
                    scope,elapsedMillis(started),withdrawn);
            withdrawn=false;
        } catch(Throwable failure) {
            if(closed)return;
            Diagnostic detail=failure instanceof AiInstallationVerificationFailure typed?typed.diagnostic():
                    new Diagnostic(failure instanceof AiInstallationReadiness.Unavailable?Stage.READINESS:Stage.UNKNOWN,
                            Step.NONE,Kind.UNKNOWN,Origin.UNCLASSIFIED,0,0);
            Diagnostic predecessor=failure instanceof AiInstallationVerificationFailure typed?typed.predecessor():null;
            // The verifier invalidates the shared proof before propagating a failed pass.
            // A JVM error is terminal. Otherwise the next scheduled attempt starts from scratch.
            withdrawn=true;
            try {if(failure instanceof Error)close();} finally {
                LOG.warn(
                        "MCP_INSTALLATION_VERIFICATION result=FAILED stage={} step={} kind={} origin={} sqlCode={} elapsedMillis={} predecessorStage={} predecessorStep={} scope={} readiness=WITHDRAWN",
                        detail.stage(),detail.step(),detail.kind(),detail.origin(),detail.sqlCode(),
                        elapsedMillis(started),
                        predecessor==null?Stage.UNKNOWN:predecessor.stage(),predecessor==null?Step.NONE:predecessor.step(),scope);
            }
        } finally {
            running.set(false);
        }
    }
    private static long elapsedMillis(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);
    }
    @Override public synchronized void close() {
        if(closed)return;
        closed=true;
        try { shutdown.run(); } finally { executor.shutdownNow(); }
    }
}
