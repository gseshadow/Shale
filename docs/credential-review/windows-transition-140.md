# Windows 1.1.140 upgrade validation

## Decision

Prefer an in-place upgrade using the signed per-user MSI. Plan for employees or IT to close all running copies and run it in the same user profile that owns 1.1.139. Validate the publisher and release digest first. Do not advertise the mandatory ZIP as a complete removal of legacy database dependencies.

## Why the preliminary MSI stopped

The embedded Temurin 21.0.8+9 Windows x64 jaas.dll was identical to the Eclipse Foundation Authenticode-validated JDK binary and the lib/jaas.dll member of jdk.security.auth.jmod. The SHA-256 was `0d1b1c3accc44a37aed23c2e7cab4fdf9a1b5c1d69cb04d08f2c3dc280521ac1`. The credential expression matched a token label followed by a printf pointer placeholder at zero-based offset 10626. The guard masks exactly ten bytes only for that name, length and digest, then continues inspection. Tests reject a one-byte edit outside the match, renamed identical bytes, appended synthetic credentials and a synthetic same-name file.

The default jpackage MSI image also included extra runtime modules with a separate binary detection. Windows MSI construction now requests the same explicit JavaFX and JDK module set as the reviewed Windows app image. No module image exemption, MSI bypass or broad DLL exclusion was added. The MSI and ZIP still require full inspection. Requalify any JDK change rather than carrying forward a digest for different bytes.

## ZIP behavior and recovery boundary

The installed 139 updater re-fetches its fixed public HTTPS manifest after the employee accepts the prompt. It overlays the installation, makes a sibling Shale-backup and excludes app/updater from both copy operations. Retain a separately verified recovery installer under restricted operator control before proceeding. Assume that the local updater backup alone cannot recover the old application after successful login.

Cleanup runs asynchronously after authenticated workspace initialization. It requires the packaged Windows 140 desktop JAR in Shale/app, matching production version metadata, the launcher and a classpath referencing the new desktop without wildcards or known old names. It only considers seven exact 139 paths and release hashes under the app directory of the active and backup roots. These are the old desktop JAR containing application.properties, the desktop copies of core, UI, data and updater, HikariCP and SQL Server JDBC. No directory tree deletion, preference reset or remembered-session migration occurs. Unknown content, custom locations, locked files and redirected paths can require manual review. Verify both locations independently. Do not infer success merely from a working UI.

The original updater's own app/updater/app/shale-updater-1.1.139.jar contains legacy Shale database interfaces. The release guard independently rejected that retained JAR for database linkage. Deleting it would disable the updater. Use the MSI to replace the updater. A workstation previously updated by ZIP can still have backup residue and stale MSI registration. Verify that workstation separately. Neither path sanitizes unrelated caches, historical installation media or other profiles.

Rollback before successful validation must use the normal recovery controls and restricted known-good media. A cleaned backup lacks files required to run 139. Restoring old application files never authorizes reconnecting legacy writers to a revision-2 database.

## Laboratory boundary

Only disposable local databases and synthetic identities were used for authentication. The archived 139 MSI was unsigned and confined to a network-disabled Windows Sandbox. Its installed desktop JAR and updater hashes were checked against the archived release ZIP. The released application contains legacy configuration and its normal production login was never invoked. Guest endpoint protection was inactive. Managed policy, browser download warnings and installed remembered-session continuity remain unverified.

Local tests passed 18 credential-guard cases, 108 Windows packaging cases and 15 focused Java cases. A separate JavaFX probe used the release JARs with only the loopback API permitted and java.sql unavailable. Login rendered My Shale in 3.107 seconds. Cases, Contacts, Organizations, Calendar, Team, return and logout succeeded with zero blocked connections. The authenticated callback removed the genuine HikariCP and SQL Server JDBC fixtures in both roots while leaving both unrelated sentinels. This is separate from the disconnected guest checks.

## Signed candidate evidence

Build commit 9c98c772 against 0a25a477. The existing signing script completed with status zero including P0, hash, Authenticode and RFC 3161 checks. The ZIP contains signed executables. It is not itself an Authenticode executable.

| Output | SHA-256 |
| --- | --- |
| Shale-1.1.140.msi | `8CB1103CA59E6AB775E3A853F5F043297C344244BECA0A2A9730840B0BB9BFD9` |
| ShaleApp-1.1.140.zip | `04D5DB366E4AC1ED1061ABD2722E70C8427EF35317780B0560D71994C81F7D05` |
| Desktop JAR | `B31E1E95E90E648C1FB81C892BF8BA0B338F5D3981016D0ECF9C5262D9E0C1EE` |

The first iteration of the signed MSI was also used for an offline recovery exercise. Uninstalling 140 and reinstalling the archived 139 MSI as the standard user returned zero, restored the reference 139 desktop JAR hash and retained the update preference. No old-client login against converted data was attempted. The generated WiX bundle includes an uninstall RemoveFolderEx action. A synthetic unowned file under Shale/app did not survive the MSI transition. Inventory and protect employee-owned files outside the installation directory before MSI servicing. Treat customized installations as assisted exceptions. Do not copy old application binaries or configuration back into the new tree.

### Standard-user ZIP rehearsal

The actual installed 139 JavaFX controls displayed Update now and Exit application from a guest loopback manifest. Robot clicked Update now. The original executable attempted its fixed URL and could not resolve it with guest networking disabled. The release download service independently transferred the final ZIP over loopback and rejected an incorrect digest. After checking the digest again, the guest harness invoked the original installed extraction, backup, overlay and Windows restart methods. A native Shale window opened and the 140 desktop JAR matched the release. This was a split test, not a continuous native update.

The guest invoked the installed cleanup entry point twice separately from login. An initial probe that included obsolete JARs on its own classpath held two libraries open. The final probe used the 140 desktop and core only. Both roots went from seven legacy targets and one embedded application.properties resource each to zero. Both synthetic unrelated files and the disabled automatic update preference survived. The excluded embedded updater remained 139. The known resource check inspected entry names only. It does not certify an arbitrary preexisting workstation as credential-free.

### Standard-user final MSI rehearsal

Fresh 139 installation and in-place 140 upgrade both returned MSI exit 0 without elevation using /qn /norestart. Before any Java cleanup, the seven old targets and embedded application.properties count were zero, no backup was created, and the embedded updater was 140. Desktop JAR, updater JAR and launcher configuration matched the new build. The disabled automatic-update preference survived byte for byte. The unrelated app-directory sentinel was absent again. A manual launch opened a native window. MSI auto-launch was not assumed.

Use the signed MSI as the preferred distribution for standard installations after the file preflight. Hold customized installations until user-owned files are protected. For prior ZIP installations verify backups, installed updater, current version and active payload individually. A ZIP-only deployment cannot pass full on-disk database-linkage retirement with this installed updater. End-to-end fixed-origin acceptance, managed endpoint policy and remembered login across a real upgrade remain separate gates. No package was published.
