# Shale Setup 1.1.140 for Windows

Use the single signed ShaleSetup-1.1.140.exe for review. Do not distribute the inner MSI by itself to 139 users. Its predecessor removes the entire installation tree on uninstall. The stock WiX Util RemoveFolderEx is removed when building the new final MSI. Compiled validation rejects a recursive or wildcard file deletion. UpgradeCode and the per-user component registration stay unchanged.

## Build

Start from a successful signed Windows build of this branch using the established tools, including WiX dark, Windows x64 .NET Framework 4.8 and Azure Artifact Signing. Keep legacy media local, outside Git. In the same trusted build workspace run

```powershell
./build/scripts/release-signed.ps1 -Version 1.1.140 -SetupFromDist $dist -LegacyMsi $archived139Msi -LegacyZip $archived139Zip
```

Use only the reviewed archived 139 files with the digests pinned in setup_inventory.py. The legacy MSI is unsigned. It is read as data for inventory only. No installer runs on the build host. The setup build checks the new MSI signature and timestamp, applies P0 to the MSI and ZIP, generates inventories without writing legacy payloads to disk, scans and signs the wrapper and verifies its embedded MSI against the reviewed hash. The old and new inventories contain names and digests only. The production desktop origin is unchanged. The setup command is separate from publishing.

## Employee flow

Close Shale, run the signed setup as the installing Windows user, wait for completion, and open Shale from Start. No elevation or directory selection is required. The launcher verifies its own Authenticode trust and publisher, MSI publisher and exact digest, checks registration and the old removal target, then protects data under %LOCALAPPDATA%\ShaleSetupRecovery. It supports the standard per-user Shale location and the reviewed 139 installation, including a 139 MSI registration left after an overlay. Unknown versions, custom paths, other owners, reparse points, hard links, alternate streams and inaccessible content can stop the operation. Do not elevate to work around a stop.

The protection step moves each original tree on the same volume without recursively deleting directories. It compares relative-path and content fingerprints before and after moving and on retry. The old uninstaller therefore cannot remove the protected tree. The signed MSI runs in the same user context. Before restoration, setup checks package registration and expected hashes for the desktop launcher, desktop JAR, launcher configuration, updater and updater JAR.

Only exact recognized package content or a byte-verified copy is deleted from staging. Eligible UTF-8 text files, supported draft/search paths and the Windows-protected remembered state can return to their original locations. Files with uncertain content, unsafe names, non-text formats, application configuration and conflicting destinations remain outside the application in a protected recovery directory. Being retained is not the same as being restored. Never run files from recovery. Machine preferences are outside both trees. This launcher is not an updater, a credential scanner for arbitrary personal documents or a mechanism for retiring service credentials.

## Failure recovery

Keep the same installer and retry as the same Windows user with Shale closed. Preserve the entire recovery area, including pending, until recovery has been verified. If a fingerprint differs, ownership is uncertain or an incomplete Windows Installer transaction left inconsistent registration, stop and refer to IT. Never replace the new tree with a copy of the old executable tree. A recovery folder can contain sensitive legacy program files while a transaction is pending. Restrict access and do not upload it. Inspect user-data conflicts separately. An old database writer must not be reconnected to a converted database.

## Review evidence

- Base eea70001 includes #2063. Signed MSI source e064f9d3, setup revision 5fd3b68c. Existing signing identity and timestamp checks passed for both artifacts. The embedded MSI matched the standalone MSI byte for byte.
- ShaleSetup-1.1.140.exe SHA-256 `28025FE66217B45281B3D8E69445B00FDEA0095C60272B98D92BCD6972CFB9D6`.
- Shale-1.1.140.msi SHA-256 `7F60C9293027C5A407BACD76981298848FD68ED234F11175266038D5911C7D5C`.
- Local regression results were 109 Windows packaging tests, 18 P0 tests and 28 Java registration, update, API-origin and residue tests. The separate SetupTests entry point exercised the restore allowlist and synthetic rejection cases. No test mode is exposed by the shipping launcher.
- Network-disabled Windows Sandbox guests used fresh standard accounts and the actual archived 139 MSI. The ZIP-upgraded fixture used the old installed updater's extract, backup and apply methods after verifying the previous signed ZIP digest. The fixed public manifest was not used. Root, app and nested files and an outside control were compared to an independent byte reference.
- Final ZIP-overlay rehearsal refused a hard-linked fixture. After interruption at the recovery move, retry succeeded, restored the unrelated files including the backup test file, preserved the update preference and synthetic DPAPI bytes, and replaced the embedded updater. No 139 application JARs, SQL Server JDBC or HikariCP remained in the inspected trees. Four synthetic unsafe files were withheld. Five nonmatching JARs held outside the application were independently matched to the earlier 140 ZIP. The application window opened. Subsequent MSI uninstall preserved the unrelated files. After isolating those leftovers to simulate an empty workstation, clean setup and native launch succeeded.
- A separate loopback JavaFX rehearsal with rebuilt release JARs, isolated ShaleDev, no java.sql module and only the local API permitted rendered My Shale in 3.062 seconds. Cases, Contacts, Organizations, Calendar, Team, return and logout worked with zero blocked connections. This was separate from native disconnected launch. Synthetic DPAPI bytes matched before launching the application. The synthetic state changed after application startup and is not evidence of actual remembered login across an upgrade. Managed policy and endpoint protection behavior remain unverified. Guest Defender was inactive. No production runtime was contacted.
- Final direct 139 rehearsal rejected a modified executable and left the old installation intact. The test stopped setup after the atomic staging move, created an ordinary file at the now-vacant installation path and reran setup. Windows Installer ran and the launcher reported failure. The independent staged file comparison passed. After removing only the synthetic conflicting file, the same signed setup succeeded with exit zero. All four comparisons, the disabled update preference and synthetic DPAPI bytes matched. The new desktop and updater were present. The two synthetic unsafe files were retained in recovery only, with zero targeted legacy library matches.

A conflict can require support to resolve. These tests do not establish automatic recovery for every possible filesystem or Windows Installer state. This is a review candidate only. No employee changes, deployment or distribution were performed.
