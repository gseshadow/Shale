package com.shale.server.mcp;

import java.util.concurrent.*;
import com.shale.data.security.ai.AiInstallationVerificationFailure;
import com.shale.data.security.ai.AiInstallationVerificationFailure.*;
import org.slf4j.LoggerFactory;

/** One background integrity check at a time; a failure withdraws the worker until restart. */
final class McpInstallationMonitor implements AutoCloseable {
    private final ScheduledExecutorService executor;
    private final Runnable verify,withdraw;
    private volatile boolean closed;
    McpInstallationMonitor(Runnable verify,Runnable withdraw) {
        this(verify,withdraw,Executors.newSingleThreadScheduledExecutor(task->{
            var thread=new Thread(task,"mcp-installation-verification");thread.setDaemon(true);return thread;
        }));
    }
    McpInstallationMonitor(Runnable verify,Runnable withdraw,ScheduledExecutorService executor) {
        this.verify=verify;this.withdraw=withdraw;this.executor=executor;
        try { executor.scheduleWithFixedDelay(this::refresh,5,5,TimeUnit.MINUTES); }
        catch(RuntimeException failure) { close();throw failure; }
    }
    void refresh() {
        if(closed)return;
        long started=System.nanoTime();
        try {
            verify.run();
            if(!closed)LoggerFactory.getLogger(getClass()).info("MCP_INSTALLATION_VERIFICATION result=PASSED");
        } catch(Throwable failure) {
            Diagnostic detail=failure instanceof AiInstallationVerificationFailure typed?typed.diagnostic():
                    new Diagnostic(failure instanceof com.shale.data.security.ai.AiInstallationReadiness.Unavailable?Stage.READINESS:Stage.UNKNOWN,
                            Step.NONE,Kind.UNKNOWN,Origin.UNCLASSIFIED,0,0);
            Diagnostic predecessor=failure instanceof AiInstallationVerificationFailure typed?typed.predecessor():null;
            try {close();} finally {
                LoggerFactory.getLogger(getClass()).warn(
                        "MCP_INSTALLATION_VERIFICATION result=FAILED stage={} step={} kind={} origin={} sqlCode={} elapsedMillis={} predecessorStage={} predecessorStep={}",
                        detail.stage(),detail.step(),detail.kind(),detail.origin(),detail.sqlCode(),
                        Math.max(0,Math.min(600000,(System.nanoTime()-started)/1_000_000L)),
                        predecessor==null?Stage.UNKNOWN:predecessor.stage(),predecessor==null?Step.NONE:predecessor.step());
            }
        }
    }
    @Override public synchronized void close() {
        if(closed)return;
        closed=true;
        try { withdraw.run(); } finally { executor.shutdownNow(); }
    }
}
