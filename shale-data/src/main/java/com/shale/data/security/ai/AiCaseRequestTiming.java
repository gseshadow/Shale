package com.shale.data.security.ai;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.slf4j.LoggerFactory;

/** Bounded operational metadata only. Collect in memory; emit after the request owner and uses close.
 * A JDBC completion is not evidence of network disclosure. No SQL or caller values are accepted. */
final class AiCaseRequestTiming {
    enum Operation { AUTHENTICATE, SEARCH, OVERVIEW, ENCODE, HANDOFF, FAILURE_AUDIT, QUOTA_RELEASE }
    enum Stage { CONNECTION, SETUP, EXECUTE, DRAIN, CLOSE, ENCODE }
    enum Failure { NONE, DEADLINE, CONNECTION, SQL, READ, UNEXPECTED }
    record Sample(Operation operation, Stage failedStage, Failure failure, int sqlCode,
                  long startMillis, long connectionMillis, long setupMillis, long executeMillis,
                  long drainMillis, long closeMillis, long encodeMillis) {}
    record Report(UUID correlation, AiCaseDataAccess.Namespace namespace, long admissionRemainingMillis,
                  long elapsedMillis, Failure failure, List<Sample> samples) {}
    private final UUID correlation;
    private final AiCaseDataAccess.Namespace namespace;
    private final long admissionRemainingMillis;
    private final LongSupplier clock;
    private final Consumer<Report> sink;
    private final long started;
    private final List<Sample> samples=new ArrayList<>();
    private boolean emitted;
    private Failure failure=Failure.NONE;
    AiCaseRequestTiming(UUID correlation) { this(correlation,System::nanoTime,AiCaseRequestTiming::log); }
    AiCaseRequestTiming(UUID correlation,AiCaseDataAccess.Namespace namespace,long deadline) {
        this(correlation,System::nanoTime,AiCaseRequestTiming::log,namespace,deadline);
    }
    AiCaseRequestTiming(UUID correlation,LongSupplier clock,Consumer<Report> sink) {
        this(correlation,clock,sink,null,0L);
    }
    private AiCaseRequestTiming(UUID correlation,LongSupplier clock,Consumer<Report> sink,AiCaseDataAccess.Namespace namespace,long deadline) {
        this.correlation=java.util.Objects.requireNonNull(correlation);
        this.clock=java.util.Objects.requireNonNull(clock);this.sink=java.util.Objects.requireNonNull(sink);
        started=clock.getAsLong();
        this.namespace=namespace;
        admissionRemainingMillis=namespace==null?0:millis(deadline-started);
    }
    Span begin(Operation operation) { return new Span(operation); }
    synchronized boolean procedureRejected() {
        return samples.stream().anyMatch(s->s.operation()==Operation.AUTHENTICATE && s.sqlCode()==59101 &&
                (s.failedStage()==Stage.EXECUTE || s.failedStage()==Stage.DRAIN));
    }
    synchronized void failed(Exception fault) { failure=kind(fault); }
    synchronized void emit() {
        if(emitted)return;emitted=true;
        if(samples.isEmpty())return;
        // Diagnostics must never replace a security result or prevent proof disposal.
        try {sink.accept(new Report(correlation,namespace,admissionRemainingMillis,millis(clock.getAsLong()-started),failure,List.copyOf(samples)));}
        catch(RuntimeException ignored) { /* Operational logging is not authorization or domain auditing. */ }
    }
    final class Span implements AutoCloseable {
        private final Operation operation;
        private final long began=clock.getAsLong();
        private long checkpoint=began;
        private final long[] nanos=new long[Stage.values().length];
        private Stage stage,failedStage;
        private Failure failure=Failure.NONE;
        private int sqlCode;
        private boolean closed;
        Span(Operation operation) {this.operation=java.util.Objects.requireNonNull(operation);stage=operation==Operation.ENCODE?Stage.ENCODE:Stage.CONNECTION;}
        void stage(Stage next) {long now=clock.getAsLong();nanos[stage.ordinal()]+=Math.max(0,now-checkpoint);checkpoint=now;stage=next;}
        void failed(Exception fault) {
            if(failure!=Failure.NONE)return;
            failedStage=stage;failure=kind(fault);sqlCode=fault instanceof SQLException sql?sql.getErrorCode():0;
        }
        @Override public void close() {
            if(closed)return;closed=true;stage(stage);
            synchronized(AiCaseRequestTiming.this) {
                if(emitted||samples.size()>=10)return;
                samples.add(new Sample(operation,failedStage,failure,sqlCode,millis(began-started),
                        millis(nanos[0]),millis(nanos[1]),millis(nanos[2]),millis(nanos[3]),millis(nanos[4]),millis(nanos[5])));
            }
        }
    }
    private static Failure kind(Exception fault) {
        if(fault instanceof SQLTimeoutException)return Failure.DEADLINE;
        if(fault instanceof IntegrationReadException read)return read.reason()==IntegrationAccessAudit.Reason.DEADLINE?Failure.DEADLINE:Failure.READ;
        if(fault instanceof SQLException sql)return sql.getSQLState()!=null&&sql.getSQLState().startsWith("08")?Failure.CONNECTION:Failure.SQL;
        return Failure.UNEXPECTED;
    }
    private static long millis(long nanos) {return Math.min(600000L,Math.max(0L,nanos/1000000L));}
    private static void log(Report report) {
        var logger=LoggerFactory.getLogger(AiCaseRequestTiming.class);
        logger.info("SHALE_MCP_REQUEST_TIMING correlation={} elapsedMillis={} failure={} samples={} namespace={} admissionRemainingMillis={}",
                report.correlation(),report.elapsedMillis(),report.failure(),report.samples().size(),report.namespace(),report.admissionRemainingMillis());
        for(var s:report.samples())logger.info(
                "SHALE_MCP_SQL_TIMING correlation={} operation={} startMillis={} connectionMillis={} setupMillis={} executeMillis={} drainMillis={} closeMillis={} encodeMillis={} failedStage={} failure={} sqlCode={} namespace={}",
                report.correlation(),s.operation(),s.startMillis(),s.connectionMillis(),s.setupMillis(),s.executeMillis(),
                s.drainMillis(),s.closeMillis(),s.encodeMillis(),s.failedStage()==null?"NONE":s.failedStage(),s.failure(),s.sqlCode(),report.namespace());
    }
}
