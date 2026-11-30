package com.shale.data.security.ai;

import org.junit.jupiter.api.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real restricted JDBC over the exact accepted export and complete frozen C1/C2 installation. */
class AiRememberedPublicLocalSqlServerTest extends AiDcrEndpointLocalSqlServerTest {
    boolean remembered;
    static final Map<String,String> REMEMBERED_ROLES=Map.of("rememberedcase","AiRememberedCaseRuntimeV1",
            "rememberedissuer","AiRememberedOAuthIssuerV1","rememberedresolver","AiRememberedOAuthResolverV1",
            "rememberedconnections","AiRememberedConnectionUserV1");
    @BeforeAll void rememberedIdentities()throws Exception {
        try(var c=owner("master")) {for(String role:REMEMBERED_ROLES.keySet()) {
            String secret=UUID.randomUUID()+"aB9!";sql(c,"CREATE LOGIN ["+prefix+"_"+role+"] WITH PASSWORD='"+secret+"',CHECK_POLICY=OFF");secrets.put(role,secret);
        }}
    }
    @Override @BeforeEach void externalSuccessor()throws Exception {
        remembered=false;super.externalSuccessor();
        installRememberedSuccessor();
    }
    void installRememberedSuccessor() throws Exception {
        try(var c=owner(db)) {
            sql(c,"UPDATE dbo.AiProductCapability SET Enabled=0;UPDATE dbo.AiCimdProofControlV1 SET Enabled=0;UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=0;UPDATE dbo.AiExternalControlV2 SET Enabled=0;UPDATE dbo.AiDcrControlV3 SET Enabled=0;");
            installSql(c,Files.readString(Path.of("../docs/sql/ai-integration/remembered-mcp-v1.sql")));
            for(var entry:REMEMBERED_ROLES.entrySet())sql(c,"ALTER ROLE "+entry.getValue()+" ADD MEMBER ["+prefix+"_"+entry.getKey()+"]");
            assertEquals(0,count(c,"SELECT CONVERT(int,Enabled) FROM dbo.AiProductCapability"));
            sql(c,"UPDATE dbo.AiProductCapability SET Enabled=1;UPDATE dbo.AiCimdProofControlV1 SET Enabled=1;UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=1;UPDATE dbo.AiExternalControlV2 SET Enabled=1;UPDATE dbo.AiDcrControlV3 SET Enabled=1;");
        }
        remembered=true;externalAttestation().verify();
    }
    @Override AiCaseDataAttestation externalAttestation(){return remembered?new AiCaseDataAttestation(source("ai"),source("catalog"),List.of(source("runtime"),source("bootstrap")),db,ISSUER,RESOURCE,false,contract(),AiExternalContract.REMEMBERED_V1):super.externalAttestation();}
    @Override AiCimdOAuthStore external(String role,Integer tenant,Integer user) {
        String selected=switch(role){case "v2issuer"->"rememberedissuer";case "v2resolver"->"rememberedresolver";default->role;};
        return remembered?new AiCimdOAuthStore(()->{try{return connection(selected,tenant,user);}catch(SQLException e){throw new IllegalStateException(e);}},ISSUER,RESOURCE,AiExternalContract.REMEMBERED_V1):super.external(role,tenant,user);
    }
    @Override AiCimdCaseData externalCases(){return remembered?new AiCimdCaseData(deadline->externalAttestation(),deadline->source("rememberedcase"),deadline->source("cimdreview"),db,ISSUER,RESOURCE,AiExternalContract.REMEMBERED_V1):super.externalCases();}
    AiRememberedConnectionStore management(int tenant,int user){return new AiRememberedConnectionStore(provider("rememberedconnections",tenant,user));}
    void logout(Flow flow)throws Exception {
        try(var c=owner(db);var p=c.prepareStatement("UPDATE dbo.UserSessions SET RevokedAt=SYSUTCDATETIME(),RevocationReason='USER_LOGOUT' WHERE ShaleClientId=? AND UserId=? AND SessionId=?")) {
            p.setInt(1,flow.tenant());p.setInt(2,flow.user());p.setObject(3,flow.web());p.executeUpdate();
        }
    }
    @Override void audit(UUID invocation,int tenant,int user,long caseId,int expectedPhi)throws Exception {
        try(var c=owner(db)) {
            assertEquals(1,count(c,"SELECT COUNT(*) FROM dbo.IntegrationAccessAuditLog WHERE InvocationId='"+invocation+"' AND ShaleClientId="+tenant+" AND UserId="+user+" AND Stage='READ' AND Outcome='ALLOWED_READ'"));
            assertEquals(1,count(c,"SELECT COUNT(*) FROM dbo.IntegrationAccessAuditResource r JOIN dbo.IntegrationAccessAuditLog a ON a.ShaleClientId=r.ShaleClientId AND a.Id=r.EventId WHERE a.InvocationId='"+invocation+"' AND r.Relation='RETURNED' AND r.CaseId="+caseId));
            assertEquals(1,count(c,"SELECT COUNT(*) FROM dbo.AiRememberedInvocationV1 WHERE InvocationId='"+invocation+"' AND ReadEventId IS NOT NULL AND HandoffConsumed=1"));
            assertEquals(1,count(c,"SELECT COUNT(*) FROM dbo.AiQuotaReservation WHERE InvocationId='"+invocation+"' AND RowCost=1 AND ReleasedAt IS NOT NULL"));
            assertEquals(expectedPhi,phiCount(c,tenant,user,caseId),"Each returned Overview must commit its own PHI read audit.");
        }
    }
    @Test void rememberedTwoTenantToolsRotationAndWebsiteLogout()throws Exception {
        var registration=register();String client=registration.identifier().value();approve(registration,7,72,71);approve(registration,8,82,81);
        var a=dcrConsent(client,7,72);var b=dcrConsent(client,8,82);var first=dcrRedeem(client,a);var other=dcrRedeem(client,b);
        assertTrue(first.accessExpiresAt().isAfter(first.issuedAt()));assertTrue(Duration.between(first.issuedAt(),first.accessExpiresAt()).getSeconds()<=300);
        try(var cases=externalCases()) {
            var invocation=disclosure(cases,first.accessToken(),7,72,100);disclosure(cases,other.accessToken(),8,82,200);
            try(var c=owner(db)){assertEquals(1,count(c,"SELECT COUNT(*) FROM dbo.AiRememberedUseV1 WHERE InvocationId='"+invocation+"'"));}
            assertThrows(RuntimeException.class,()->disclosure(cases,first.accessToken(),7,72,200));
            logout(a);disclosure(cases,first.accessToken(),7,72,100);
            assertEquals("none",external("v2issuer",7,72).clientProof(first.refreshToken(),client,"REFRESH").method());
            var next=external("v2issuer",7,72).refresh(first.refreshToken(),client,null,null,null,null);
            disclosure(cases,next.accessToken(),7,72,100);
            assertThrows(RuntimeException.class,()->external("v2issuer",7,72).refresh(first.refreshToken(),client,null,null,null,null));
            assertThrows(RuntimeException.class,()->cases.authenticate(next.accessToken(),System.nanoTime()+8_000_000_000L));
            disclosure(cases,other.accessToken(),8,82,200);
        }
        assertThrows(RuntimeException.class,()->authenticate(first.accessToken()),"Legacy proof must reject remembered credentials");
    }
    @Test void rememberedDisconnectAndFreshCompositionKeepOwnerBoundaries()throws Exception {
        var registration=register();String client=registration.identifier().value();approve(registration,7,72,71);approve(registration,8,82,81);
        var a=dcrConsent(client,7,72);var b=dcrConsent(client,8,82);var first=dcrRedeem(client,a);var other=dcrRedeem(client,b);
        var list=management(7,72).list(a.web());assertEquals(1,list.size());assertEquals("CONNECTED",list.getFirst().state());
        assertThrows(RuntimeException.class,()->management(8,82).disconnect(b.web(),list.getFirst().connectionId()));
        try(var cases=externalCases()){disclosure(cases,first.accessToken(),7,72,100);}
        try(var reopened=externalCases()){disclosure(reopened,first.accessToken(),7,72,100);}
        try(var c=owner(db)) {sql(c,"CREATE TRIGGER dbo.RememberedAuditFault ON dbo.EntityActionAuditLog AFTER INSERT AS THROW 51000,'Synthetic required audit failure.',1;");}
        try {
            assertThrows(RuntimeException.class,()->management(7,72).disconnect(a.web(),list.getFirst().connectionId()));
            assertEquals("CONNECTED",management(7,72).list(a.web()).getFirst().state(),"Required audit failure must roll back root, anchor and grant revocation.");
        } finally {try(var c=owner(db)){sql(c,"DROP TRIGGER dbo.RememberedAuditFault");}}
        try(var unchanged=externalCases()){disclosure(unchanged,first.accessToken(),7,72,100);}
        management(7,72).disconnect(a.web(),list.getFirst().connectionId());
        assertEquals("DISCONNECTED",management(7,72).list(a.web()).getFirst().state());
        assertThrows(RuntimeException.class,()->external("v2issuer",7,72).refresh(first.refreshToken(),client,null,null,null,null));
        try(var cases=externalCases()){assertThrows(RuntimeException.class,()->cases.authenticate(first.accessToken(),System.nanoTime()+8_000_000_000L));disclosure(cases,other.accessToken(),8,82,200);}
    }
    @Test void rememberedSchemaAndPrivateGrantDriftFailClosed()throws Exception {
        externalAttestation().verify();
        try(var c=owner(db)) {
            sql(c,"GRANT EXECUTE ON dbo.AiRememberedMintLeafV1 TO AiRememberedCaseRuntimeV1");
            assertThrows(IllegalStateException.class,()->externalAttestation().verify());
            sql(c,"REVOKE EXECUTE ON dbo.AiRememberedMintLeafV1 FROM AiRememberedCaseRuntimeV1");
            sql(c,"ALTER TABLE dbo.AiRememberedAccessV1 ADD Unexpected int NULL");
            assertThrows(IllegalStateException.class,()->externalAttestation().verify());
            sql(c,"ALTER TABLE dbo.AiRememberedAccessV1 DROP COLUMN Unexpected");
        }
        externalAttestation().verify();
        try(var c=connection("rememberedcase",null,null)) {
            assertThrows(SQLException.class,()->sql(c,"SELECT * FROM dbo.AiRememberedConnectionV1"));
            assertThrows(SQLException.class,()->sql(c,"SELECT * FROM dbo.Cases"));
            assertThrows(SQLException.class,()->sql(c,"EXEC dbo.AiRememberedMintLeafV1"));
        }
    }
}

