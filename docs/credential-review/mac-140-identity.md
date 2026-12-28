# macOS 1.1.140 workstation prerequisite and acceptance

Base 402545ce. Review builds only. Hold employee distribution pending Apple trust checks.

## Workstation identity

The 1.1.139 MainApp passed MachineIdentityProvider.resolvePlatformDefault() to SceneRouter. The store attempted directory creation and an exclusive writable machine-id.lock before even reading an existing UUID. The Mac release shipped a drag-copy app with no corresponding installer provisioning. Never infer that every existing Mac has an ID. In 1.1.140, an unavailable machine ID prevents API application-instance registration after login.

On the Mac run `bash build/scripts/build-mac-identity.sh` to build the separate, unsigned, no-payload ShaleIdentity-1.1.140.pkg. It contains only the postinstall script. Sign and notarize before distribution. Install once with administrator authorization or approved management tooling on the startup disk before first launch. A DMG drag copy by itself cannot provision a missing machine identity. This is a workstation prerequisite, independent of app replacement. Avoid running Shale during installation.

The script creates /Library/Application Support/Shale with mode 0755 and a random UUID v4 in machine-id with mode 0644 on a clean system. It publishes with a same-filesystem hard link so a competing file cannot be overwritten. Existing canonical UUIDs, including legacy newline variants, remain byte-for-byte intact. No chmod of legacy files. Confirm the target account can read its legacy ID. Stop on inaccessible paths, invalid existing data or unsafe links and resolve ownership or restore the original from a trusted backup. Do not delete IDs to troubleshoot. Previously writable directories are not hardened by this package. Leave the identity intact on rollback. Confirm the legacy writable lock ACL before reverting to 1.1.139.

The Mac client reads canonical shared IDs without a writable lock. Writable legacy initialization and corruption recovery retain their serialized store path. No profile, hardware identifier, transient fallback or new server authorization. A UUID is a workstation identifier, never proof of authentication. No changes to API, database, Windows installation, preferences, Keychain storage or updater.

## Release inspection

The P0 patch handles two exact Liberica 21.0.10+10 Intel jpackage libjli images. Both were independently reproduced byte-for-byte from the Apple-anchored JDK (team 8LBATW8FZA). ZIP parser constants triggered the ZIP heuristic. Only the matching bundle paths, sizes and SHA-256 digests change that classification. Binary inspection still applies. Changes to native signatures can require another provenance review. The exact Apple HTTPS plist declaration is accepted with internal subsets and external resolution still prohibited. The initial verification rejected six altered or contaminated native samples.

Use the release ZIP and a clean hdiutil UDZO source folder containing the validated Shale.app and Applications symlink. Scan app, ZIP and mounted DMG with credential_guard.py release. Review the identity package separately by expanding it and comparing the single postinstall script against source. P0 does not validate PKG archives.

## Interactive gate

Use a separate disposable Mac or snapshot with a standard console login and unlocked disposable login Keychain. A separate user on a shared host alone does not isolate /Library. Keep network egress blocked except for the isolated ShaleDev API. Never run a production-pointing candidate online. Use the same release sources with isolated endpoint configuration for functional acceptance.

1. Test a clean machine with the prerequisite and a second snapshot with the original 1.1.139 installation. Record only whether the machine ID exists, persists and compares equal across launch, restart, user change and upgrade. Verify registration, heartbeat and shutdown server-side.
2. Set synthetic theme and window preferences and a harmless adjacent marker. Use whole-bundle replacement. Keep per-user Application Support and Keychain intact. Verify preference values and marker after upgrade. Prior ZIP rehearsal left database libraries in Shale.app-backup. Account for backups and old downloads during retirement.
3. Enroll synthetic remembered login using the native Keychain. Quit and relaunch, verify automatic login, two renewals, offline expiration and recovery. Log out, confirm removal by presence only and verify restart requires login. Never print stored values.
4. Verify dashboard, case navigation and no desktop database connection attempts. Repeat Gatekeeper and scanner checks on the final signed artifacts.

## Apple operator preparation

The account holder supplies the enrolled legal team and Team ID. Install Developer ID Application and Developer ID Installer identities with their matching private keys in a dedicated release keychain on an approved Mac. Use a supported Xcode toolchain with notarytool and stapler. Provision a notarytool profile locally using Apple Account, Team ID and an app-specific password or a team App Store Connect API key with issuer and key IDs. Share only team, identity names and profile label. Do not attach keys or passwords.

Sign nested code inside out, then the app with hardened runtime and secure timestamps. Review minimal JVM entitlements. Use Developer ID Installer for the PKG and Developer ID Application for the DMG. Notarize, check acceptance, staple supported artifacts, recreate the ZIP from the stapled app, and verify signatures, tickets, Gatekeeper, hashes and P0 again. No Apple submission during this review.

[Apple certificates](https://developer.apple.com/help/account/certificates/create-developer-id-certificates/) · [Notarization](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution/)

## Verification on the review branch

- Mac Intel 12.7.6, Liberica 21.0.10+10. The release build passed version preflight, produced app and ZIP and generated matching metadata. P0 cleared the app, ZIP, metadata and a separately mounted review DMG. The wrapper's final log tail failed because Maven clean removed the root target log. Rechecked metadata separately.
- 52 focused Java tests passed on both Mac and Windows. The unreadable protected-store test now asserts the existing platform distinction. A locked Mac Keychain preserves the entry, Windows clears unreadable state, and neither sends HTTP. These are synthetic store tests.
- Three native installer script tests passed using a temporary root and simulated installer UID. Expanded PKG contained the matching executable script. See the subsequent system verification below.
- Windows ran all 20 P0 tests successfully. On the Mac with PyYAML 6.0.2, 16 passed, two skipped and two errored (no Windows WiX candle, Python 3.8 missing tomllib). Use Python 3.11+ with PyYAML and the Windows WiX runner for full coverage.

## System installer preflight

Before execution, the Mac and review copies of `ShaleIdentity-1.1.140.pkg` both matched SHA-256 `6087c9d1ce2ed91dddec1b52fd8ffcc0092e162cfe9995bd848bb0b7dc0a31f3`. The expanded package contained only PackageInfo and the executable Scripts/postinstall (Git blob `d66e16eec00f4610cfce521b5be6ee2123a6a5af`, identical to the reviewed script). Metadata specified com.shale.desktop.identity version 1.1.140, root authorization and the startup volume. No app payload or additional hooks. On the dedicated host the parent Application Support directory was root:admin 0755. Both Shale and machine-id were absent. Noninteractive sudo required local administrator authentication.

## Dedicated Mac GUI acceptance at 760dc488

The owner subsequently authorized the existing development console account and a single synthetic Keychain account. Testing used a private application home and the candidate's embedded JDK, release JARs, MainApp and JavaFX controls. A user-session test launcher supplied the loopback development origin and a synthetic machine identity from the real Mac file store rooted in a private test volume. A network guard permitted only the isolated API tunnel and blocked access to the workstation identity path. The installed production launcher and its public endpoint were never used. The actual Mac workstation ID was absent before testing. No system provisioning or Keychain reset.

- Confirmed absence of the dedicated account before testing. Checked Stay logged in and signed in interactively. Native enrollment succeeded and the item was present after normal shutdown. A new JVM restored the login without password input. My Shale rendered in 4.88 seconds initially and 1.89 seconds after restart on this fixture. The same test volume ID persisted.
- Navigated My Shale, Cases, Contacts, Organizations, Calendar and Team. Disconnecting the reverse forward made the API unreachable and the UI showed “Workspace unavailable. Reconnecting...”. Restoring the forward restored My Shale without password input.
- Used the SHA-256 matched Mac 1.1.139 release archive and its original updater classes in a private copy. Executed extraction, backup and bundle replacement without manifest access. Compared the active bundle against the reviewed app and validated the ad hoc signature. No SQL Server JDBC, HikariCP or shale-data JAR remained active. An internal synthetic marker moved to the backup along with the three legacy libraries. External preference and support markers survived. Removed the lab backups. Do not rely on the ZIP updater for credential retirement.
- The GUI restored through the native Keychain in a separate process, renewed twice with a four-minute test bearer, recovered from an actual tunnel interruption, and returned to Login after explicit logout. The synthetic account was absent afterward (security find-generic-password status 44). No interactive approval was required. The network interruption was shorter than token expiry.
- A clean DMG copy started with the same private workstation state. Used Settings to change Light to Dark on the synthetic account and verified the appearance.theme value in ShaleDev. Repeated the actual legacy updater replacement and launched the resulting client. My Shale opened in Dark. Application Support and Preferences markers and the original private UUID were unchanged. The preference was seeded through 1.1.140 Settings, not a live 1.1.139 login.
- All tested JavaFX runs reported zero disallowed socket attempts and SQL Server driver absence. No native launcher or packet capture claim. This initial run used a private identity before system provisioning. Apple signing, notarization and Gatekeeper remain open. No production manifest handoff, automatic relaunch or live legacy authentication was attempted.
- After logout, a fresh process remained on Login without a credential. The Keychain lookup again returned item not found. Removed the test-only theme row to restore the synthetic fixture, stopped the API and tunnel, and unloaded the five temporary GUI jobs.

## System provisioning and startup verified on the dedicated Mac

The operator ran the hash-checked prerequisite twice and reported PASS on the between-installation file comparison. The Mac installer log independently confirmed two postinstall executions and two Installed events for ShaleIdentity-1.1.140. The no-payload package had no pkgutil receipt on this host. Use the installer log and actual file validation for detection.

- The previously absent /Library/Application Support/Shale directory was root:admin 0755. Its regular machine-id file was root:admin 0644, canonical UUID v4 plus LF (37 bytes). Neither was a symbolic link. The non-elevated console process had read access and no write access. No writable lock was needed.
- Two fresh JVMs ran the clean DMG copy's embedded runtime, release JARs and JavaFX MainApp through the loopback-only acceptance harness. Both resolved the real platform default with no identity injection. Each in-memory ID matched the system file. Its SHA-256 stayed unchanged across both launches. No UUID or digest was recorded.
- Both synthetic logins reached My Shale (6.517 s and 2.576 s), navigated to Cases and back, and returned to Login on logout. ShaleDev recorded two application instances, one distinct machine ID and two ended instances. Both harnesses counted zero disallowed connections. The short runs did not test a timed heartbeat.
- Unloaded both GUI jobs and stopped the tunnel and isolated API. The test Keychain account remained absent. The installed system identity remains in place. This verifies the development Mac, not a signed Finder launch or Gatekeeper acceptance.
