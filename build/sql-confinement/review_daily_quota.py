"""Generate the coordinated SQL quota update and its exact catalog fingerprints."""
import argparse
import hashlib
import io
import pathlib
import re
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
SQL = ROOT / 'docs/sql/ai-integration'
JAR_SHA256 = '1e1f4ce4dc1d27a62d9de6b19e38c7bd4e59192e28579dbaed1a963b189aa626'
MODULES = {
    'AiDataAdmitV1': ('phase3b8-confinement.sql', 'hex'),
    'AiCimdDataAdmitV1': ('universal-pr4a-proof.sql', 'hex'),
    'AiExternalDataAdmitV2': ('universal-pr-c1-external-v2.sql', 'quoted'),
    'AiRememberedDataAdmitV1': ('remembered-mcp-v1.sql', 'hex'),
    'AiPersistentRememberedDataAdmitV1': ('until-revoked-mcp-v1.sql', 'hex'),
    'AiReserveQuotaV1': ('phase3b2c2.sql', 'quoted'),
}
OLD = (1000, 200, 500)
NEW = (6000, 500, 6000)
TERMS = (
    'COALESCE(SUM(CONVERT(int,RowCost)),0)+@cost>',
    'COALESCE(SUM(CASE WHEN UserId=@u THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>',
    'COALESCE(SUM(CASE WHEN IntegrationId={integration} THEN CONVERT(int,RowCost) ELSE 0 END),0)+@cost>',
)


def sha_bytes(data):
    return hashlib.sha256(data).hexdigest()


def definition_hash(body):
    return sha_bytes(body.encode('utf-16le'))


def bodies():
    for name, (file, encoding) in MODULES.items():
        source = (SQL / file).read_text(encoding='utf-8')
        head = rf'^(?:CREATE|ALTER) PROCEDURE dbo\.{name}\b'
        if encoding == 'hex':
            snippets = (bytes.fromhex(m).decode('utf-16le')
                        for m in re.findall(r'CONVERT\(nvarchar\(max\),0x([0-9a-fA-F]{90,})\)', source))
        else:
            snippets = (m.replace("''", "'")
                        for m in re.findall(r"EXEC\(N'((?:CREATE|ALTER) PROCEDURE (?:[^']|'')*)'\);", source))
        matches = [body for body in snippets if re.match(head, body)]
        if len(matches) != 1:
            raise ValueError(f'{name}: expected exactly one deployed source definition')
        # SQL Server retains CREATE in sys.sql_modules for the historical reserve ALTER,
        # as verified against the installed baseline and its original catalog receipt.
        yield name, as_verb(matches[0], 'CREATE')


def change(name, body, source, target):
    integration = '@integration' if name == 'AiReserveQuotaV1' else '@IntegrationId'
    for term, previous, updated in zip(TERMS, source, target):
        expression = re.escape(term.format(integration=integration)) + rf'{previous}\b'
        body, count = re.subn(expression, lambda m: m[0][:-len(str(previous))] + str(updated), body)
        if count != 1:
            raise ValueError(f'{name}: quota predicate did not match exactly once')
    return body


PACKAGE_CATALOGS = (
    'confinement-v2-modules.properties', 'confinement-v2-audit-lookup-catalog.sql',
    'registry-remembered-v1-catalog.sql', 'registry-until-revoked-disconnect-v2-catalog.sql',
    'authorization-remembered-v1-catalog.sql', 'authorization-until-revoked-disconnect-v2-catalog.sql',
    'authorization-dcr-v3-catalog.sql',
)
PACKAGE_CLASSES = (
    'AiDailyQuotaCatalog', 'AiCaseDataAttestation', 'AiCimdCaseData', 'AiRegistryIdentityAttestation',
)


def nested_data_jar(jar):
    with zipfile.ZipFile(jar) as application:
        (data_jar,) = (n for n in application.namelist() if re.fullmatch(r'BOOT-INF/lib/shale-data-[^/]+\.jar', n))
        return zipfile.ZipFile(io.BytesIO(application.read(data_jar)))


def package_pins(jar):
    if sha_bytes(jar.read_bytes()) != JAR_SHA256:
        raise ValueError('Expected exact deployed PR #2026 application JAR')
    with nested_data_jar(jar) as data:
        return {name: data.read('ai/'+name).decode('utf-8') for name in PACKAGE_CATALOGS}


def verify_candidate(candidate, original):
    previous = package_pins(original)
    with nested_data_jar(candidate) as current, nested_data_jar(original) as prior:
        if current.read('ai/daily-quota-catalog.sql').decode('utf-8').replace('\r\n', '\n') != catalog_prefix():
            raise ValueError('Candidate packaged quota fingerprints differ from reviewed source')
        for name, text in previous.items():
            if current.read('ai/'+name).decode('utf-8').replace('\r\n', '\n') != text.replace('\r\n', '\n'):
                raise ValueError(f'Candidate changed a historical attestation resource: {name}')
        root = 'com/shale/data/security/ai/'
        if root+'AiDailyQuotaCatalog.class' in prior.namelist():
            raise ValueError('Unexpected quota support in the retained baseline')
        for name in PACKAGE_CLASSES:
            bytecode = current.read(root+name+'.class')
            if b'AiDailyQuotaCatalog' not in bytecode:
                raise ValueError(f'Candidate is missing quota verification wiring: {name}')
    return sha_bytes(candidate.read_bytes())


def evidence(jar):
    resources = package_pins(jar)
    for name, original in bodies():
        updated = change(name, original, OLD, NEW)
        old_hash, new_hash = definition_hash(original), definition_hash(updated)
        candidates = [path for path, content in resources.items()
                      if re.search(rf'\b{name}\b', content) and old_hash in content.lower()]
        if name != 'AiReserveQuotaV1' and not candidates:
            raise ValueError(f'{name}: shipped hash not identified')
        if any(new_hash in content.lower() for content in resources.values()):
            raise ValueError(f'{name}: unexpected candidate hash accepted by current verifier')
        yield name, old_hash, new_hash, candidates


FENCE = """SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 3000;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ROWCOUNT 0;
IF DB_NAME() COLLATE Latin1_General_100_BIN2<>N'Shale'
 OR COALESCE(LOWER(CONVERT(sysname,SERVERPROPERTY('ServerName'))),N'') NOT IN(N'shale',N'shale.database.windows.net')
 OR COALESCE(CONVERT(int,SERVERPROPERTY('EngineEdition')),0)<>5 OR USER_NAME()<>N'dbo'
 OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59809,'DAILY_QUOTA_TARGET_REFUSED',1;
"""
CONTROLS = ('AiProductCapability', 'AiCimdProofControlV1', 'AiCimdOAuthControlV1',
            'AiExternalControlV2', 'AiDcrControlV3')
END = """ COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
"""
V2 = """(SELECT COUNT(*) FROM sys.extended_properties
 WHERE class=1 AND minor_id=0 AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1',N'P')
 AND (name=N'PersistentV1.DisconnectV2Source'
      AND CONVERT(binary(32),value)=0x9065aeb272f07d7b48c1c32eb1522a42a537a258111f867724035ed41a87a788
      OR name=N'PersistentV1.DisconnectV2Catalog' AND DATALENGTH(CONVERT(varbinary(8000),value))=32))"""


def as_verb(body, verb):
    return re.sub(r'^(?:CREATE|ALTER)(?= PROCEDURE )', verb, body, count=1)


def pins():
    for name, original in bodies():
        formats = [('LF', original)]
        if name == 'AiReserveQuotaV1':
            formats.append(('CRLF', original.replace('\n', '\r\n')))
        for line_endings, stored in formats:
            changed = change(name, stored, OLD, NEW)
            yield (name, line_endings, definition_hash(stored),
                   definition_hash(as_verb(changed, 'CREATE')), definition_hash(as_verb(changed, 'ALTER')))


def reviewed():
    return """DECLARE @DailyQuotaReviewed table(
 Name sysname, LineEndings varchar(4), Baseline binary(32), UpdatedCreate binary(32), UpdatedAlter binary(32),
 PRIMARY KEY(Name,LineEndings));
INSERT @DailyQuotaReviewed VALUES
""" + ',\n'.join(f" (N'{name}','{line_endings}',0x{old},0x{new_create},0x{new_alter})"
                for name, line_endings, old, new_create, new_alter in pins()) + ';\n'


def transforms(source, target, variable, integration):
    for term, a, b in zip(TERMS, source, target):
        prefix = "N'" + term.replace('{integration}', integration)
        yield f"  SET {variable}=REPLACE({variable} COLLATE Latin1_General_100_BIN2,{prefix}{a} OR',{prefix}{b} OR');"


def snapshot():
    return """DECLARE @DailyQuotaState table(
 Name sysname PRIMARY KEY, ObjectId int, ActualHash binary(32), LineEndings varchar(4),
 ModuleState varchar(20));
INSERT @DailyQuotaState
 SELECT n.Name,m.object_id,h.ActualHash,r.LineEndings,CASE
  WHEN m.definition IS NULL THEN 'MISSING_OR_HIDDEN'
  WHEN COALESCE(o.principal_id,s.principal_id)<>1 OR m.uses_ansi_nulls<>1 OR m.uses_quoted_identifier<>1
    OR m.execute_as_principal_id IS NOT NULL
    OR EXISTS(SELECT 1 FROM sys.crypt_properties cp WHERE cp.major_id=m.object_id) THEN 'DRIFT'
  WHEN h.ActualHash=r.Baseline THEN 'BASELINE'
  WHEN h.ActualHash IN (r.UpdatedCreate,r.UpdatedAlter) THEN 'UPDATED'
  ELSE 'DRIFT' END
 FROM (SELECT DISTINCT Name FROM @DailyQuotaReviewed) n
 LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+n.Name,N'P')
 LEFT JOIN sys.objects o ON o.object_id=m.object_id LEFT JOIN sys.schemas s ON s.schema_id=o.schema_id
 CROSS APPLY(SELECT HASHBYTES('SHA2_256',m.definition) AS ActualHash) h
 LEFT JOIN @DailyQuotaReviewed r ON r.Name=n.Name AND h.ActualHash IN(r.Baseline,r.UpdatedCreate,r.UpdatedAlter);
"""


def catalog_prefix():
    # The initial state and the candidate's state are each a closed set. The
    # historical SQL verifier remains authoritative for all other graph entries.
    return ('-- Generated by build/sql-confinement/review_daily_quota.py.\nSET NOCOUNT ON;\n'
            + reviewed() + snapshot()
            + """DECLARE @DailyQuotaProjection table(ObjectId int PRIMARY KEY, ActualHash binary(32), BaselineDefinition nvarchar(max));
IF EXISTS(SELECT 1 FROM @DailyQuotaState WHERE ModuleState='UPDATED')
BEGIN
 IF EXISTS(SELECT 1 FROM @DailyQuotaState WHERE ModuleState<>'UPDATED') OR """ + V2 + """<>2
  THROW 59809,'DAILY_QUOTA_CATALOG_STATE_REFUSED',1;
 DECLARE @dqId int,@dqName sysname,@dqActual binary(32),@dqBody nvarchar(max),@dqIntegration nvarchar(20);
 DECLARE dqModules CURSOR LOCAL FAST_FORWARD FOR SELECT ObjectId,Name,ActualHash FROM @DailyQuotaState;
 OPEN dqModules;
 FETCH NEXT FROM dqModules INTO @dqId,@dqName,@dqActual;
 WHILE @@FETCH_STATUS=0
 BEGIN
  SET @dqBody=OBJECT_DEFINITION(@dqId);
  IF @dqBody IS NULL OR HASHBYTES('SHA2_256',@dqBody)<>@dqActual
   THROW 59809,'DAILY_QUOTA_CATALOG_DRIFT',1;
  SET @dqIntegration=CASE WHEN @dqName=N'AiReserveQuotaV1' THEN N'@integration' ELSE N'@IntegrationId' END;
""" + '\n'.join(transforms(NEW, OLD, '@dqBody', "'+@dqIntegration+N'")) + """
  -- Match the historical CREATE bytes for this exact updated representation.
  -- Threshold substitution and the verb change leave line endings intact.
  IF LEFT(@dqBody,16) COLLATE Latin1_General_100_BIN2=N'ALTER PROCEDURE '
   SET @dqBody=STUFF(@dqBody,1,5,N'CREATE');
  IF NOT EXISTS(SELECT 1 FROM @DailyQuotaReviewed WHERE Name=@dqName
    AND @dqActual IN(UpdatedCreate,UpdatedAlter) AND Baseline=HASHBYTES('SHA2_256',@dqBody))
   THROW 59809,'DAILY_QUOTA_PROJECTION_REFUSED',1;
  INSERT @DailyQuotaProjection VALUES(@dqId,@dqActual,@dqBody);
  FETCH NEXT FROM dqModules INTO @dqId,@dqName,@dqActual;
 END;
 CLOSE dqModules;
 DEALLOCATE dqModules;
END
ELSE IF EXISTS(SELECT 1 FROM @DailyQuotaState WHERE ModuleState<>'BASELINE')
 THROW 59809,'DAILY_QUOTA_CATALOG_STATE_REFUSED',1;
""")


def render(reverse):
    before, after = (NEW, OLD) if reverse else (OLD, NEW)
    first, second = ('UPDATED', 'BASELINE') if reverse else ('BASELINE', 'UPDATED')
    description = 'rollback' if reverse else 'migration'
    lines = [f'-- PR #2028 coordinated daily quota {description}. Separately authorize execution with application MCP and SQL OFF.',
             FENCE, 'BEGIN TRY\n BEGIN TRANSACTION;\n DECLARE @lock int;']
    for lock in ('AiSchemaV1', 'AiCapabilityV1'):
        lines.append(f" EXEC @lock=sys.sp_getapplock @Resource=N'{lock}',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;")
        lines.append(" IF @lock<0 THROW 59809,'DAILY_QUOTA_LOCK_REFUSED',1;")
    checks = [f'NOT EXISTS(SELECT 1 FROM dbo.{name} WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0)' for name in CONTROLS]
    lines.extend((' IF ' + '\n OR '.join(checks) + "\n THROW 59809,'DAILY_QUOTA_SQL_OFF_REQUIRED',1;",
                  " IF " + V2 + "<>2 THROW 59809,'DAILY_QUOTA_V2_REQUIRED',1;",
                  reviewed(), snapshot(),
                  f" IF EXISTS(SELECT 1 FROM @DailyQuotaState WHERE ModuleState<>'{first}')",
                  " THROW 59809,'DAILY_QUOTA_SOURCE_DEFINITION_REFUSED',1;",
                  """ DECLARE @name sysname,@id int,@sourceHash binary(32),@body nvarchar(max),@integration nvarchar(20);
 DECLARE modules CURSOR LOCAL FAST_FORWARD FOR SELECT Name,ObjectId,ActualHash FROM @DailyQuotaState ORDER BY Name;
 OPEN modules;
 FETCH NEXT FROM modules INTO @name,@id,@sourceHash;
 WHILE @@FETCH_STATUS=0
 BEGIN
  SET @body=OBJECT_DEFINITION(@id);
  IF @body IS NULL OR HASHBYTES('SHA2_256',@body)<>@sourceHash
   THROW 59809,'DAILY_QUOTA_SOURCE_DEFINITION_REFUSED',1;
  SET @integration=CASE WHEN @name=N'AiReserveQuotaV1' THEN N'@integration' ELSE N'@IntegrationId' END;"""))
    lines.extend(transforms(before, after, '@body', "'+@integration+N'"))
    lines.extend(("""  IF LEFT(@body,17) COLLATE Latin1_General_100_BIN2=N'CREATE PROCEDURE '
   SET @body=STUFF(@body,1,6,N'ALTER');
  EXEC sys.sp_executesql @body;
  FETCH NEXT FROM modules INTO @name,@id,@sourceHash;
 END;
 CLOSE modules;
 DEALLOCATE modules;
 IF EXISTS(SELECT 1 FROM @DailyQuotaState q JOIN @DailyQuotaReviewed r
 ON q.Name=r.Name AND q.LineEndings=r.LineEndings
 LEFT JOIN sys.sql_modules m ON m.object_id=q.ObjectId AND q.ObjectId=OBJECT_ID(N'dbo.'+q.Name,N'P')
 WHERE m.definition IS NULL OR """.rstrip()
                  + ("\n HASHBYTES('SHA2_256',m.definition)<>r.Baseline"
                     if reverse else "\n HASHBYTES('SHA2_256',m.definition) NOT IN(r.UpdatedCreate,r.UpdatedAlter)")
                  + ")\n THROW 59809,'DAILY_QUOTA_RESULT_DEFINITION_REFUSED',1;",
                  END, f"SELECT '{second}' AS DailyQuotaCatalogState;", ''))
    return '\n'.join(lines)


def inspect():
    return ("-- Read-only module identity evidence. Returns no definitions, data, or credentials.\n"
            + FENCE.replace('SET XACT_ABORT ON;\n', '')
            + reviewed() + snapshot()
            + "SELECT Name,ModuleState,LineEndings AS DefinitionLineEndings,\n"
            + " CONVERT(char(64),ActualHash,2) AS DefinitionSHA256 FROM @DailyQuotaState ORDER BY Name;\n"
            + "SELECT CASE WHEN " + V2 + "=2 THEN 'V2_MARKERS' ELSE 'REFUSED' END AS DisconnectCatalogPrerequisite;\n")



def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--check', action='store_true')
    ap.add_argument('--jar', type=pathlib.Path)
    ap.add_argument('--candidate', type=pathlib.Path)
    options = ap.parse_args()
    if options.candidate and not options.jar:
        ap.error('--candidate requires --jar for the retained production baseline')
    for suffix, sql in [('migration', render(False)), ('rollback', render(True)), ('inspect', inspect())]:
        path = SQL / f'daily-quota-proposal-{suffix}.sql'
        if options.check:
            if path.read_text(encoding='utf-8') != sql:
                raise ValueError(f'Generated SQL drift: {path.name}')
        else:
            path.write_text(sql, encoding='utf-8', newline='\n')
    path = ROOT / 'shale-data/src/main/resources/ai/daily-quota-catalog.sql'
    sql = catalog_prefix()
    if options.check:
        if path.read_text(encoding='utf-8') != sql:
            raise ValueError(f'Generated SQL drift: {path.name}')
    else:
        path.write_text(sql, encoding='utf-8', newline='\n')
    if options.jar:
        for name, old, new, pins in evidence(options.jar):
            print(f'{name} | {old} | {new} | {", ".join(pins) or "graph/compatibility path"}')
    if options.candidate:
        print('Candidate JAR SHA-256: '+verify_candidate(options.candidate, options.jar).upper())


if __name__ == '__main__':
    main()
