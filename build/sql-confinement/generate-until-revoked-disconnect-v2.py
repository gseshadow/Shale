"""Build the explicit disconnect V2 upgrade without rewriting the installed V1 receipts."""
import argparse
import hashlib
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BUILD = ROOT / 'build/sql-confinement'
SQL = ROOT / 'docs/sql/ai-integration'
RES = ROOT / 'shale-data/src/main/resources/ai'
PROCEDURES = ('AiPersistentRememberedRevokeRootV1', 'AiPersistentRememberedListConnectionsV1')
COMPAT = "N'AiPersistentCompatibilityV1'"


def digest(text):
    return hashlib.sha256(text.encode('utf-16le')).hexdigest()


def literal(text):
    return "N'" + text.replace("'", "''") + "'"


def packed(name, text):
    return f" DECLARE @{name} nvarchar(max)=CONVERT(nvarchar(max),0x{text.encode('utf-16le').hex()});\n"


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f'Expected precisely one match for {old}')
    return text.replace(old, new)


def procedure(path, name, verb):
    text = path.read_text(encoding='utf-8')
    pattern = rf'(?m)^{verb} PROCEDURE dbo\.{name}\b.*?(?=^GO\s*$)'
    match = re.search(pattern, text, flags=re.DOTALL)
    if not match:
        raise ValueError(f'Missing reviewed procedure {name}')
    return match.group().strip()


def versioned_verifier(original, pins, source):
    declarations = f"""DECLARE @DisconnectV2 bit=CASE WHEN EXISTS(
 SELECT 1 FROM sys.extended_properties WHERE class=1 AND minor_id=0
 AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1')
 AND name IN(N'PersistentV1.DisconnectV2Source',N'PersistentV1.DisconnectV2Catalog')) THEN 1 ELSE 0 END;
IF @DisconnectV2=1 AND NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=1 AND minor_id=0
 AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1') AND name=N'PersistentV1.DisconnectV2Source'
 AND CONVERT(binary(32),value)=0x{source}) THROW 59800,'Disconnect V2 source drift.',1;
"""
    verifier = replace_once(original, 'SET NOCOUNT ON;\n', 'SET NOCOUNT ON;\n'+declarations)
    for name, old, new in pins:
        verifier = replace_once(verifier, f"HASHBYTES('SHA2_256',m.definition)=0x{old}) OR EXISTS",
                                "HASHBYTES('SHA2_256',CASE WHEN @DisconnectV2=1 AND "
                                "LEFT(m.definition,17) COLLATE Latin1_General_100_BIN2=N'CREATE PROCEDURE ' "
                                "THEN STUFF(m.definition,1,6,N'ALTER') ELSE m.definition END)"
                                f"=CASE @DisconnectV2 WHEN 1 THEN 0x{new} ELSE 0x{old} END) OR EXISTS")
    return replace_once(verifier, "name=N'PersistentV1.Catalog';",
                        "name=CASE @DisconnectV2 WHEN 1 THEN N'PersistentV1.DisconnectV2Catalog' ELSE N'PersistentV1.Catalog' END;")


def output(path, text, check):
    if check:
        if not path.exists() or path.read_text(encoding='utf-8') != text:
            raise SystemExit(f'Stale disconnect V2 artifact: {path}')
    else:
        path.write_text(text, encoding='utf-8', newline='\n')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--check', action='store_true')
    check = parser.parse_args().check
    manifest = json.loads((BUILD/'until-revoked-v1-manifest.json').read_text(encoding='utf-8'))
    bodies = [procedure(BUILD/'until-revoked-disconnect-v2-source.sql', name, 'ALTER') for name in PROCEDURES]
    pins = [(name, manifest['Modules'][name], digest(body)) for name, body in zip(PROCEDURES, bodies)]
    source = digest('\n'.join(bodies))
    old = (RES/'registry-until-revoked-v1-catalog.sql').read_text(encoding='utf-8')
    predecessor = (RES/'registry-remembered-v1-catalog.sql').read_text(encoding='utf-8')
    verify = versioned_verifier(old, pins, source)
    for name in ('registry', 'authorization'):
        original = (RES/f'{name}-until-revoked-v1-catalog.sql').read_text(encoding='utf-8')
        output(RES/f'{name}-until-revoked-disconnect-v2-catalog.sql',
               versioned_verifier(original, pins, source), check)

    objects = old[old.index('DECLARE @PersistentObjects table'):old.index('IF EXISTS(SELECT 1 FROM sys.objects')]
    graph = old[old.index('DECLARE @PersistentGraph'):old.index('DECLARE @PersistentSeal')]
    snapshot = objects + graph + "SET @Seal=HASHBYTES('SHA2_256',@PersistentGraph);"
    controls = ('AiProductCapability', 'AiCimdProofControlV1', 'AiCimdOAuthControlV1',
                'AiExternalControlV2', 'AiDcrControlV3')
    off = '\n OR '.join(f'NOT EXISTS(SELECT 1 FROM dbo.{name} WITH(UPDLOCK,HOLDLOCK) WHERE Id=1 AND Enabled=0)'
                       for name in controls)
    mutation_gate = """SET NOCOUNT ON;SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;
IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0 OR USER_NAME()<>N'dbo'
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59800,'Fresh owner upgrade lease required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @Lock int;
 EXEC @Lock=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @Lock<0 THROW 59800,'Schema lock unavailable.',1;
 EXEC @Lock=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @Lock<0 THROW 59800,'Capability lock unavailable.',1;
 IF """ + off + """ THROW 59800,'All five serving controls must be OFF.',1;
""" + packed('PredecessorVerifier', predecessor) + packed('OriginalVerifier', old) + packed('UpdatedVerifier', verify) + """
 EXEC sys.sp_executesql @PredecessorVerifier;
"""
    rollback_boundary = "END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;\n"
    upgrade = "-- Explicit reviewed upgrade. Run during a separate approved maintenance window.\n" + mutation_gate + """ IF EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=1 AND minor_id=0
  AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1')
  AND name IN(N'PersistentV1.DisconnectV2Source',N'PersistentV1.DisconnectV2Catalog'))
 BEGIN
  EXEC sys.sp_executesql @UpdatedVerifier;
  COMMIT;RETURN;
 END;
 EXEC sys.sp_executesql @OriginalVerifier;
"""
    # Preserve exact line endings through SQL clients that normalize source-file newlines.
    for index, body in enumerate(bodies, 1):
        upgrade += packed(f'ReviewedModule{index}', body)
        upgrade += f' EXEC sys.sp_executesql @ReviewedModule{index};\n'
    upgrade += f""" DECLARE @Seal binary(32);
 EXEC sys.sp_executesql {literal(snapshot)},N'@Seal binary(32) OUTPUT',@Seal OUTPUT;
 IF @Seal IS NULL THROW 59800,'Disconnect V2 catalog identity unavailable.',1;
 EXEC sys.sp_addextendedproperty @name=N'PersistentV1.DisconnectV2Source',@value=0x{source},
  @level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'PROCEDURE',@level1name={COMPAT};
 EXEC sys.sp_addextendedproperty @name=N'PersistentV1.DisconnectV2Catalog',@value=@Seal,
  @level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'PROCEDURE',@level1name={COMPAT};
 EXEC sys.sp_executesql @UpdatedVerifier;
 COMMIT;
""" + rollback_boundary
    output(SQL/'until-revoked-disconnect-v2.sql', upgrade, check)
    rollback = "-- Explicit reviewed rollback. Restore only the exact V1 procedure definitions and their existing seal.\n" + mutation_gate + """
 IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=1 AND minor_id=0
  AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1')
  AND name IN(N'PersistentV1.DisconnectV2Source',N'PersistentV1.DisconnectV2Catalog'))
 BEGIN
  EXEC sys.sp_executesql @OriginalVerifier;
  COMMIT;RETURN;
 END;
 EXEC sys.sp_executesql @UpdatedVerifier;
"""
    for index, (name, old_hash, _) in enumerate(pins, 1):
        original_body = procedure(BUILD/'until-revoked-v1-runtime.sql', name, 'CREATE')
        if digest(original_body) != old_hash:
            raise ValueError(f'Original procedure differs from sealed V1 manifest: {name}')
        # ALTER retains the object and ACL. SQL Server must canonicalize the prefix to
        # CREATE and reproduce the whole original graph before the transaction can commit.
        rollback += packed(f'OriginalModule{index}', 'ALTER' + original_body[6:])
        rollback += f' EXEC sys.sp_executesql @OriginalModule{index};\n'
    for prop in ('DisconnectV2Source', 'DisconnectV2Catalog'):
        rollback += f""" EXEC sys.sp_dropextendedproperty @name=N'PersistentV1.{prop}',
  @level0type=N'SCHEMA',@level0name=N'dbo',@level1type=N'PROCEDURE',@level1name={COMPAT};
"""
    rollback += " EXEC sys.sp_executesql @OriginalVerifier;\n COMMIT;\n" + rollback_boundary
    output(SQL/'until-revoked-disconnect-v2-restore-v1.sql', rollback, check)
    inspect = """-- Read-only comparison against the original and updated installed catalogs.
SET NOCOUNT ON;SET XACT_ABORT ON;
IF @@TRANCOUNT<>0 OR (@@OPTIONS & 2)<>0
 OR SESSION_CONTEXT(N'ShaleClientId') IS NOT NULL OR SESSION_CONTEXT(N'PrincipalUserId') IS NOT NULL
 THROW 59800,'Fresh catalog verification lease required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @Lock int;
 EXEC @Lock=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=3000;
 IF @Lock<0 THROW 59800,'Schema lock unavailable.',1;
 EXEC @Lock=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=3000;
 IF @Lock<0 THROW 59800,'Capability lock unavailable.',1;
""" + packed('PredecessorVerifier', predecessor) + packed('VersionVerifier', verify) + """
 EXEC sys.sp_executesql @PredecessorVerifier;
 EXEC sys.sp_executesql @VersionVerifier;
 DECLARE @Variant varchar(2)=CASE WHEN EXISTS(SELECT 1 FROM sys.extended_properties
  WHERE class=1 AND minor_id=0 AND major_id=OBJECT_ID(N'dbo.AiPersistentCompatibilityV1')
  AND name=N'PersistentV1.DisconnectV2Source') THEN 'V2' ELSE 'V1' END;
 COMMIT;
 SELECT @Variant AS DisconnectCatalogVersion;
END TRY BEGIN CATCH IF XACT_STATE()<>0 ROLLBACK;THROW;END CATCH;
"""
    output(SQL/'until-revoked-disconnect-catalog-check.sql', inspect, check)


if __name__ == '__main__':
    main()
