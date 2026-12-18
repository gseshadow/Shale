"""Generate deliberately non-deployable quota SQL proposals from the PR #2026 source."""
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
        yield name, matches[0]


def change(name, body, source, target):
    integration = '@integration' if name == 'AiReserveQuotaV1' else '@IntegrationId'
    for term, previous, updated in zip(TERMS, source, target):
        expression = re.escape(term.format(integration=integration)) + rf'{previous}\b'
        body, count = re.subn(expression, lambda m: m[0][:-len(str(previous))] + str(updated), body)
        if count != 1:
            raise ValueError(f'{name}: quota predicate did not match exactly once')
    return body


def package_pins(jar):
    if sha_bytes(jar.read_bytes()) != JAR_SHA256:
        raise ValueError('Expected exact deployed PR #2026 application JAR')
    with zipfile.ZipFile(jar) as application:
        (data_jar,) = (n for n in application.namelist() if re.fullmatch(r'BOOT-INF/lib/shale-data-[^/]+\.jar', n))
        with zipfile.ZipFile(io.BytesIO(application.read(data_jar))) as data:
            names = (
                'confinement-v2-modules.properties', 'registry-until-revoked-disconnect-v2-catalog.sql',
                'authorization-until-revoked-disconnect-v2-catalog.sql', 'authorization-dcr-v3-catalog.sql',
                'authorization-remembered-v1-catalog.sql'
            )
            return {name: data.read('ai/'+name).decode('utf-8') for name in names}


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


HEADER = """-- REVIEW ONLY. The deployed PR #2026 JAR rejects changed admission definitions.
-- This block deliberately refuses execution, even when run by a database owner.
THROW 59809,'DAILY_QUOTA_PROPOSAL_REQUIRES_COORDINATED_ATTESTATION_RELEASE',1;
"""
FENCE = """SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 3000;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
IF DB_NAME() COLLATE Latin1_General_100_BIN2<>N'Shale'
 OR LOWER(CONVERT(sysname,SERVERPROPERTY('ServerName'))) NOT IN(N'shale',N'shale.database.windows.net')
 OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5 OR USER_NAME()<>N'dbo'
 OR @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL
 OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59809,'DAILY_QUOTA_TARGET_REFUSED',1;
"""
TRANSACTION = """BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @lock int;
 EXEC @lock=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @lock<0 THROW 59809,'DAILY_QUOTA_CAPABILITY_LOCK_REFUSED',1;
"""
END = """ COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
"""


def render(reverse):
    lines = [HEADER, FENCE, TRANSACTION,
             " DECLARE @reviewed table(Name sysname PRIMARY KEY, BeforeHash binary(32), AfterHash binary(32));"]
    before, after = (NEW, OLD) if reverse else (OLD, NEW)
    pairs = []
    for name, original in bodies():
        changed = change(name, original, OLD, NEW)
        first, second = (changed, original) if reverse else (original, changed)
        pairs.append(f" (N'{name}',0x{definition_hash(first)},0x{definition_hash(second)})")
    lines.append(' INSERT @reviewed VALUES\n'+',\n'.join(pairs)+';')
    lines.append(""" -- Validate the whole set before performing any DDL.
 IF EXISTS(SELECT 1 FROM @reviewed r
 LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+r.Name,N'P')
 WHERE m.definition IS NULL OR HASHBYTES('SHA2_256',m.definition)<>r.BeforeHash
    OR m.execute_as_principal_id IS NOT NULL OR m.uses_ansi_nulls<>1 OR m.uses_quoted_identifier<>1
    OR EXISTS(SELECT 1 FROM sys.crypt_properties cp WHERE cp.major_id=m.object_id))
 THROW 59809,'DAILY_QUOTA_SOURCE_DEFINITION_REFUSED',1;
 DECLARE @name sysname,@body nvarchar(max),@integration nvarchar(20);
 DECLARE modules CURSOR LOCAL FAST_FORWARD FOR SELECT Name FROM @reviewed ORDER BY Name;
 OPEN modules;
 FETCH NEXT FROM modules INTO @name;
 WHILE @@FETCH_STATUS=0
 BEGIN
  SET @body=OBJECT_DEFINITION(OBJECT_ID(N'dbo.'+@name,N'P'));
  SET @integration=CASE WHEN @name=N'AiReserveQuotaV1' THEN N'@integration' ELSE N'@IntegrationId' END;""")
    for term, a, b in zip(TERMS, before, after):
        prefix = "N'"+term.replace('{integration}', "'+@integration+N'")+""
        lines.append(f"  SET @body=REPLACE(@body COLLATE Latin1_General_100_BIN2,{prefix}{a} OR',{prefix}{b} OR');")
    lines.append("""  IF LEFT(@body,17) COLLATE Latin1_General_100_BIN2=N'CREATE PROCEDURE '
   SET @body=STUFF(@body,1,6,N'ALTER');
  EXEC sys.sp_executesql @body;
  FETCH NEXT FROM modules INTO @name;
 END;
 CLOSE modules;
 DEALLOCATE modules;
 IF EXISTS(SELECT 1 FROM @reviewed r
 LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+r.Name,N'P')
 WHERE m.definition IS NULL OR HASHBYTES('SHA2_256',m.definition)<>r.AfterHash)
 THROW 59809,'DAILY_QUOTA_RESULT_DEFINITION_REFUSED',1;""")
    lines.append(END)
    return '\n'.join(lines)


def inspect():
    lines = ['-- Read-only module identity evidence. Returns no definitions, data, or credentials.',
             "SET NOCOUNT ON;",
             "IF DB_NAME() COLLATE Latin1_General_100_BIN2<>N'Shale'",
             " OR LOWER(CONVERT(sysname,SERVERPROPERTY('ServerName'))) NOT IN(N'shale',N'shale.database.windows.net')",
             " OR CONVERT(int,SERVERPROPERTY('EngineEdition'))<>5 OR USER_NAME()<>N'dbo' OR @@TRANCOUNT<>0",
             " OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL",
             " THROW 59809,'DAILY_QUOTA_READ_TARGET_REFUSED',1;",
             "SELECT r.Name, CASE WHEN m.definition IS NULL THEN 'MISSING_OR_HIDDEN'",
             " WHEN HASHBYTES('SHA2_256',m.definition)=r.Expected THEN 'BASELINE' ELSE 'DRIFT' END AS ModuleState",
             'FROM (VALUES']
    lines.append(',\n'.join(f" (N'{name}',0x{definition_hash(body)})" for name, body in bodies()))
    lines.extend([') r(Name,Expected)',
                  "LEFT JOIN sys.sql_modules m ON m.object_id=OBJECT_ID(N'dbo.'+r.Name,N'P')",
                  'ORDER BY r.Name;', ''])
    return '\n'.join(lines)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--check', action='store_true')
    ap.add_argument('--jar', type=pathlib.Path)
    options = ap.parse_args()
    for suffix, sql in [('migration', render(False)), ('rollback', render(True)), ('inspect', inspect())]:
        path = SQL / f'daily-quota-proposal-{suffix}.sql'
        if options.check:
            if path.read_text(encoding='utf-8') != sql:
                raise ValueError(f'Generated SQL drift: {path.name}')
        else:
            path.write_text(sql, encoding='utf-8', newline='\n')
    if options.jar:
        for name, old, new, pins in evidence(options.jar):
            print(f'{name} | {old} | {new} | {", ".join(pins) or "graph/compatibility path"}')


if __name__ == '__main__':
    main()
