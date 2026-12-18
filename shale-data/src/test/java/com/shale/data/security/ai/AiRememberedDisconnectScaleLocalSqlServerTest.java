package com.shale.data.security.ai;

import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;
import java.util.jar.JarFile;
import javax.sql.DataSource;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;
import static org.junit.jupiter.api.Assertions.*;

/** Disposable installed-schema test. SQL Server returns actual plans from restricted connection sessions. */
class AiRememberedDisconnectScaleLocalSqlServerTest extends AiUntilRevokedPublicLocalSqlServerTest {
    private static final int[] HISTORY = {1_000, 5_000, 10_000};
    private static final Path FIXTURE = Path.of("../build/sql-confinement/remembered-disconnect-scale-fixture.sql");
    private static final Path UPDATE = Path.of("../docs/sql/ai-integration/until-revoked-disconnect-v2.sql");
    private static final Path CATALOG = UPDATE.resolveSibling("until-revoked-disconnect-catalog-check.sql");
    private static final Path RESTORE = UPDATE.resolveSibling("until-revoked-disconnect-v2-restore-v1.sql");

    @Test void catalogRoundTripPreservesV1BytesPermissionsReceiptsAndCommittedRevocation() throws Exception {
        Map<String,String> receipts = originalReceipts();
        assertEquals("V1", catalogVersion());
        Map<String,Integer> ids = moduleIds();
        setControls(false);
        installDisconnectUpdate();
        assertEquals("V2", catalogVersion());
        setControls(true);
        assertEquals(59800, assertThrows(SQLException.class, () -> runCatalogMutation(RESTORE)).getErrorCode());
        assertEquals("V2", catalogVersion(), "Rejected live restore leaves the V2 catalog intact");

        var registration = register();
        String client = registration.identifier().value();
        approve(registration, 7, 72, 71);
        var flow = dcrConsent(client, 7, 72);
        var tokens = dcrRedeem(client, flow);
        var ownerStore = management(7, 72);
        UUID root = ownerStore.list(flow.web()).getFirst().connectionId();
        ownerStore.disconnect(flow.web(), root);

        setControls(false);
        runCatalogMutation(RESTORE);
        runCatalogMutation(RESTORE);
        assertEquals("V1", catalogVersion(), "The original verifier must accept the exact restored graph");
        assertEquals(ids, moduleIds(), "Rollback must preserve SQL object identities and ACL attachment");
        assertEquals(receipts, originalReceipts());
        try (var c = owner(db)) {
            sql(c, Files.readString(UPDATE.resolveSibling("until-revoked-mcp-v1-verify.sql")));
            assertEquals(1, auditEvents(c, root, "DISCONNECTED"));
        }
        setControls(true);
        externalAttestation().verify();
        assertEquals("DISCONNECTED", state(ownerStore, flow.web(), root));
        assertThrows(IllegalStateException.class,
                () -> external("v2issuer", 7, 72).clientProof(tokens.refreshToken(), client, "REFRESH"));
    }

    @Override String prerequisiteText(String migration) throws Exception {
        String sql=super.prerequisiteText(migration);
        if(!Boolean.getBoolean("shale.quota.reserveCrLf")||!migration.equals("phase3b2c2.sql"))return sql;
        // Seed only the reviewed legacy definition before the historical catalogs are sealed.
        String begin="EXEC(N'ALTER PROCEDURE dbo.AiReserveQuotaV1\n";
        String next="EXEC(N'CREATE PROCEDURE dbo.ResolveAiRefreshV1";
        int start=sql.indexOf(begin),end=sql.indexOf(next,start);
        assertTrue(start>=0&&start==sql.lastIndexOf(begin)&&end>start,"Expected one reviewed reserve installer statement");
        return sql.substring(0,start)+sql.substring(start,end).replace("\n","\r\n")+sql.substring(end);
    }

    @Test void coordinatedQuotaRoundTripAcceptsBothCatalogsAndRefusesDrift(@TempDir Path extracted) throws Exception {
        var migration=UPDATE.resolveSibling("daily-quota-proposal-migration.sql");
        var rollback=UPDATE.resolveSibling("daily-quota-proposal-rollback.sql");
        String style=Boolean.getBoolean("shale.quota.reserveCrLf")?"CRLF":"LF";
        try(var retained=retainedQuotaVerifier(extracted)) {
            setControls(false);
            installDisconnectUpdate();
            assertEquals("V2",catalogVersion());
            var receipts=quotaReceipts();
            var baseline=quotaModules();
            assertEquals(6,baseline.size());
            String reserve=baseline.get("AiReserveQuotaV1").definition();
            assertEquals(style.equals("CRLF")
                            ?"d73f52950fa61ac68eacda3ffae87e5148d50384fc2e8ddb1c301f7124a64d07"
                            :"4c8aedf778949a926fdd9705a9e042a1ce583321c54a8f85b52273e357ea0508",
                    HexFormat.of().formatHex(AiSql.hash(reserve.getBytes(java.nio.charset.StandardCharsets.UTF_16LE))));
            assertQuotaInspection("BASELINE",style);
            verifyRetainedQuotaCatalog(retained);
            try(var previous=externalCases()) { previous.requireInstallationReady(); }
            assertEquals(59809, assertThrows(SQLException.class, () -> runCatalogMutation(migration)).getErrorCode(),
                    "The shipped migration must reject the local target");

            setControls(true);
            assertEquals("DAILY_QUOTA_SQL_OFF_REQUIRED",
                    assertThrows(SQLException.class,()->localQuotaMutation(migration)).getMessage());
            setControls(false);
            localQuotaMutation(migration);
            var updated=quotaModules();
            assertQuotaInspection("UPDATED",style);
            String updatedReserve=updated.get("AiReserveQuotaV1").definition();
            assertEquals(reserve.lines().count(),updatedReserve.lines().count());
            assertEquals(reserve.chars().filter(ch->ch=='\r').count(),updatedReserve.chars().filter(ch->ch=='\r').count());
            assertEquals(baseline.keySet(),updated.keySet());
            for(var name:baseline.keySet()) {
                assertEquals(baseline.get(name).objectId(),updated.get(name).objectId(),name);
                assertTrue(!baseline.get(name).definition().equals(updated.get(name).definition()),name+" must change");
            }
            assertEquals(receipts,quotaReceipts(),"Migration must retain the original V2 receipts");
            assertThrows(SQLException.class,this::catalogVersion,
                    "Historical bytes must fail the original V2 verifier while quotas are updated");
            var refused=assertThrows(InvocationTargetException.class,()->verifyRetainedQuotaCatalog(retained));
            assertEquals("com.shale.data.security.ai.AiInstallationVerificationFailure",refused.getCause().getClass().getName());
            AiInstallationVerificationFailure candidateFailure=null;
            try(var candidate=externalCases()) {
                candidate.requireInstallationReady();
            } catch(AiInstallationVerificationFailure failure) {
                candidateFailure=failure;
            }
            assertEquals("DAILY_QUOTA_SOURCE_DEFINITION_REFUSED",
                    assertThrows(SQLException.class,()->localQuotaMutation(migration)).getMessage());

            localQuotaMutation(rollback);
            assertQuotaInspection("BASELINE",style);
            assertTrue(baseline.equals(quotaModules()),"Rollback must restore all six exact definitions and object IDs");
            assertEquals(receipts,quotaReceipts(),"Rollback must retain the original V2 receipts");
            assertEquals("V2",catalogVersion());
            verifyRetainedQuotaCatalog(retained);
            try(var restored=externalCases()) { restored.requireInstallationReady(); }

            // Keep five original definitions and apply exactly one reviewed updated definition.
            try(var c=owner(db)) {
                String body=updated.get("AiPersistentRememberedDataAdmitV1").definition();
                sql(c,body.replaceFirst("^CREATE PROCEDURE ","ALTER PROCEDURE "));
            }
            var mixed=quotaModules();
            assertEquals(5,baseline.entrySet().stream().filter(e->e.getValue().equals(mixed.get(e.getKey()))).count());
            assertTrue(updated.get("AiPersistentRememberedDataAdmitV1").definition().replaceFirst("^CREATE ","ALTER ")
                    .equals(mixed.get("AiPersistentRememberedDataAdmitV1").definition().replaceFirst("^CREATE ","ALTER ")));
            assertThrows(AiInstallationVerificationFailure.class,()->externalAttestation().verify());
            try(var c=owner(db)) {
                sql(c,baseline.get("AiPersistentRememberedDataAdmitV1").definition().replaceFirst("^CREATE PROCEDURE ","ALTER PROCEDURE "));
                sql(c,reserve.replaceFirst("^CREATE PROCEDURE ","ALTER PROCEDURE ")+" /* native unknown definition */");
            }
            assertThrows(AiInstallationVerificationFailure.class,()->externalAttestation().verify());
            assertEquals("DAILY_QUOTA_SOURCE_DEFINITION_REFUSED",
                    assertThrows(SQLException.class,()->localQuotaMutation(migration)).getMessage());
            System.out.println("NATIVE_QUOTA_ACCEPTANCE lineEndings="+style+" restoredModules=6 preservedReceipts=4 "
                    +"candidateUpdated="+(candidateFailure==null?"PASS":"FAILED")
                    +" originalRestored=PASS mixedCatalogRefused=PASS unknownRefused=PASS");
            if(candidateFailure!=null) {
                throw new AssertionError("Updated catalog verification: "+candidateFailure.diagnostic()
                        +" predecessor="+candidateFailure.predecessor(),candidateFailure);
            }
        }
    }

    private record QuotaModule(int objectId,String definition) {}

    private Map<String,QuotaModule> quotaModules() throws SQLException {
        var definitions=new TreeMap<String,QuotaModule>();
        try(var c=owner(db);var query=c.createStatement();var rows=query.executeQuery("""
                SELECT o.name,o.object_id,m.definition
                FROM sys.objects o JOIN sys.sql_modules m ON m.object_id=o.object_id
                WHERE o.schema_id=SCHEMA_ID('dbo') AND o.name IN ('AiDataAdmitV1','AiCimdDataAdmitV1',
                    'AiExternalDataAdmitV2','AiRememberedDataAdmitV1','AiPersistentRememberedDataAdmitV1','AiReserveQuotaV1')
                """)) {
            while(rows.next())definitions.put(rows.getString(1),new QuotaModule(rows.getInt(2),rows.getString(3)));
        }
        return definitions;
    }

    private Map<String,String> quotaReceipts() throws SQLException {
        var receipts=new TreeMap<String,String>();
        try(var c=owner(db);var query=c.createStatement();var rows=query.executeQuery("""
                SELECT name,CONVERT(varchar(64),CONVERT(varbinary(32),value),2)
                FROM sys.extended_properties WHERE class=1 AND minor_id=0
                AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1',N'P')
                AND name IN(N'PersistentV1.Source',N'PersistentV1.Catalog',
                            N'PersistentV1.DisconnectV2Source',N'PersistentV1.DisconnectV2Catalog')
                """)) {
            while(rows.next())receipts.put(rows.getString(1),rows.getString(2));
        }
        assertEquals(4,receipts.size());
        return receipts;
    }

    private static URLClassLoader retainedQuotaVerifier(Path extracted) throws Exception {
        String input=System.getProperty("shale.quota.baselineJar");
        assertNotNull(input,"Set -Dshale.quota.baselineJar to the retained PR #2026 JAR");
        var jar=Path.of(input);
        assertEquals("1e1f4ce4dc1d27a62d9de6b19e38c7bd4e59192e28579dbaed1a963b189aa626",
                HexFormat.of().formatHex(AiSql.hash(Files.readAllBytes(jar))));
        URL[] libraries=new URL[2];
        try(var archive=new JarFile(jar.toFile())) {
            int index=0;
            for(String module:List.of("shale-data","shale-core")) {
                var entries=archive.stream().filter(e->e.getName().matches("BOOT-INF/lib/"+module+"-[^/]+\\.jar")).toList();
                assertEquals(1,entries.size(),module);
                Path library=extracted.resolve(module+".jar");
                try(var stream=archive.getInputStream(entries.getFirst())) { Files.copy(stream,library); }
                libraries[index++]=library.toUri().toURL();
            }
        }
        // Resolve core/data and catalog resources exclusively from the SHA-pinned JAR.
        // Pass only JDK interfaces across the loader boundary.
        return new URLClassLoader(libraries,ClassLoader.getPlatformClassLoader());
    }

    private void verifyRetainedQuotaCatalog(ClassLoader loader) throws Exception {
        String pkg="com.shale.data.security.ai.";
        Class<?> caseType=loader.loadClass(pkg+"AiCaseDataAttestation");
        Class<?> contractType=loader.loadClass(pkg+"AiCaseDataAttestation$Contract");
        Class<?> externalType=loader.loadClass(pkg+"AiExternalContract");
        Object external=externalType.getField("UNTIL_REVOKED_V1").get(null);
        var constructor=caseType.getConstructor(DataSource.class,DataSource.class,List.class,String.class,String.class,
                String.class,boolean.class,contractType,externalType);
        Object previous=constructor.newInstance(source("ai"),source("catalog"),List.of(source("runtime"),source("bootstrap")),
                db,ISSUER,RESOURCE,false,contractType.getField("V2").get(null),external);
        Class<?> combined=loader.loadClass(pkg+"AiCimdCaseData");
        LongFunction<Object> predecessor=deadline->previous;
        LongFunction<DataSource> caller=deadline->source("pcase");
        LongFunction<DataSource> reviewer=deadline->source("cimdreview");
        try(var verifier=(AutoCloseable)combined.getConstructor(LongFunction.class,LongFunction.class,LongFunction.class,
                String.class,String.class,String.class,externalType)
                .newInstance(predecessor,caller,reviewer,db,ISSUER,RESOURCE,external)) {
            combined.getMethod("requireInstallationReady").invoke(verifier);
        }
    }

    private void assertQuotaInspection(String state,String reserveStyle) throws Exception {
        var inspection=UPDATE.resolveSibling("daily-quota-proposal-inspect.sql");
        try(var c=owner(db);var query=c.createStatement()) {
            assertTrue(query.execute(localQuotaBatch(inspection)));
            try(var rows=query.getResultSet()) {
                int matched=0;
                while(rows.next()) {
                    assertEquals(state,rows.getString("ModuleState"));
                    String name=rows.getString("Name");
                    assertEquals(name.equals("AiReserveQuotaV1")?reserveStyle:"LF",rows.getString("DefinitionLineEndings"));
                    assertTrue(rows.getString("DefinitionSHA256").matches("[0-9A-F]{64}"),name);
                    matched++;
                }
                assertEquals(6,matched);
            }
            assertTrue(query.getMoreResults());
            try(var rows=query.getResultSet()) {
                assertTrue(rows.next());
                assertEquals("V2_MARKERS",rows.getString("DisconnectCatalogPrerequisite"));
            }
        }
    }

    private void localQuotaMutation(Path operation) throws Exception {
        try(var c=owner(db)) {installSql(c,localQuotaBatch(operation));}
    }

    private String localQuotaBatch(Path operation) throws Exception {
        String batch=Files.readString(operation).replace("\r\n","\n");
        int start=batch.indexOf("IF DB_NAME()"),end=batch.indexOf(" OR @@TRANCOUNT",start);
        assertTrue(start>=0&&end>start);
        assertTrue(db.matches("AiData_[0-9a-f]{32}_[0-9a-f]{32}"));
        return batch.substring(0,start)+"IF DB_NAME() COLLATE Latin1_General_100_BIN2<>N'"+db+"'"
                +" OR COALESCE(CONVERT(int,SERVERPROPERTY('EngineEdition')),0) NOT IN(2,3,4) OR USER_NAME()<>N'dbo'\n"
                +batch.substring(end);
    }

    @Test void optimizedDisconnectSerializesWithRefreshAndDeniesOtherOwners() throws Exception {
        setControls(false);
        installDisconnectUpdate();
        setControls(true);
        var registration = register();
        String client = registration.identifier().value();
        approve(registration, 7, 72, 71);
        var flow = dcrConsent(client, 7, 72);
        var tokens = dcrRedeem(client, flow);
        var unaffected = dcrRedeem(client, dcrConsent(client, 7, 73));
        var issuer = external("v2issuer", 7, 72);
        var ownerStore = management(7, 72);
        UUID root = ownerStore.list(flow.web()).getFirst().connectionId();
        for (int tenant : new int[]{7, 8}) {
            int otherUser = tenant == 7 ? 73 : 82;
            var otherStore = management(tenant, otherUser);
            UUID otherWeb = persistentWeb(tenant, otherUser);
            assertTrue(otherStore.list(otherWeb).stream().noneMatch(row -> row.connectionId().equals(root)));
            var denied = assertThrows(IllegalStateException.class, () -> otherStore.disconnect(otherWeb, root));
            assertEquals(59101, assertInstanceOf(SQLException.class, denied.getCause()).getErrorCode());
        }

        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        Optional<AiOAuthCredentialStore.Tokens> winner;
        try (var workers = Executors.newFixedThreadPool(2)) {
            var rotation = workers.submit(() -> {
                awaitStart(ready, start);
                try {
                    return Optional.of(issuer.refresh(tokens.refreshToken(), client, null, null, null, null));
                } catch (IllegalStateException rejected) {
                    int code = assertInstanceOf(SQLException.class, rejected.getCause()).getErrorCode();
                    assertTrue(code == 59101 || code == 58702, "Refresh must finish or receive an authority denial");
                    return Optional.<AiOAuthCredentialStore.Tokens>empty();
                }
            });
            var disconnect = workers.submit(() -> {
                awaitStart(ready, start);
                ownerStore.disconnect(flow.web(), root);
                return null;
            });
            boolean bothReady = ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            assertTrue(bothReady);
            winner = rotation.get(15, TimeUnit.SECONDS);
            disconnect.get(15, TimeUnit.SECONDS);
        }
        ownerStore.disconnect(flow.web(), root);
        assertEquals("DISCONNECTED", state(ownerStore, flow.web(), root));
        assertThrows(IllegalStateException.class, () -> issuer.clientProof(tokens.refreshToken(), client, "REFRESH"));
        try (var cases = externalCases()) {
            String access = winner.orElse(tokens).accessToken();
            assertThrows(SecurityException.class, () -> cases.authenticate(access, System.nanoTime()+8_000_000_000L));
            disclosure(cases, unaffected.accessToken(), 7, 73, 100);
        }
        if (winner.isPresent()) {
            assertThrows(IllegalStateException.class,
                    () -> issuer.clientProof(winner.get().refreshToken(), client, "REFRESH"));
        }
        try (var c = owner(db)) {
            assertEquals(1, auditEvents(c, root, "DISCONNECTED"));
            assertEquals(winner.isPresent() ? 1 : 0, auditEvents(c, root, "REFRESHED"));
            assertEquals(0, auditEvents(c, root, "REFRESH_REUSE"));
        }
        assertReplayStillRevokes(client);
    }

    private static void awaitStart(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        assertTrue(start.await(10, TimeUnit.SECONDS), "Concurrent operation did not start");
    }

    private int auditEvents(Connection c, UUID root, String event) throws SQLException {
        try (var query = c.prepareStatement("""
                SELECT COUNT(*) FROM dbo.AiRememberedConnectionV1 r
                JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=r.ShaleClientId AND g.GrantId=r.OriginalGrantId
                JOIN dbo.EntityActionAuditLog a ON a.ShaleClientId=r.ShaleClientId AND a.ActorUserId=r.UserId
                    AND a.EntityType='AI_DELEGATION_GRANT' AND a.EntityId=g.Id
                WHERE r.ConnectionId=? AND JSON_VALUE(a.Metadata,'$.AI_CONNECTION_EVENT')=?
                """)) {
            query.setObject(1, root);
            query.setString(2, event);
            try (var result = query.executeQuery()) {
                assertTrue(result.next());
                return result.getInt(1);
            }
        }
    }

    private Map<String,Integer> moduleIds() throws SQLException {
        var ids = new TreeMap<String,Integer>();
        try (var c = owner(db); var cmd = c.createStatement(); var rows = cmd.executeQuery("""
                SELECT name,object_id FROM sys.procedures WHERE schema_id=SCHEMA_ID('dbo') AND name IN
                ('AiPersistentRememberedRevokeRootV1','AiPersistentRememberedListConnectionsV1')
                """)) {
            while (rows.next()) ids.put(rows.getString(1), rows.getInt(2));
        }
        assertEquals(2, ids.size());
        return ids;
    }

    private String catalogVersion() throws Exception {
        try (var c = owner(db); var cmd = c.createStatement()) {
            boolean rows = cmd.execute(Files.readString(CATALOG));
            String version = null;
            while (rows || cmd.getUpdateCount() != -1) {
                if (rows) try (var result = cmd.getResultSet()) {
                    if (result.getMetaData().getColumnName(1).equals("DisconnectCatalogVersion")) {
                        assertNull(version);
                        assertTrue(result.next());
                        version = result.getString(1);
                        assertFalse(result.next());
                    }
                }
                rows = cmd.getMoreResults();
            }
            return assertInstanceOf(String.class, version);
        }
    }

    private void setControls(boolean enabled) throws SQLException {
        int bit = enabled ? 1 : 0;
        try (var c = owner(db)) {
            for (String table : new String[]{"AiProductCapability", "AiCimdProofControlV1", "AiCimdOAuthControlV1",
                    "AiExternalControlV2", "AiDcrControlV3"}) {
                sql(c, "UPDATE dbo." + table + " SET Enabled=" + bit + " WHERE Id=1");
            }
        }
    }

    @Test void longHistoriesUseBoundedRevocationWritesAndRetainAudit() throws Exception {
        var registration = register();
        String client = registration.identifier().value();
        approve(registration, 7, 72, 71);
        if (!Boolean.getBoolean("shale.disconnect.skipBaseline"))
            for (int generations : HISTORY) measure(client, generations, false);
        if (Boolean.getBoolean("shale.disconnect.baselineOnly")) return;

        if (!Boolean.getBoolean("shale.disconnect.skipNormalBaseline")) normalBaseline(client);
        Map<String,String> legacyReceipts = originalReceipts();
        assertThrows(java.sql.SQLException.class, this::installDisconnectUpdate,
                "A live fixture must reject the upgrade");
        try (var c = owner(db)) {
            sql(c, "UPDATE dbo.AiProductCapability SET Enabled=0;UPDATE dbo.AiCimdProofControlV1 SET Enabled=0;"
                    + "UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=0;UPDATE dbo.AiExternalControlV2 SET Enabled=0;"
                    + "UPDATE dbo.AiDcrControlV3 SET Enabled=0;");
        }
        installDisconnectUpdate();
        installDisconnectUpdate();
        assertEquals(legacyReceipts, originalReceipts(), "The upgrade must preserve both V1 receipts");
        externalAttestation().verify();
        try (var c = owner(db)) {
            sql(c, "UPDATE dbo.AiProductCapability SET Enabled=1;UPDATE dbo.AiCimdProofControlV1 SET Enabled=1;"
                    + "UPDATE dbo.AiCimdOAuthControlV1 SET Enabled=1;UPDATE dbo.AiExternalControlV2 SET Enabled=1;"
                    + "UPDATE dbo.AiDcrControlV3 SET Enabled=1;");
        }
        for (int generations : HISTORY) measure(client, generations, true);
        var flow = dcrConsent(client, 7, 72);
        dcrRedeem(client, flow);
        var store = management(7, 72);
        UUID root = store.list(flow.web()).getFirst().connectionId();
        seed(root, HISTORY[2], AiOAuthCredentialStore.opaque());
        // Exercise the actual store with its unchanged five-second statement timeout.
        long ordinary = System.nanoTime();
        store.disconnect(flow.web(), root);
        System.out.printf("DISCONNECT_SCALE normalStore=true generations=%d elapsedMs=%d%n",
                HISTORY[2], (System.nanoTime()-ordinary)/1_000_000);
        assertEquals("DISCONNECTED", store.list(flow.web()).getFirst().state());
        assertReplayStillRevokes(client);
        try (var c = owner(db); var cmd = c.createStatement()) {
            boolean rows = cmd.execute(Files.readString(Path.of("../docs/sql/mcp-disconnect-query-store-statements.sql")));
            while (rows || cmd.getUpdateCount()!=-1) {
                if (rows) cmd.getResultSet().close();
                rows = cmd.getMoreResults();
            }
        }
    }

    private void normalBaseline(String client) throws Exception {
        try (var c = owner(db)) {
            sql(c, "ALTER DATABASE CURRENT SET QUERY_STORE = ON (OPERATION_MODE=READ_WRITE, QUERY_CAPTURE_MODE=ALL)");
        }
        var flow = dcrConsent(client, 7, 72);
        dcrRedeem(client, flow);
        var store = management(7, 72);
        UUID root = store.list(flow.web()).getFirst().connectionId();
        seed(root, HISTORY[2], AiOAuthCredentialStore.opaque());
        long started = System.nanoTime();
        String outcome = "COMPLETED";
        try {
            store.disconnect(flow.web(), root);
        } catch (IllegalStateException failure) {
            var sql = assertInstanceOf(SQLException.class, failure.getCause());
            if (!timeout(sql)) throw failure;
            outcome = "DEADLINE";
        }
        System.out.printf("DISCONNECT_SCALE baselineNormalStore=true generations=%d outcome=%s elapsedMs=%d%n",
                HISTORY[2], outcome, (System.nanoTime()-started)/1_000_000);
        try (var c = owner(db)) {
            sql(c, "EXEC sys.sp_query_store_flush_db");
            try (var statement = c.createStatement(); var rows = statement.executeQuery("""
                    SELECT CASE WHEN t.query_sql_text LIKE '%UPDATE dbo.AiRememberedRefreshV1%' THEN 'REFRESH_ROWS'
                                WHEN t.query_sql_text LIKE '%UPDATE dbo.AiDelegationGrant%' THEN 'GRANT_ROWS'
                                WHEN t.query_sql_text LIKE '%UPDATE s SET RevokedAt%' THEN 'SESSION_ROWS'
                                WHEN t.query_sql_text LIKE '%UPDATE c SET RevokedAt%AiRememberedAccessV1%' THEN 'ACCESS_ROWS'
                                WHEN t.query_sql_text LIKE '%INSERT dbo.EntityActionAuditLog%' THEN 'AUDIT_INSERT'
                                ELSE 'OTHER' END AS Label,
                           SUM(r.count_executions) AS Aborted
                    FROM sys.query_store_query q JOIN sys.query_store_query_text t ON t.query_text_id=q.query_text_id
                    JOIN sys.query_store_plan p ON p.query_id=q.query_id JOIN sys.query_store_runtime_stats r ON r.plan_id=p.plan_id
                    WHERE q.object_id=OBJECT_ID('dbo.AiPersistentRememberedRevokeRootV1') AND r.execution_type=3
                    GROUP BY t.query_sql_text
                    """)) {
                while (rows.next()) System.out.printf("DISCONNECT_SCALE baselineAbortedLabel=%s count=%d%n",
                        rows.getString(1),rows.getLong(2));
            }
        }
    }

    private static boolean timeout(SQLException failure) {
        String state = failure.getSQLState();
        return failure instanceof java.sql.SQLTimeoutException || failure.getErrorCode()==-2
                || "08S01".equals(state) || "HYT00".equals(state) || "HYT01".equals(state)
                || failure.getCause() instanceof java.net.SocketTimeoutException;
    }

    private Map<String,String> originalReceipts() throws Exception {
        var receipts = new TreeMap<String,String>();
        try (var c = owner(db); var cmd = c.createStatement(); var rows = cmd.executeQuery("""
                SELECT name,CONVERT(varchar(64),CONVERT(binary(32),value),2) AS Receipt
                FROM sys.extended_properties WHERE major_id=OBJECT_ID('dbo.AiPersistentCompatibilityV1')
                AND name IN('PersistentV1.Source','PersistentV1.Catalog')
                """)) {
            while (rows.next()) receipts.put(rows.getString(1), rows.getString(2));
        }
        assertEquals(2, receipts.size());
        return receipts;
    }

    private void installDisconnectUpdate() throws Exception {
        runCatalogMutation(UPDATE);
    }

    private void runCatalogMutation(Path operation) throws Exception {
        try (var c = owner(db)) { installSql(c, Files.readString(operation)); }
    }

    private void measure(String client, int generations, boolean patched) throws Exception {
        var flow = dcrConsent(client, 7, 72);
        var tokens = dcrRedeem(client, flow);
        var store = management(7, 72);
        UUID root = store.list(flow.web()).stream().filter(r -> r.state().equals("CONNECTED")).findFirst().orElseThrow().connectionId();
        String currentRefresh = AiOAuthCredentialStore.opaque();
        seed(root, generations, currentRefresh);
        try (var c = owner(db)) {
            sql(c, "UPDATE dbo.AiCimdPublicationV1 SET FreshUntil=DATEADD(second,-1,SYSUTCDATETIME()) "
                    + "WHERE ApplicationId=(SELECT ApplicationId FROM dbo.AiCimdFamilyV1 f JOIN dbo.AiRememberedConnectionV1 r "
                    + "ON f.SessionId=r.OriginalSessionId AND f.ShaleClientId=r.ShaleClientId WHERE r.ConnectionId='" + root + "');");
        }
        if (patched && generations == HISTORY[0]) {
            assertEquals("UNAVAILABLE", state(store, flow.web(), root), "Stale publication alone changes the snapshot");
            try (var cases = externalCases(); var proof = cases.authenticate(tokens.accessToken(),
                    System.nanoTime()+8_000_000_000L)) {
                assertNotNull(proof, "Existing resource proof has a separate freshness contract");
            }
            dcr("v2stored").prepare(new DcrClientIdentifier(client));
            assertEquals("CONNECTED", state(store, flow.web(), root), "The reviewed DCR prepare path refreshes publication");
        }
        try (var c = owner(db)) { sql(c, "UPDATE dbo.AiProductCapability SET Revision=Revision+1 WHERE Id=1"); }
        assertEquals(patched ? "UNAVAILABLE" : "CONNECTED", store.list(flow.web()).stream()
                .filter(r -> r.connectionId().equals(root)).findFirst().orElseThrow().state());
        assertThrows(IllegalStateException.class, () -> external("v2issuer", 7, 72).clientProof(currentRefresh, client, "REFRESH"));
        int priorAudits;
        String beforeAuditFault = null;
        try (var c = owner(db)) {
            priorAudits = count(c, "SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='DISCONNECTED'");
            if (patched && generations == HISTORY[0]) {
                beforeAuditFault = revocationSnapshot(c, root);
                sql(c, "CREATE TRIGGER dbo.ScaleDisconnectFailure ON dbo.EntityActionAuditLog AFTER INSERT AS "
                        + "THROW 51000,'Synthetic required audit failure',1;");
            }
        }
        if (patched && generations == HISTORY[0]) {
            try {
                assertThrows(IllegalStateException.class, () -> store.disconnect(flow.web(), root));
                assertEquals("UNAVAILABLE", store.list(flow.web()).stream().filter(r -> r.connectionId().equals(root))
                        .findFirst().orElseThrow().state());
                try (var c = owner(db)) {
                    assertEquals(beforeAuditFault, revocationSnapshot(c, root),
                            "Required audit failure must roll back the original authority and credential writes");
                    assertEquals(0, auditEvents(c, root, "DISCONNECTED"));
                }
            } finally {
                try (var c = owner(db)) { sql(c, "DROP TRIGGER dbo.ScaleDisconnectFailure"); }
            }
        }

        var plans = new TreeMap<String, Plan>();
        try (var c = owner(db)) { sql(c, "GRANT SHOWPLAN TO [" + prefix + "_pconnections]"); }
        long started = System.nanoTime();
        SQLException profilingFailure = null;
        try (var runtime = connection("pconnections", 7, 72);
             var call = runtime.prepareStatement("SET STATISTICS XML ON; EXEC dbo.AiPersistentRememberedDisconnectV1 ?,?,?; SET STATISTICS XML OFF;")) {
            call.setObject(1, flow.web());
            call.setObject(2, root);
            call.setObject(3, UUID.randomUUID());
            // Diagnostic plan streaming only. The normal store retains its production timeout.
            runtime.setNetworkTimeout(Runnable::run, 90_000);
            call.setQueryTimeout(80);
            for (boolean rows = call.execute(); rows || call.getUpdateCount() != -1; rows = call.getMoreResults()) {
                if (!rows) continue;
                try (var result = call.getResultSet()) {
                    while (result.next()) collect(result.getString(1), plans);
                }
            }
        } catch (SQLException failure) {
            if (patched || !timeout(failure)) throw failure;
            profilingFailure = failure;
        } finally {
            try (var c = owner(db)) { sql(c, "REVOKE SHOWPLAN FROM [" + prefix + "_pconnections]"); }
        }
        long elapsed = (System.nanoTime()-started)/1_000_000;
        System.out.printf("DISCONNECT_SCALE patched=%s generations=%d elapsedMs=%d profilingTimeout=%s %s%n",
                patched, generations, elapsed, profilingFailure!=null, plans);
        if (profilingFailure!=null) return;
        assertTrue(plans.containsKey("REFRESH_UPDATE"), "Restricted disconnect must produce actual update statistics");
        assertTrue(plans.containsKey("AUDIT_INSERT"), "Required audit must appear in the actual plan");
        assertEquals("DISCONNECTED", store.list(flow.web()).stream().filter(r -> r.connectionId().equals(root))
                .findFirst().orElseThrow().state());
        store.disconnect(flow.web(), root);
        assertThrows(IllegalStateException.class, () -> external("v2issuer", 7, 72).clientProof(tokens.refreshToken(), client, "REFRESH"));
        try (var c = owner(db)) {
            String filter = " WHERE ConnectionId='" + root + "'";
            assertEquals(generations + 1, count(c, "SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1" + filter));
            assertEquals(patched ? 1 : generations+1,
                    count(c, "SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1" + filter + " AND RevokedAt IS NOT NULL"));
            assertEquals(priorAudits+1, count(c, "SELECT COUNT(*) FROM dbo.EntityActionAuditLog WHERE JSON_VALUE(Metadata,'$.AI_CONNECTION_EVENT')='DISCONNECTED'"));
            String leaf = " FROM dbo.AiRememberedAccessV1 a JOIN dbo.AiRememberedLeafV1 l ON l.ShaleClientId=a.ShaleClientId "
                    + "AND l.SessionId=a.SessionId AND l.GrantId=a.GrantId WHERE l.ConnectionId='" + root + "'";
            assertEquals(0, count(c, "SELECT COUNT(*)"+leaf+" AND a.ExpiresAt>SYSUTCDATETIME() AND a.RevokedAt IS NULL"));
            if (patched) assertEquals(0, count(c, "SELECT COUNT(*)"+leaf+" AND a.Generation>0 "
                    + "AND a.ExpiresAt<DATEADD(minute,-2,SYSUTCDATETIME()) AND a.RevokedAt IS NOT NULL"),
                    "An expired historical access row need not be rewritten");
        }
    }

    private static String state(AiRememberedConnectionStore store, UUID web, UUID root) {
        return store.list(web).stream().filter(row -> row.connectionId().equals(root)).findFirst().orElseThrow().state();
    }

    private String revocationSnapshot(Connection c, UUID root) throws SQLException {
        try (var query = c.prepareStatement("""
                SELECT CONCAT(CASE WHEN r.RevokedAt IS NULL THEN 0 ELSE 1 END, '/',
                    CASE WHEN g.RevokedAt IS NULL THEN 0 ELSE 1 END, '/',
                    CASE WHEN s.RevokedAt IS NULL THEN 0 ELSE 1 END, '/',
                    CASE WHEN a.RevokedAt IS NULL THEN 0 ELSE 1 END, '/',
                    (SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1 f
                     WHERE f.ShaleClientId=r.ShaleClientId AND f.ConnectionId=r.ConnectionId AND f.RevokedAt IS NOT NULL), '/',
                    (SELECT COUNT(*) FROM dbo.AiRememberedLeafV1 l
                     JOIN dbo.AiRememberedAccessV1 x ON x.ShaleClientId=l.ShaleClientId AND x.SessionId=l.SessionId
                     WHERE l.ShaleClientId=r.ShaleClientId AND l.ConnectionId=r.ConnectionId AND x.RevokedAt IS NOT NULL))
                FROM dbo.AiRememberedConnectionV1 r
                JOIN dbo.AiDelegationGrant g ON g.ShaleClientId=r.ShaleClientId AND g.GrantId=r.OriginalGrantId
                JOIN dbo.AiDelegatedSession s ON s.ShaleClientId=r.ShaleClientId AND s.SessionId=r.OriginalSessionId
                JOIN dbo.UserSessions a ON a.ShaleClientId=r.ShaleClientId AND a.SessionId=r.SecuritySessionId
                WHERE r.ConnectionId=?
                """)) {
            query.setObject(1, root);
            try (var result = query.executeQuery()) {
                assertTrue(result.next(), "Fixture must contain all original authority rows");
                return result.getString(1);
            }
        }
    }

    private void assertReplayStillRevokes(String client) throws Exception {
        var flow = dcrConsent(client, 7, 72);
        var tokens = dcrRedeem(client, flow);
        var store = management(7, 72);
        UUID root = store.list(flow.web()).getFirst().connectionId();
        var issuer = external("v2issuer",7,72);
        var replacement = issuer.refresh(tokens.refreshToken(),client,null,null,null,null);
        assertThrows(SecurityException.class, () -> issuer.refresh(tokens.refreshToken(),client,null,null,null,null));
        assertThrows(IllegalStateException.class, () -> issuer.clientProof(replacement.refreshToken(),client,"REFRESH"));
        assertEquals("DISCONNECTED", state(store, flow.web(), root));
        try (var c = owner(db)) {
            assertEquals(1, count(c, "SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1 WHERE ConnectionId='"+root+
                    "' AND ConsumedAt IS NOT NULL AND RevokedAt IS NULL"));
            assertEquals(1, count(c, "SELECT COUNT(*) FROM dbo.AiRememberedRefreshV1 WHERE ConnectionId='"+root+
                    "' AND ConsumedAt IS NULL AND RevokedAt IS NOT NULL"));
        }
    }

    private void seed(UUID root, int generations, String currentRefresh) throws Exception {
        try (var c = owner(db); var seed = c.prepareStatement(Files.readString(FIXTURE))) {
            seed.setObject(1, root);
            seed.setInt(2, generations);
            seed.setBytes(3, AiOAuthCredentialStore.digest(currentRefresh));
            seed.setQueryTimeout(45);
            seed.execute();
        }
    }

    private record Plan(long reads, long rowsRead, long writes, long cpuMs, long elapsedMs, String operators) {}
    private static void collect(String xml, Map<String, Plan> result) throws Exception {
        if (xml == null || !xml.contains("ShowPlanXML")) return;
        var parser = DocumentBuilderFactory.newInstance();
        parser.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        parser.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        parser.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var doc = parser.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        var statements = doc.getElementsByTagName("StmtSimple");
        for (int i = 0; i < statements.getLength(); i++) {
            var statement = (Element)statements.item(i);
            String sql = statement.getAttribute("StatementText").toUpperCase(Locale.ROOT);
            String operation = sql.contains("INSERT DBO.ENTITYACTIONAUDITLOG") ? "AUDIT_INSERT"
                    : sql.contains("UPDATE DBO.AIREMEMBEREDREFRESHV1") ? "REFRESH_UPDATE"
                    : sql.contains("UPDATE DBO.AIDELEGATIONGRANT") ? "ORIGINAL_OR_BASELINE_GRANT_UPDATE"
                    : sql.contains("UPDATE G SET REVOKEDAT") ? "LIVE_LEAF_GRANT_UPDATE"
                    : sql.contains("UPDATE S SET REVOKEDAT") ? "SESSION_UPDATE"
                    : sql.contains("UPDATE C SET REVOKEDAT") && sql.contains("AIREMEMBEREDACCESSV1") ? "ACCESS_UPDATE"
                    : sql.contains("UPDATE C SET REVOKEDAT") && sql.contains("AICIMDCREDENTIALV1") ? "CIMD_UPDATE" : null;
            if (operation == null) continue;
            var counters = statement.getElementsByTagName("RunTimeCountersPerThread");
            if (counters.getLength() == 0) continue; // A trigger or nested plan may be compile-only.
            long reads=0, rows=0, writes=0;
            for (int j=0;j<counters.getLength();j++) {
                var counter=(Element)counters.item(j);
                reads+=number(counter,"ActualLogicalReads");
                rows+=number(counter,"ActualRowsRead");
                writes+=number(counter,"ActualLogicalWrites");
            }
            var operators = new java.util.TreeSet<String>();
            var rels=statement.getElementsByTagName("RelOp");
            for (int j=0;j<rels.getLength();j++) {
                String op=((Element)rels.item(j)).getAttribute("PhysicalOp");
                if(op.matches("(?:Index|Clustered Index) (?:Scan|Seek|Update|Insert)|Table (?:Scan|Insert|Update)|Filter|Nested Loops|Hash Match|Sort"))
                    operators.add(op);
            }
            var times=statement.getElementsByTagName("QueryTimeStats");
            var time=times.getLength()==0 ? null : (Element)times.item(0);
            result.put(operation,new Plan(reads,rows,writes,number(time,"CpuTime"),number(time,"ElapsedTime"),String.join("/",operators)));
        }
    }
    private static long number(Element element, String property) {
        if (element==null || !element.hasAttribute(property)) return 0;
        return Long.parseLong(element.getAttribute(property));
    }
}
