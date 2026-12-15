package com.shale.data.security.ai;

import com.shale.core.security.ai.AiScope;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual full installed-schema, isolated SQL logins and unchanged legacy receipts; disposable loopback only. */
class AiUntilRevokedPublicLocalSqlServerTest extends AiRememberedPublicLocalSqlServerTest {
    boolean persistent;
    static final Map<String,String> PERSISTENT_ROLES=Map.of("pcase","AiPersistentCaseRuntimeV1","pissuer","AiPersistentOAuthIssuerV1",
            "presolver","AiPersistentOAuthResolverV1","pconnections","AiPersistentConnectionUserV1","pbrowser","AiPersistentOAuthBrowserV1",
            "ponboarding","AiPersistentOnboardingV1","papproval","AiPersistentApplicationTenantV1");
    @BeforeAll void persistentIdentities()throws Exception {
        try(var c=owner("master")){for(String role:PERSISTENT_ROLES.keySet()){
            String secret=UUID.randomUUID()+"aB9!";sql(c,"CREATE LOGIN ["+prefix+"_"+role+"] WITH PASSWORD='"+secret+"',CHECK_POLICY=OFF");secrets.put(role,secret);
        }}
    }
    @Override @BeforeEach void externalSuccessor()throws Exception {
        persistent=false;super.externalSuccessor();
        installUntilRevokedSuccessor();
    }
    void installUntilRevokedSuccessor() throws Exception {
        try(var c=owner(db)) {
            sql(c,"UPDATE dbo.AiProductCapability SET Enabled=0;UPDATE dbo.AiCimdProofControlV1 SET Enabled=0;UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=0;UPDATE dbo.AiExternalControlV2 SET Enabled=0;UPDATE dbo.AiDcrControlV3 SET Enabled=0;");
            installSql(c,Files.readString(Path.of("../docs/sql/ai-integration/until-revoked-mcp-v1.sql")));
            for(var e:PERSISTENT_ROLES.entrySet())sql(c,"ALTER ROLE "+e.getValue()+" ADD MEMBER ["+prefix+"_"+e.getKey()+"]");
            assertEquals(0,count(c,"SELECT CONVERT(int,Enabled) FROM dbo.AiProductCapability"));
            sql(c,"UPDATE dbo.AiProductCapability SET Enabled=1;UPDATE dbo.AiCimdProofControlV1 SET Enabled=1;UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=1;UPDATE dbo.AiExternalControlV2 SET Enabled=1;UPDATE dbo.AiDcrControlV3 SET Enabled=1;");
        }
        persistent=true;externalAttestation().verify();
    }
    @Override AiCaseDataAttestation externalAttestation(){return persistent?new AiCaseDataAttestation(source("ai"),source("catalog"),List.of(source("runtime"),source("bootstrap")),db,ISSUER,RESOURCE,false,contract(),AiExternalContract.UNTIL_REVOKED_V1):super.externalAttestation();}
    String persistentRole(String role){return switch(role){case "v2issuer"->"pissuer";case "v2resolver"->"presolver";case "v2browser"->"pbrowser";case "v2onboarding"->"ponboarding";default->role;};}
    @Override AiCimdOAuthStore external(String role,Integer tenant,Integer user){return persistent?new AiCimdOAuthStore(()->{try{return connection(persistentRole(role),tenant,user);}catch(SQLException e){throw new IllegalStateException(e);}},ISSUER,RESOURCE,AiExternalContract.UNTIL_REVOKED_V1):super.external(role,tenant,user);}
    @Override AiCimdCaseData externalCases(){return persistent?new AiCimdCaseData(deadline->externalAttestation(),deadline->source("pcase"),deadline->source("cimdreview"),db,ISSUER,RESOURCE,AiExternalContract.UNTIL_REVOKED_V1):super.externalCases();}
    AiTenantApplicationService persistentApproval(int tenant,int user){return new AiTenantApplicationService(provider("papproval",tenant,user),AiExternalContract.UNTIL_REVOKED_V1);}
    @Override AiTenantApplicationService.Approval approve(AiDcrApplicationStore.Registration registration,int tenant,int user,int admin){
        if(!persistent)return super.approve(registration,tenant,user,admin);
        var requested=persistentApproval(tenant,user).request(registration.application().applicationId(),registration.application().rowVersion(),com.shale.core.security.ai.AiScope.fromMask(3));
        return persistentApproval(tenant,admin).decide(requested.approvalId(),requested.rowVersion(),AiTenantApplicationService.Decision.APPROVE,com.shale.core.security.ai.AiScope.fromMask(3),0);
    }
    @Override AiRememberedConnectionStore management(int tenant,int user){return persistent?new AiRememberedConnectionStore(provider("pconnections",tenant,user),AiExternalContract.UNTIL_REVOKED_V1):super.management(tenant,user);}

    @Test void concurrentBoundRefreshRotatesOnceAndCommitsReplayRevocation() throws Exception {
        var registration = register();
        String client = registration.identifier().value();
        approve(registration, 7, 72, 71);
        var flow = dcrConsent(client, 7, 72);
        var original = dcrRedeem(client, flow);
        var unaffected = dcrRedeem(client, dcrConsent(client, 7, 73));
        var issuer = external("v2issuer", 7, 72);
        var resolver = external("v2resolver", null, null);
        assertTrue(resolver.resolve(original.refreshToken(), register().identifier().value(), "REFRESH").isEmpty());
        assertEquals("none", issuer.clientProof(original.refreshToken(), client, "REFRESH").method());
        assertEquals("none", issuer.clientProof(original.refreshToken(), client, "REFRESH").method());
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Optional<AiOAuthCredentialStore.Tokens>> attempt = () -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("Refresh barrier timed out");
                try {
                    return Optional.of(issuer.refresh(original.refreshToken(), client, null, null, null, null));
                } catch (SecurityException denied) {
                    return Optional.empty();
                }
            };
            var first = workers.submit(attempt);
            var second = workers.submit(attempt);
            boolean bothReady = ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            assertTrue(bothReady);
            var winners = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))
                    .stream().flatMap(Optional::stream).toList();
            assertEquals(1, winners.size(), "A second use of a bound refresh token must not mint another generation");
            assertSqlCode(59101, () -> issuer.clientProof(winners.getFirst().refreshToken(), client, "REFRESH"));
            try (var cases = externalCases()) {
                assertThrows(SecurityException.class, () -> cases.authenticate(winners.getFirst().accessToken(),
                        System.nanoTime() + 8_000_000_000L));
                disclosure(cases, unaffected.accessToken(), 7, 73, 100);
            }
        }
        try (var c = owner(db)) {
            assertEquals(1, count(c, "SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE ActorUserId=72 "
                    + "AND JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='REFRESHED'"));
            assertEquals(1, count(c, "SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE ActorUserId=72 "
                    + "AND JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='REFRESH_REUSE'"));
        }
        assertEquals("DISCONNECTED", management(7, 72).list(flow.web()).getFirst().state());
    }

    @Test void successorListsOlderRememberedRootAndAllowsAuditedOwnerDisconnectWithoutRefreshAuthority() throws Exception {
        var persistentStore = management(7, 72);
        var persistentIssuer = external("v2issuer", 7, 72);
        var persistentResolver = external("v2resolver", null, null);
        persistent = false;
        var registration = register();
        String client = registration.identifier().value();
        approve(registration, 7, 72, 71);
        var flow = dcrConsent(client, 7, 72);
        var tokens = dcrRedeem(client, flow);
        var olderStore = management(7, 72);
        var root = olderStore.list(flow.web()).getFirst().connectionId();
        assertEquals("none", external("v2issuer", 7, 72).clientProof(tokens.refreshToken(), client, "REFRESH").method());
        persistent = true;

        var listed = persistentStore.list(flow.web());
        assertEquals(1, listed.size());
        assertEquals(root, listed.getFirst().connectionId());
        assertEquals("CONNECTED", listed.getFirst().state(),
                "Connection lifecycle status does not establish successor OAuth authority");
        assertTrue(persistentResolver.resolve(tokens.refreshToken(), client, "REFRESH").isPresent(),
                "Owner resolution over common rows is not persistent authority");
        assertSqlCode(59501, () -> persistentIssuer.clientProof(tokens.refreshToken(), client, "REFRESH"));
        assertReadOnlyTriageProjection(root);
        var anotherOwnerWeb = persistentWeb(7, 73);
        assertSqlCode(59101, () -> management(7, 73).disconnect(anotherOwnerWeb, root));
        assertSqlCode(59101, () -> persistentStore.disconnect(UUID.randomUUID(), root));

        try (var c = owner(db)) {
            sql(c, "CREATE TRIGGER dbo.SyntheticDisconnectAuditFailure ON dbo.EntityActionAuditLog AFTER INSERT AS "
                    + "THROW 51000,'Synthetic disconnect audit failure',1;");
        }
        try {
            assertSqlCode(51000, () -> persistentStore.disconnect(flow.web(), root));
            assertEquals("CONNECTED", olderStore.list(flow.web()).getFirst().state());
        } finally {
            try (var c = owner(db)) { sql(c, "DROP TRIGGER dbo.SyntheticDisconnectAuditFailure"); }
        }
        persistentStore.disconnect(flow.web(), root);
        persistentStore.disconnect(flow.web(), root);
        assertEquals("DISCONNECTED", olderStore.list(flow.web()).getFirst().state());
        try (var c = owner(db)) {
            assertEquals(1, count(c, "SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE ActorUserId=72 "
                    + "AND JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='DISCONNECTED'"));
        }
    }

    private void assertReadOnlyTriageProjection(UUID root) throws Exception {
        String query = Files.readString(Path.of("../docs/sql/mcp-oauth-connection-triage.sql")).replace(
                "DECLARE @TenantId int = NULL, @OwnerId int = NULL, @ConnectionId uniqueidentifier = NULL;",
                "DECLARE @TenantId int = 7, @OwnerId int = 72, @ConnectionId uniqueidentifier = '" + root + "';");
        try (var c = owner(db); var command = c.createStatement()) {
            boolean result = command.execute(query);
            while (!result && command.getUpdateCount() != -1) result = command.getMoreResults();
            assertTrue(result);
            try (var rows = command.getResultSet()) {
                assertTrue(rows.next());
                assertTrue(rows.getBoolean("RootFound"));
                assertTrue(rows.getBoolean("BaseIntegrationPresent"));
                assertFalse(rows.getBoolean("PersistentTrustPresent"));
                assertFalse(rows.getBoolean("PersistentApprovalBindingCurrent"));
                assertFalse(rows.next());
            }
            for (boolean more = command.getMoreResults(); more || command.getUpdateCount() != -1;
                    more = command.getMoreResults()) {
                if (more) command.getResultSet().close();
            }
        }
    }

    @Test void clientProofSqlLockTimeoutIsDistinctFromAuthorityRejection() throws Exception {
        var registration = register();
        String client = registration.identifier().value();
        approve(registration, 7, 72, 71);
        var flow = dcrConsent(client, 7, 72);
        var tokens = dcrRedeem(client, flow);
        var root = management(7, 72).list(flow.web()).getFirst().connectionId();
        var boundedIssuer = new AiCimdOAuthStore(() -> {
            try {
                var scoped = connection("pissuer", 7, 72);
                try (var statement = scoped.createStatement()) {
                    statement.execute("SET LOCK_TIMEOUT 300");
                    return scoped;
                } catch (SQLException failure) {
                    scoped.close();
                    throw failure;
                }
            } catch (SQLException failure) {
                throw new IllegalStateException(failure);
            }
        }, ISSUER, RESOURCE, AiExternalContract.UNTIL_REVOKED_V1);
        try (var blocker = owner(db)) {
            blocker.setAutoCommit(false);
            try (var update = blocker.prepareStatement("UPDATE dbo.AiRememberedConnectionV1 "
                    + "SET RefreshGeneration=RefreshGeneration WHERE ConnectionId=?")) {
                update.setObject(1, root);
                assertEquals(1, update.executeUpdate());
                assertSqlCode(1222, () -> boundedIssuer.clientProof(tokens.refreshToken(), client, "REFRESH"));
            } finally {
                blocker.rollback();
            }
        }
        assertEquals("none", boundedIssuer.clientProof(tokens.refreshToken(), client, "REFRESH").method());
    }

    private static void assertSqlCode(int code, org.junit.jupiter.api.function.Executable call) {
        var failure = assertThrows(IllegalStateException.class, call);
        assertEquals(code, assertInstanceOf(SQLException.class, failure.getCause()).getErrorCode());
    }
    @Test void untilRevokedNativeOAuthCaseRefreshLogoutAndTenantRevocation()throws Exception {
        var registration=register();String client=registration.identifier().value();var aa=approve(registration,7,72,71);approve(registration,8,82,81);
        var a=dcrConsent(client,7,72);var b=dcrConsent(client,8,82);var first=dcrRedeem(client,a);var other=dcrRedeem(client,b);
        try(var cases=externalCases()) {
            var legacyRejection=assertThrows(AiCaseDataAccess.AuthenticationFailure.class,
                    ()->AiCaseDataAccess.authenticate(source("ai"),first.accessToken(),ISSUER,RESOURCE,System.nanoTime()+8_000_000_000L));
            assertEquals(AiCaseDataAccess.AuthenticationFailure.Reason.SQL_REJECTED,legacyRejection.reason(),
                    "The legacy credential store must reject an independently issued remembered ACCESS token");
            assertThrows(SecurityException.class,()->cases.authenticate(first.refreshToken(),System.nanoTime()+8_000_000_000L));
            for(String[] binding:new String[][]{{ISSUER+"/wrong",RESOURCE},{ISSUER,RESOURCE+"/wrong"}}) {
                assertThrows(SecurityException.class,()->AiCaseDataAccess.authenticate(source("pcase"),first.accessToken(),
                        binding[0],binding[1],System.nanoTime()+8_000_000_000L,AiCaseDataAccess.Namespace.UNTIL_REVOKED_V1));
            }
            disclosure(cases,first.accessToken(),7,72,100);disclosure(cases,other.accessToken(),8,82,200);
            assertThrows(RuntimeException.class,()->disclosure(cases,first.accessToken(),7,72,200));
            logout(a);assertEquals("none",external("v2issuer",7,72).clientProof(first.refreshToken(),client,"REFRESH").method());
            var next=external("v2issuer",7,72).refresh(first.refreshToken(),client,null,null,null,null);
            disclosure(cases,next.accessToken(),7,72,100);
            persistentApproval(7,71).decide(aa.approvalId(),aa.rowVersion(),AiTenantApplicationService.Decision.REVOKE,Set.of(),0);
            assertThrows(RuntimeException.class,()->external("v2issuer",7,72).clientProof(next.refreshToken(),client,"REFRESH"));
            assertThrows(RuntimeException.class,()->cases.authenticate(next.accessToken(),System.nanoTime()+8_000_000_000L));
            disclosure(cases,other.accessToken(),8,82,200);
        }
        try(var c=owner(db)){for(var e:historical.entrySet())assertEquals(e.getValue(),receipts(c).get(e.getKey()));assertEquals(immutableBinding,binding(c));}
    }
    @Test void untilRevokedSearchOnlyScopeAndGlobalDisableRemainAuthoritative()throws Exception {
        var registration=register();
        String client=registration.identifier().value();
        approve(registration,7,72,71);
        var scopes=Set.of(com.shale.core.security.ai.AiScope.CASES_SEARCH);
        var flow=dcrConsent(client,7,72,scopes);
        String otherClient=register().identifier().value();
        assertTrue(external("v2resolver",null,null).resolve(flow.code(),otherClient,"CODE").isEmpty(),
                "A valid code presented by a different registered client must be refused");
        var tokens=dcrRedeem(client,flow);
        try(var cases=externalCases()) {
            long deadline=System.nanoTime()+8_000_000_000L;
            try(var proof=cases.authenticate(tokens.accessToken(),deadline)) {
                assertEquals(scopes,proof.authority().effectiveScopes());
                var invocation=IntegrationInvocation.overview(proof.authority(),deadline);
                var denied=assertThrows(IntegrationReadException.class,()->cases.reader(proof,deadline)
                        .overview(invocation,100L,bytes->fail("Unapproved scope must never reach encoding")));
                assertEquals(IntegrationAccessAudit.Reason.AUTHORITY,denied.reason());
            }
            try(var c=owner(db)){sql(c,"UPDATE dbo.AiProductCapability SET Enabled=0");}
            assertThrows(SecurityException.class,()->cases.authenticate(tokens.accessToken(),System.nanoTime()+8_000_000_000L));
        }
    }
    UUID persistentWeb(int tenant,int user)throws Exception {
        UUID web=UUID.randomUUID();
        try(var c=owner(db);var p=c.prepareStatement("INSERT dbo.UserSessions(SessionId,ShaleClientId,UserId,ClientType,CurrentAccessJti,IssuedAt,ExpiresAt) VALUES(?,?,?,'WEB',NEWID(),SYSUTCDATETIME(),DATEADD(hour,2,SYSUTCDATETIME()))")) {
            p.setObject(1,web);p.setInt(2,tenant);p.setInt(3,user);p.executeUpdate();
        }
        return web;
    }
    @Test void untilRevokedTenantSettingsInstallerAndSharedCaseFlow() throws Exception {
        String login = prefix + "_policysettings";
        String secret = UUID.randomUUID() + "aB9!";
        try (var c = owner("master")) {
            sql(c, "CREATE LOGIN [" + login + "] WITH PASSWORD='" + secret + "',CHECK_POLICY=OFF");
            secrets.put("policysettings", secret);
        }
        try (var c = owner(db)) {
            sql(c, "UPDATE dbo.AiProductCapability SET Enabled=0; UPDATE dbo.AiCimdProofControlV1 SET Enabled=0;"
                    + "UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=0; UPDATE dbo.AiExternalControlV2 SET Enabled=0;"
                    + "UPDATE dbo.AiDcrControlV3 SET Enabled=0;");
            installSql(c, Files.readString(Path.of("../docs/sql/ai-integration/tenant-policy-settings-v1.sql")));
            sql(c, "CREATE USER [" + login + "] FOR LOGIN [" + login + "];"
                    + "ALTER ROLE AiTenantPolicySettingsRoleV1 ADD MEMBER [" + login + "];");
        }
        try (var stream = AiTenantPolicySettings.class.getResourceAsStream("/ai/tenant-policy-settings-v1-verify.sql");
             var c = source("cimdreview").getConnection()) {
            assertNotNull(stream);
            sql(c, new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        externalAttestation().verify();

        UUID adminA = persistentWeb(7, 71), adminB = persistentWeb(8, 81);
        var a = new AiTenantPolicySettings(provider("policysettings", 7, 71));
        var b = new AiTenantPolicySettings(provider("policysettings", 8, 81));
        var legacyA = new AiIntegrationSecurityService(provider("runtime", 7, 71));
        var legacyB = new AiIntegrationSecurityService(provider("runtime", 8, 81));
        legacyA.setTenantEnabled(false, a.inspect(adminA).rowVersion());
        legacyB.setTenantEnabled(false, b.inspect(adminB).rowVersion());
        assertFalse(a.inspect(adminA).enabled());
        assertFalse(b.inspect(adminB).enabled());

        a.enable(adminA, a.inspect(adminA).rowVersion());
        assertFalse(b.inspect(adminB).enabled());
        b.enable(adminB, b.inspect(adminB).rowVersion());
        try (var c = owner(db)) {
            sql(c, "UPDATE dbo.AiProductCapability SET Enabled=1; UPDATE dbo.AiCimdProofControlV1 SET Enabled=1;"
                    + "UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=1; UPDATE dbo.AiExternalControlV2 SET Enabled=1;"
                    + "UPDATE dbo.AiDcrControlV3 SET Enabled=1;");
        }
        var registration = register();
        var client = registration.identifier().value();
        approve(registration, 7, 72, 71);
        assertNull(onboarding(8, 82).find(client, persistentWeb(8, 82)).approval());
        approve(registration, 8, 82, 81);
        var tokensA = dcrRedeem(client, dcrConsent(client, 7, 72));
        var tokensB = dcrRedeem(client, dcrConsent(client, 8, 82));
        try (var cases = externalCases()) {
            disclosure(cases, tokensA.accessToken(), 7, 72, 100);
            disclosure(cases, tokensB.accessToken(), 8, 82, 200);
            assertThrows(RuntimeException.class, () -> disclosure(cases, tokensA.accessToken(), 7, 72, 200));
            assertThrows(RuntimeException.class, () -> disclosure(cases, tokensB.accessToken(), 8, 82, 100));
            legacyA.setTenantEnabled(false, a.inspect(adminA).rowVersion());
            assertThrows(RuntimeException.class, () -> cases.authenticate(tokensA.accessToken(), System.nanoTime() + 8_000_000_000L));
            disclosure(cases, tokensB.accessToken(), 8, 82, 200);
        }
    }

    @Test void untilRevokedMissingGrantAndRequiredAuditFailureStayDenied()throws Exception {
        var registration=register();String client=registration.identifier().value();
        var old=super.approve(registration,7,72,71);
        assertTrue(external("v2browser",7,72).loadClient(client,persistentWeb(7,72)).isEmpty(),"A timed approval alone is not persistent tenant trust");
        try(var c=owner(db)){sql(c,"CREATE TRIGGER dbo.PersistentAuditFault ON dbo.EntityActionAuditLog AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE Metadata LIKE '%AI_APPROVAL_LIFETIME%') THROW 59999,'Synthetic persistent audit failure',1;END;");}
        try {assertThrows(RuntimeException.class,()->persistentApproval(7,71).grantUntilRevoked(old.approvalId(),old.rowVersion()));}
        finally {try(var c=owner(db)){assertEquals(0,count(c,"SELECT COUNT(*) FROM dbo.AiUntilRevokedApprovalV1"));sql(c,"DROP TRIGGER dbo.PersistentAuditFault");}}
        assertTrue(external("v2browser",7,72).loadClient(client,persistentWeb(7,72)).isEmpty(),"Required audit failure must leave persistent trust absent");
        persistentApproval(7,71).grantUntilRevoked(old.approvalId(),old.rowVersion());
        var flow=dcrConsent(client,7,72);var tokens=dcrRedeem(client,flow);
        try(var cases=externalCases()){disclosure(cases,tokens.accessToken(),7,72,100);}
        management(7,72).disconnect(flow.web(),management(7,72).list(flow.web()).getFirst().connectionId());
        assertThrows(RuntimeException.class,()->external("v2issuer",7,72).refresh(tokens.refreshToken(),client,null,null,null,null));
    }
    @Test void untilRevokedCimdPublicationUsesPersistentBrowserTokenAndCaseAuthority()throws Exception {
        persistentApproval(7,71).grantUntilRevoked(approvalA.approvalId(),approvalA.rowVersion());
        var flow = cimdConsent(72);
        var tokens = dcrRedeem(EXTERNAL, flow);
        try(var cases=externalCases()){disclosure(cases,tokens.accessToken(),7,72,100);}
        var next=external("v2issuer",7,72).refresh(tokens.refreshToken(),EXTERNAL,null,null,null,null);
        try(var cases=externalCases()){disclosure(cases,next.accessToken(),7,72,100);}
        management(7,72).disconnect(flow.web(),management(7,72).list(flow.web()).getFirst().connectionId());
        assertThrows(RuntimeException.class,()->external("v2issuer",7,72).clientProof(next.refreshToken(),EXTERNAL,"REFRESH"));
    }
    @Test void sameDcrApplicationNeedsOneTenantApprovalAndThreeIndependentConsents() throws Exception {
        var registration = register();
        var client = registration.identifier().value();
        var approval = approve(registration, 7, 71, 71);
        var administrator = dcrConsent(client, 7, 71);
        var firstEmployee = dcrConsent(client, 7, 72);
        var secondEmployee = dcrConsent(client, 7, 73);
        var administratorTokens = dcrRedeem(client, administrator);
        var firstTokens = dcrRedeem(client, firstEmployee);
        var secondTokens = dcrRedeem(client, secondEmployee);

        for (var flow : List.of(administrator, firstEmployee, secondEmployee)) {
            assertSameTenantApproval(client, approval, flow);
        }
        assertTrue(onboarding(8, 82).find(client, persistentWeb(8, 82)).approval() == null,
                "Tenant trust never transfers to the second tenant");

        var firstOwner = management(7, 72);
        var secondOwner = management(7, 73);
        var firstRoot = firstOwner.list(firstEmployee.web()).getFirst().connectionId();
        var secondRoot = secondOwner.list(secondEmployee.web()).getFirst().connectionId();
        assertFalse(firstRoot.equals(secondRoot), "Employee consents must create separate roots");
        try (var cases = externalCases()) {
            disclosure(cases, administratorTokens.accessToken(), 7, 71, 100);
            disclosure(cases, firstTokens.accessToken(), 7, 72, 100);
            disclosure(cases, secondTokens.accessToken(), 7, 73, 100);
        }
        assertThrows(RuntimeException.class, () -> secondOwner.disconnect(secondEmployee.web(), firstRoot));
        firstOwner.disconnect(firstEmployee.web(), firstRoot);
        assertEquals("DISCONNECTED", firstOwner.list(firstEmployee.web()).getFirst().state());
        assertEquals("CONNECTED", secondOwner.list(secondEmployee.web()).getFirst().state());

        // A fresh connection composition exercises persisted authority, independent of a browser or client cache.
        try (var reopened = externalCases()) {
            assertThrows(RuntimeException.class, () -> reopened.authenticate(firstTokens.accessToken(),
                    System.nanoTime() + 8_000_000_000L));
            disclosure(reopened, secondTokens.accessToken(), 7, 73, 100);
        }
        assertThrows(RuntimeException.class, () -> external("v2issuer", 7, 72)
                .refresh(firstTokens.refreshToken(), client, null, null, null, null));
        logout(secondEmployee);
        var rotated = external("v2issuer", 7, 73)
                .refresh(secondTokens.refreshToken(), client, null, null, null, null);
        try (var reopened = externalCases()) {
            disclosure(reopened, rotated.accessToken(), 7, 73, 100);
        }
    }

    @Test void deactivatedEmployeeLosesToolAndRefreshWhileAnotherEmployeeRetainsAccess() throws Exception {
        var registration = register();
        var client = registration.identifier().value();
        approve(registration, 7, 71, 71);
        var first = dcrRedeem(client, dcrConsent(client, 7, 72));
        var second = dcrRedeem(client, dcrConsent(client, 7, 73));

        try (var cases = externalCases()) {
            disclosure(cases, first.accessToken(), 7, 72, 100);
            try (var c = owner(db); var statement = c.prepareStatement(
                    "UPDATE dbo.Users SET is_deleted=1 WHERE ShaleClientId=? AND Id=?")) {
                statement.setInt(1, 7);
                statement.setInt(2, 72);
                assertEquals(1, statement.executeUpdate(), "Deactivate exactly the synthetic employee");
            }
            assertThrows(RuntimeException.class, () -> cases.authenticate(first.accessToken(),
                    System.nanoTime() + 8_000_000_000L));
            assertThrows(RuntimeException.class, () -> external("v2issuer", 7, 72)
                    .refresh(first.refreshToken(), client, null, null, null, null));
            disclosure(cases, second.accessToken(), 7, 73, 100);
        }
    }

    @Test void freshDcrRegistrationsWithIdenticalMetadataHaveSeparateTenantTrust() throws Exception {
        var approved = register();
        approve(approved, 7, 71, 71);
        var newInstallation = register();
        var client = newInstallation.identifier().value();
        assertFalse(approved.identifier().value().equals(client), "Each DCR registration assigns a new identity");
        assertFalse(approved.application().applicationId().equals(newInstallation.application().applicationId()),
                "Identical registration metadata cannot merge application identities");

        var employeeWeb = persistentWeb(7, 72);
        assertTrue(onboarding(7, 72).find(client, employeeWeb).approval() == null,
                "A fresh registration does not inherit the original approval");
        var pending = persistentApproval(7, 72).request(newInstallation.application().applicationId(),
                newInstallation.application().rowVersion(), AiScope.fromMask(3));
        assertEquals("PENDING", pending.state());
        assertTrue(external("v2browser", 7, 72).loadClient(client, employeeWeb).isEmpty(),
                "Employee authorization waits for review of this exact application");
        var previous = onboarding(7, 72).find(approved.identifier().value(), employeeWeb);
        assertTrue(previous.untilRevoked(), "A new installation does not invalidate the prior trusted identity");
    }

    @Test void cimdSamePublishedIdentityReusesApprovalForSeparateEmployees() throws Exception {
        var approval = approvalA;
        persistentApproval(7, 71).grantUntilRevoked(approval.approvalId(), approval.rowVersion());
        for (int user : new int[]{71, 72, 73}) {
            var flow = cimdConsent(user);
            assertSameTenantApproval(EXTERNAL, approval, flow);
            var tokens = dcrRedeem(EXTERNAL, flow);
            assertEquals(1, management(7, user).list(flow.web()).size(),
                    "Each consent must produce one owner-visible connection");
            try (var cases = externalCases()) {
                disclosure(cases, tokens.accessToken(), 7, user, 100);
            }
        }
    }

    private Flow cimdConsent(int user) throws Exception {
        var web = persistentWeb(7, user);
        var transaction = UUID.randomUUID();
        var nonce = AiOAuthCredentialStore.opaque();
        var code = AiOAuthCredentialStore.opaque();
        var browser = external("v2browser", 7, user);
        assertTrue(browser.loadClient(EXTERNAL, web).isPresent());
        var scopes = AiScope.fromMask(3);
        browser.begin(transaction, web, EXTERNAL, CALLBACK, AiOAuthExchangeStore.challenge(VERIFIER),
                "Synthetic CIMD state", scopes, nonce);
        assertTrue(browser.findIntent(nonce, web).isPresent());
        assertTrue(external("v2resolver", null, null).resolve(code, EXTERNAL, "CODE").isEmpty(),
                "Tenant approval must not issue a personal grant without consent");
        browser.approve(transaction, web, scopes);
        browser.complete(transaction, web, scopes, code);
        return new Flow(7, user, transaction, web, nonce, code);
    }

    private AiCimdOnboardingStore onboarding(int tenant, int user) {
        return new AiCimdOnboardingStore(provider("ponboarding", tenant, user),
                ISSUER, RESOURCE, AiExternalContract.UNTIL_REVOKED_V1);
    }

    private void assertSameTenantApproval(String client, AiTenantApplicationService.Approval expected, Flow flow) {
        var state = onboarding(flow.tenant(), flow.user()).find(client, flow.web());
        assertTrue(state.untilRevoked(), "Current tenant trust must persist across employees");
        var actual = state.approval();
        assertTrue(actual.approvalId().equals(expected.approvalId()), "Each employee uses the same tenant approval");
        assertEquals(expected.applicationRevision(), actual.applicationRevision());
        assertEquals(expected.ceiling(), actual.ceiling());
        assertEquals(flow.user() == 71, state.admin());
    }

    @Test void untilRevokedCatalogAndPrivateCapabilityDriftFailClosed()throws Exception {
        externalAttestation().verify();
        try(var c=owner(db)) {
            sql(c,"GRANT EXECUTE ON dbo.AiPersistentRememberedMintLeafV1 TO AiPersistentCaseRuntimeV1");
            assertThrows(IllegalStateException.class,()->externalAttestation().verify());
            sql(c,"REVOKE EXECUTE ON dbo.AiPersistentRememberedMintLeafV1 FROM AiPersistentCaseRuntimeV1");
            sql(c,"ALTER TABLE dbo.AiUntilRevokedApprovalV1 ADD Unexpected int NULL");
            assertThrows(IllegalStateException.class,()->externalAttestation().verify());
            sql(c,"ALTER TABLE dbo.AiUntilRevokedApprovalV1 DROP COLUMN Unexpected");
        }
        externalAttestation().verify();
        try(var c=connection("pcase",null,null)){
            assertThrows(SQLException.class,()->sql(c,"SELECT * FROM dbo.AiUntilRevokedApprovalV1"));
            assertThrows(SQLException.class,()->sql(c,"SELECT * FROM dbo.Cases"));
            assertThrows(SQLException.class,()->sql(c,"EXEC dbo.AiPersistentRememberedMintLeafV1"));
        }
    }
}
