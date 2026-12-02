"""Generate the additive tenant Settings installation and its read-only catalog verifier."""
import argparse
import hashlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BUILD = ROOT / "build/sql-confinement"
SQL = ROOT / "docs/sql/ai-integration"
RESOURCE = ROOT / "shale-data/src/main/resources/ai/tenant-policy-settings-v1-verify.sql"

parser = argparse.ArgumentParser()
parser.add_argument("--check", action="store_true")
checking = parser.parse_args().check
foundation = (SQL / "phase3b1.sql").read_text()
setter = foundation.split("CREATE PROCEDURE dbo.AiSetTenantPolicyV1\n", 1)[1].split("\nEND;');", 1)[0]
getter = foundation.split("CREATE PROCEDURE dbo.AiGetTenantPolicyV1\n", 1)[1].split("\nEND;');", 1)[0]

# The existing procedures own their transactions (AiLockV1 requires @@TRANCOUNT=1).
# Derive the same versioned write, mandatory audit and projection in the WEB-gated transaction.
write = setter[setter.index(" SELECT @id=Id"):setter.index(" IF @Enabled=0 BEGIN")]
audit = setter[setter.index(" INSERT dbo.EntityActionAuditLog"):setter.index(" SELECT Enabled,RowVer")]
readback = getter[getter.index(" SELECT COALESCE"):getter.index(" COMMIT TRANSACTION;")]
module = (BUILD / "tenant-policy-settings-v1-template.sql").read_text().strip()
for placeholder, source, indentation in (("ENABLE_AND_AUDIT", write + audit, "  "), ("READBACK", readback, " ")):
    assert module.count("{{" + placeholder + "}}") == 1
    module = module.replace("{{" + placeholder + "}}", "\n".join(
        indentation + line.replace("''", "'") for line in source.rstrip().splitlines()
    ))
pins = [
    hashlib.sha256(module.replace("\n", eol).encode("utf-16le")).hexdigest()
    for eol in ("\n", "\r\n")
]
verification = (BUILD / "tenant-policy-settings-v1-verify.sql").read_text().replace(
    "{{MODULE_HASHES}}", ",".join("0x" + pin for pin in pins)
)
installation = """SET NOCOUNT ON; SET XACT_ABORT ON; SET ANSI_NULLS ON; SET QUOTED_IDENTIFIER ON;
IF @@TRANCOUNT<>0 THROW 59832,'Fresh owner installation lease required.',1;
BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @SettingsLockResult int;
 EXEC @SettingsLockResult=sys.sp_getapplock @Resource=N'AiSchemaV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @SettingsLockResult<0 THROW 59832,'Settings schema lock unavailable.',1;
 EXEC @SettingsLockResult=sys.sp_getapplock @Resource=N'AiCapabilityV1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=3000;
 IF @SettingsLockResult<0 THROW 59832,'Settings capability lock unavailable.',1;
 IF OBJECT_ID(N'dbo.AiPersistentCompatibilityV1',N'P') IS NULL
  THROW 59832,'The verified until-revoked installation is required.',1;
 IF EXISTS(SELECT 1 FROM dbo.AiProductCapability WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiCimdProofControlV1 WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiCimdOAuthControlV1 WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiExternalControlV2 WHERE Enabled<>0)
  OR EXISTS(SELECT 1 FROM dbo.AiDcrControlV3 WHERE Enabled<>0)
  THROW 59832,'Global AI controls must remain OFF during installation.',1;
 EXEC sys.sp_executesql N'""" + module.replace("'", "''") + """';
 CREATE ROLE AiTenantPolicySettingsRoleV1 AUTHORIZATION dbo;
 GRANT EXECUTE ON dbo.AiTenantPolicySettingsV1 TO AiTenantPolicySettingsRoleV1;

""" + verification + """
 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;
"""

for path, content in (
    (BUILD / "tenant-policy-settings-v1.sql", module + "\n"),
    (RESOURCE, verification),
    (SQL / "tenant-policy-settings-v1.sql", installation),
):
    if checking:
        if path.read_text() != content:
            raise SystemExit(f"Stale tenant policy Settings artifact: {path}")
    else:
        path.write_text(content)
