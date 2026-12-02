package com.shale.server.mcp;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class McpInstallationMonitorTest {
    @Test void backgroundRefreshDoesNotBlockStartupAndCloseStopsFurtherWork() {
        var executor=mock(ScheduledExecutorService.class);var verify=new AtomicInteger();var withdraw=new AtomicInteger();
        var monitor=new McpInstallationMonitor(McpInstallationMonitor.Scope.CASE,verify::incrementAndGet,withdraw::incrementAndGet,executor);
        var task=ArgumentCaptor.forClass(Runnable.class);
        verify(executor).scheduleWithFixedDelay(task.capture(),eq(5L),eq(5L),eq(TimeUnit.MINUTES));
        assertEquals(0,verify.get());task.getValue().run();assertEquals(1,verify.get());assertEquals(0,withdraw.get());
        monitor.close();task.getValue().run();assertEquals(1,verify.get());assertEquals(1,withdraw.get());
        verify(executor).shutdownNow();
    }
    @Test void concurrentRefreshCannotStartAnotherSqlVerification() throws Exception {
        var scheduler=mock(ScheduledExecutorService.class);
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var calls=new AtomicInteger();
        try(var monitor=new McpInstallationMonitor(McpInstallationMonitor.Scope.CASE,()->{
            calls.incrementAndGet();
            entered.countDown();
            try {
                assertTrue(release.await(5,TimeUnit.SECONDS));
            } catch(InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        },()->{},scheduler);var executor=Executors.newSingleThreadExecutor()) {
            var first=executor.submit(monitor::refresh);
            try {
                assertTrue(entered.await(5,TimeUnit.SECONDS));
                monitor.refresh();
                assertEquals(1,calls.get(),"Concurrent refresh must not open another verification");
            } finally {
                release.countDown();
            }
            first.get(5,TimeUnit.SECONDS);
        }
    }

    @Test void failedRefreshWithdrawsOnceAndNeverAutomaticallyReopensTheWorker() {
        var executor=mock(ScheduledExecutorService.class);var withdraw=new AtomicInteger();var calls=new AtomicInteger();
        new McpInstallationMonitor(McpInstallationMonitor.Scope.CASE,()->{calls.incrementAndGet();throw new IllegalStateException("PRIVATE_SENTINEL");},withdraw::incrementAndGet,executor);
        var task=ArgumentCaptor.forClass(Runnable.class);verify(executor).scheduleWithFixedDelay(task.capture(),anyLong(),anyLong(),any());
        task.getValue().run();task.getValue().run();assertEquals(1,calls.get());assertEquals(1,withdraw.get());verify(executor).shutdownNow();
    }
    @Test void schedulerFailureCannotLeaveAnUnmonitoredReadyWorker() {
        var executor=mock(ScheduledExecutorService.class);var withdraw=new AtomicInteger();
        when(executor.scheduleWithFixedDelay(any(),anyLong(),anyLong(),any())).thenThrow(new RejectedExecutionException());
        assertThrows(RejectedExecutionException.class,()->new McpInstallationMonitor(McpInstallationMonitor.Scope.CASE,()->{},withdraw::incrementAndGet,executor));
        assertEquals(1,withdraw.get());verify(executor).shutdownNow();
    }
    @Test void externalRefreshVerifiesItsPredecessorOnceAndRenewsBothBoundaries() {
        var legacy=mock(McpAiCaseData.class);var external=mock(com.shale.data.security.ai.AiCimdCaseData.class);
        var provider=mock(org.springframework.beans.factory.ObjectProvider.class);when(provider.getIfAvailable()).thenReturn(external);
        try(var monitor=new McpTransportConfiguration().mcpInstallationMonitor(legacy,provider)) {
            monitor.refresh();verify(external).ready(anyLong());verify(legacy).verifiedByExternalRefresh();
            verify(legacy,never()).ready(anyLong());
        }
        verify(legacy).close();verify(external).close();
    }
    @Test void externalIntegrityFailureWithdrawsLegacyAsWellWithoutNamespaceFallback() {
        var legacy=mock(McpAiCaseData.class);var external=mock(com.shale.data.security.ai.AiCimdCaseData.class);
        var provider=mock(org.springframework.beans.factory.ObjectProvider.class);when(provider.getIfAvailable()).thenReturn(external);
        doThrow(new IllegalStateException("Synthetic drift")).when(external).ready(anyLong());
        try(var monitor=new McpTransportConfiguration().mcpInstallationMonitor(legacy,provider)) {
            monitor.refresh();monitor.refresh();verify(external,times(1)).ready(anyLong());
            verify(legacy).close();verify(external).close();verify(legacy,never()).verifiedByExternalRefresh();
        }
    }

    @Test void failureLogContainsTypedMetadataAndNeverMessagesOrThrowables() {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(McpInstallationMonitor.class);
        var events=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();events.start();logger.addAppender(events);
        try {
            var failure=mock(com.shale.data.security.ai.AiInstallationVerificationFailure.class);
            when(failure.getMessage()).thenReturn("PRIVATE_SQL_PASSWORD");
            when(failure.diagnostic()).thenReturn(new com.shale.data.security.ai.AiInstallationVerificationFailure.Diagnostic(
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Stage.PREDECESSOR,
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Step.NONE,
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Kind.DEPENDENCY,
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Origin.NETWORK_TIMEOUT,0,3));
            when(failure.predecessor()).thenReturn(new com.shale.data.security.ai.AiInstallationVerificationFailure.Diagnostic(
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Stage.PLATFORM,
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Step.BOOTSTRAP_CONNECT,
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Kind.CONNECTION,
                    com.shale.data.security.ai.AiInstallationVerificationFailure.Origin.NETWORK_TIMEOUT,0,3));
            var executor=mock(ScheduledExecutorService.class);var withdrawn=new AtomicInteger();
            var monitor=new McpInstallationMonitor(McpInstallationMonitor.Scope.CASE,()->{throw failure;},withdrawn::incrementAndGet,executor);
            monitor.refresh();monitor.refresh();assertEquals(1,withdrawn.get());
            assertEquals(1,events.list.size());var event=events.list.getFirst();
            assertTrue(event.getFormattedMessage().contains("stage=PREDECESSOR step=NONE kind=DEPENDENCY origin=NETWORK_TIMEOUT"));
            assertTrue(event.getFormattedMessage().contains("predecessorStage=PLATFORM predecessorStep=BOOTSTRAP_CONNECT"));
            assertFalse(event.getFormattedMessage().contains("PRIVATE"));assertNull(event.getThrowableProxy());
            verify(failure,never()).getMessage();verify(executor).shutdownNow();
        } finally {logger.detachAppender(events);events.stop();}
    }

}
