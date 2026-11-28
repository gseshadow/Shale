package com.shale.data.security.ai;
import java.sql.*;
import java.net.SocketTimeoutException;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

class AiInstallationVerificationFailureTest {
    @Test void externalWrappingRetainsOnlyTypedPredecessorFailureAndClosesAdmission() throws Exception {
        var calls=new AtomicInteger();
        var driver=new SQLException("PRIVATE_PASSWORD_AND_SQL","PRIVATE_STATE",0,new SocketTimeoutException("PRIVATE_HOST"));
        var source=(DataSource)Proxy.newProxyInstance(DataSource.class.getClassLoader(),new Class<?>[]{DataSource.class},
                (proxy,method,args)->{if(method.getName().equals("getConnection")){calls.incrementAndGet();throw driver;}throw new AssertionError("Unexpected datasource method");});
        var failure=assertThrows(AiInstallationVerificationFailure.class,()->new AiCimdCaseData(
                deadline->new AiCaseDataAttestation(source,source,List.of(),"PRIVATE_DATABASE","https://shale.example/oauth/mcp","https://shale.example/mcp"),
                deadline->source,deadline->source,"PRIVATE_DATABASE","https://shale.example/oauth/mcp","https://shale.example/mcp"));
        assertEquals(AiInstallationVerificationFailure.Stage.PREDECESSOR,failure.diagnostic().stage());
        assertEquals(AiInstallationVerificationFailure.Kind.DEPENDENCY,failure.diagnostic().kind());
        assertEquals(AiInstallationVerificationFailure.Stage.PLATFORM,failure.predecessor().stage());
        assertEquals(AiInstallationVerificationFailure.Step.CALLER_CONNECT,failure.predecessor().step());
        assertEquals(AiInstallationVerificationFailure.Origin.NETWORK_TIMEOUT,failure.predecessor().origin());
        assertNull(failure.getCause());assertEquals(0,failure.getSuppressed().length);
        assertFalse(failure.getMessage().contains("PRIVATE"));assertFalse(failure.diagnostic().toString().contains("PRIVATE"));
        assertEquals(1,calls.get());
    }
    @Test void diagnosticCategoriesAndElapsedBoundsCannotCarryPrivateText() {
        var d=AiInstallationVerificationFailure.diagnostic("PRIVATE_STAGE","PRIVATE_STEP","PRIVATE_KIND","PRIVATE_ORIGIN",-2,Long.MAX_VALUE);
        assertEquals(AiInstallationVerificationFailure.Stage.UNKNOWN,d.stage());
        assertEquals(AiInstallationVerificationFailure.Step.NONE,d.step());
        assertEquals(AiInstallationVerificationFailure.Kind.UNKNOWN,d.kind());
        assertEquals(AiInstallationVerificationFailure.Origin.UNCLASSIFIED,d.origin());
        assertEquals(600000,d.elapsedMillis());assertEquals(-2,d.sqlCode());assertFalse(d.toString().contains("PRIVATE"));
    }
}
