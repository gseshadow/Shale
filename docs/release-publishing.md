# Release and publication runbook

## SQL and API dependencies before client publication

A desktop release is not a self-contained database/API deployment. The scripts below build/package,
publish artifacts/manifest and import release content; they do not apply SQL migrations, install auth
modules/fences or deploy the server JAR. Before a separately authorized release, use the
[SQL/API/client dependency matrix](azure-app-service-deployment.md#release-dependencies-and-order--2026-10-21)
and record which prerequisites are already deployed for that exact source. Module SQL precedes its
new API and direct-JDBC desktop callers; compatible fleet/job drain precedes restrictive permissions
or Users RLS. Never infer these steps from a successful app build, release commit or catalog import.
The [current roadmap ledger](architecture/ai-integration-and-mcp.md#25-authentication-permissions-and-delivery-reconciliation--2026-10-21)
distinguishes October 20 retirement acceptance from separate later deployment work.

## Normal release

From an attached Windows Git branch with a configured upstream, a clean index/worktree, Azure CLI access, and the
documented Windows packaging toolchain, run:

```bat
build\scripts\release-and-publish.bat <version> <true|false>
```

For the cross-platform handoff, run `build\scripts\release-all.bat <version> <true|false>` instead. It performs the
same Git preflight before contacting the Mac host and passes the exact preflighted Windows `HEAD` revision to the Mac
builder. This avoids the former mismatch where the Mac host always built `origin/codex/latest` while Windows could
legitimately contain committed local changes ahead of that remote branch.

The enforced order is:

1. check for `release-notes/<version>.json`; when it is absent, create a local deterministic draft from release
   metadata and Git commit subjects, print and open its absolute path in the Windows default application, print the
   exact rerun command, and stop successfully before preflight, build, upload, catalog import, or publication;
2. on the second invocation, allow only that matching reviewed notes file to be untracked or modified, stage only its
   exact path, and commit only it as `Add release notes for <version>`; an already committed or unchanged file creates
   no duplicate commit, while any unrelated tracked, untracked, or staged change fails closed;
3. require an attached branch and configured upstream, require a clean index/worktree, fetch the upstream, and reject
   upstream-ahead or diverged history;
4. before contacting the Mac host, normally push the preflighted `HEAD` to its configured upstream when it is ahead,
   fetch that remote again, and verify that the upstream ref contains the exact source SHA; an already synchronized
   SHA is verified without an unnecessary push, and any push or verification failure stops both platform builds;
5. invoke the Mac build with that verified SHA, then run `release.bat`, which bumps Maven versions, builds artifacts,
   updates the source manifest, and validates
   `release-notes/<version>.json` when present before embedding its plain-text and structured content in that manifest;
6. stage only `pom.xml`, the six module POMs, `build/assets/shale-stable.json`, and matching release notes;
7. create `Release Shale <version>` when those files have staged changes, then perform a normal `git push` to the
   configured upstream (already-committed local-ahead work is included);
8. begin `publish-update.bat` only after the push succeeds.

`release.bat` remains build-only. It neither commits nor pushes. The synchronizer never uses `git add .`/`-A`, never
force-pushes, resets, stashes, rebases, or discards work, and never stages `dist`, credentials, Mac handoff output, or
arbitrary source changes. A clean retry creates no empty duplicate commit.

## Failure and recovery

* A preflight failure happens before release mutation/build. Commit or otherwise resolve every path listed by the
  diagnostic, or manually reconcile upstream-ahead/diverged history, then rerun the normal release command.
* A source push or origin-containment verification failure happens before either platform build. Correct credentials
  or connectivity, or manually reconcile an advanced upstream without force-pushing, then rerun the full release.
* A commit failure preserves generated files and the index. Correct the reported Git problem and inspect
  `git status`; do not rerun publication until the release commit is valid.
* A push failure preserves generated files and any `Release Shale <version>` commit. Fix credentials/connectivity or
  reconcile a newly advanced remote without force-pushing, then run `git push`. After that succeeds, publish with:

  ```bat
  build\scripts\publish-update.bat
  ```

* If publication fails after synchronization was confirmed, GitHub already contains the release metadata. Do not
  rebuild or create another release commit; correct the Azure/publication problem and use the same publish-only
  command above.

The release scripts do not upload or push during automated tests. The Git synchronization tests use temporary local
repositories and bare remotes.

Retention sorts Azure blobs by `properties.lastModified`, retains the newest two per platform, and explicitly protects the version being published. Inventory/deletion failures stop publication. If a feed points to missing packages, reconcile against the approved local hashes and restore only those missing versioned files; do not rerun pruning blindly.

## Preparing and authoring What's New content

Run the normal `release-all.bat <version> <true|false>` command. If the matching notes file is absent,
`prepare_release_notes.py` creates it without overwriting any existing file, opens it asynchronously in the Windows
default application, and intentionally ends that invocation before any release side effect. Review/edit the printed
path, then rerun the exact command printed by the script. The second invocation commits that file automatically; no
manual Git command is required.

The draft uses `build/assets/shale-stable.json` as the existing published-version authority and finds the matching
`Release Shale <version>` commit in Git history. It considers later commit subjects in chronological order, excludes
merge, release, version-bump, and obvious chore-only subjects, classifies fix/bug/correction subjects as `Fixes`,
add/new/introduce/implement subjects as `New`, and conservatively places the remainder in `Improvements`. When the
matching boundary or usable history is unavailable, it uses the available history or a review placeholder rather
than inventing product behavior. Generation is local and deterministic and calls no AI or external API.

The build validates canonical versioning, the optional ISO release date, supported fields/groups, length limits,
nonempty content, and rejection of HTML. A present but invalid or mismatched file fails before the manifest is
copied to `dist`; an absent file is explicitly non-fatal and leaves the established `Release <version>` fallback.
The ordinary manifest carries both the backward-compatible `notes` text and a structured `releaseNotes` object
without coupling content to `mandatory`. During `publish-update.bat`, after immutable installers/ZIPs upload but
before the discoverable manifest uploads, `import_release_catalog.py` posts that object to the dedicated
`/api/control-plane/application-releases/<version>/import` endpoint. Set
`SHALE_RELEASE_CONTROL_PLANE_URL` and a minimum-32-character `SHALE_RELEASE_CONTROL_PLANE_TOKEN` in the operator
environment; configure the server with the same token and optional `SHALE_RELEASE_CONTROL_PLANE_OPERATOR` audit
identity. These values are never committed or printed.

The authenticated desktop What's New experience remains post-update and release-catalog driven. It displays
published catalog summaries/items through the existing per-user acknowledgement flow; release notes are not added
to the pre-update policy dialog because update policy and release content remain separate. Missing `releaseNotes`
skips import and remains non-fatal. Present notes make import mandatory: authorization, validation, conflict, audit,
or database failure stops publication before manifest upload. Identical imports return `UNCHANGED` without duplicate
rows or audit noise. Different historical content returns HTTP 409; an exceptional correction must explicitly send
`allowUpdate=true` with the current base64 `expectedRowVersion`. That RowVer-guarded replacement and its sanitized
audit append commit together. The normal release script never enables correction mode, and operators must not use
ad-hoc SQL instead.

Developer procedure: run `build\scripts\release-all.bat <major>.<minor>.<build> <true|false>`; if it prepares and
opens a draft, review/edit it and rerun the exact same release command. Shale then creates the narrowly scoped notes
commit and continues through the existing clean-tree preflight and synchronization workflow.
The version argument remains the only release-version source of truth and must match both filename and JSON value.

## Windows installer integrity and standard-user release gate

For the installer remediation, use a new version above 1.0.137 and rebuild both desktop ZIP and MSI; do not publish
an existing version again. `build-shale-release.bat` is the build-only entry point and does not deploy/upload.
The [Windows packaging guide](windows-update-packaging.md#standard-user-msi-registration-remediation--2026-10-21)
owns scope, legacy migration, payload, signing settings, and the pending installed acceptance matrix. Legacy MSI
removal requires a separate same-owner administrator step; fresh corrected packages use native HKCU registration.

Signing credentials remain external. Ordinary developer builds remain explicitly unsigned; approved production
builds set `SHALE_WINDOWS_SIGNING_REQUIRED=true` and the documented signtool, timestamp, expected publisher, and
certificate selectors. Final jpackage executable sources are signed before final Light, and the MSI afterward.
Verify final MSI and installed Shale/updater/diagnostic signatures and timestamps; signing alone does not prove
Defender acceptance. Build scripts follow the host's normal PowerShell execution policy.
This installer delta requires desktop distribution and Windows acceptance, no server/API deployment or SQL migration.
No production release, Azure change, or SQL action is authorized by the remediation task itself.


## Optional manifest flag parsing — 2026-11-28

The manifest writer handles both `--mandatory=false` and `--mandatory false` (and the corresponding true forms). Windows batch argument parsing splits equals signs, so explicit boolean forms must be recognized before the legacy bare `--mandatory` switch. The writer selects an available PowerShell 7 host first, otherwise Windows PowerShell, without changing execution policy. Actual temporary-workspace tests cover all six explicit/legacy forms and verify the resulting boolean and update ZIP hash.

### Windows production gate

Follow [Production Windows signing](windows-update-packaging.md#production-windows-signing) for the build-only release-signed.ps1 command, CLI profile and recovery. This supersedes the legacy certificate configuration for production. release-and-publish.bat now requires that Azure workflow. The standalone uploader also requires verified signed packages and a version-matched macOS handoff. Keep unsigned developer builds out of publication.
