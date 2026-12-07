package com.shale.data.security.ai;

import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AiCaseRequestTimingTest {
    @Test void measuresEachStageSeparatelyAndRetainsOnlyTypedFailureMetadata() {
        var clock=new AtomicLong();var reports=new ArrayList<AiCaseRequestTiming.Report>();
        var timing=new AiCaseRequestTiming(UUID.randomUUID(),clock::get,reports::add);
        var span=timing.begin(AiCaseRequestTiming.Operation.OVERVIEW);
        clock.set(2_000_000);span.stage(AiCaseRequestTiming.Stage.SETUP);
        clock.set(5_000_000);span.stage(AiCaseRequestTiming.Stage.EXECUTE);
        clock.set(12_000_000);span.stage(AiCaseRequestTiming.Stage.DRAIN);
        clock.set(23_000_000);span.stage(AiCaseRequestTiming.Stage.CLOSE);
        var failure=new SQLTimeoutException("PRIVATE_SQL_TOKEN_CASE_URL","HY008",-2);
        span.failed(failure);clock.set(36_000_000);span.close();span.close();timing.failed(failure);
        assertTrue(reports.isEmpty());timing.emit();timing.emit();assertEquals(1,reports.size());
        var report=reports.getFirst();var s=report.samples().getFirst();
        assertEquals(36,report.elapsedMillis());assertEquals(2,s.connectionMillis());assertEquals(3,s.setupMillis());
        assertEquals(7,s.executeMillis());assertEquals(11,s.drainMillis());assertEquals(13,s.closeMillis());assertEquals(0,s.encodeMillis());
        assertEquals(AiCaseRequestTiming.Stage.CLOSE,s.failedStage());assertEquals(AiCaseRequestTiming.Failure.DEADLINE,s.failure());
        assertEquals(-2,s.sqlCode());assertFalse(report.toString().contains("PRIVATE"));
    }
    @Test void realAuthenticationFailureLogsOnlyCorrelationClosedStagesAndNumericCodes() {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(AiCaseRequestTiming.class);
        var old=logger.getLevel();var appender=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        appender.start();logger.addAppender(appender);logger.setLevel(ch.qos.logback.classic.Level.INFO);
        try {
            var source=(javax.sql.DataSource)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{javax.sql.DataSource.class},(p,m,a)->{
                if(m.getName().equals("getConnection"))throw new SQLTimeoutException("PRIVATE_SQL_CASE_EMAIL_PASSWORD","HY008",-2);
                throw new AssertionError("Diagnostics may not perform additional source calls");
            });
            assertThrows(SecurityException.class,()->AiCaseDataAccess.authenticate(source,"a".repeat(43),"https://private.invalid","https://private.invalid/mcp",System.nanoTime()+5_000_000_000L));
            assertEquals(2,appender.list.size());
            assertTrue(appender.list.getFirst().getFormattedMessage().matches(".*namespace=LEGACY_V1 admissionRemainingMillis=[0-9]+"));
            String line=appender.list.getLast().getFormattedMessage();
            assertTrue(line.contains("namespace=LEGACY_V1"));
            assertTrue(line.contains("operation=AUTHENTICATE"));assertTrue(line.contains("failedStage=CONNECTION failure=DEADLINE sqlCode=-2"));
            for(var event:appender.list) {
                assertFalse(event.getFormattedMessage().contains("PRIVATE"));assertFalse(event.getFormattedMessage().contains("private.invalid"));
                assertFalse(event.getFormattedMessage().contains("a".repeat(43)));assertNull(event.getThrowableProxy());
            }
        } finally {logger.detachAppender(appender);logger.setLevel(old);appender.stop();}
    }
    @Test void diagnosticsAreBoundedAndSinkFailureCannotChangeRequestCleanup() {
        var clock=new AtomicLong();var reports=new ArrayList<AiCaseRequestTiming.Report>();
        var timing=new AiCaseRequestTiming(UUID.randomUUID(),clock::get,reports::add);
        for(int i=0;i<15;i++){var span=timing.begin(AiCaseRequestTiming.Operation.ENCODE);clock.addAndGet(1_000_000);span.close();}
        clock.set(900_000_000_000L);timing.emit();assertEquals(10,reports.getFirst().samples().size());assertEquals(600000,reports.getFirst().elapsedMillis());
        var broken=new AiCaseRequestTiming(UUID.randomUUID(),()->0,r->{throw new IllegalStateException("PRIVATE_LOG_FAILURE");});
        broken.begin(AiCaseRequestTiming.Operation.AUTHENTICATE).close();assertDoesNotThrow(broken::emit);
    }
}
