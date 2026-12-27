# Codex Repository Bootstrap

## Permanent requirement for persistent application data

Every new feature involving persistent application data must address all three layers. Reuse existing implementations wherever possible and document the contract and verification for each layer in the change.

1. **Database.** Define storage, queries, transactions, concurrency and data integrity. Preserve tenant policies and enforce constraints at the storage boundary.
2. **API.** Authenticate requests, derive actor and tenant from the authenticated context, enforce authorization, tenant isolation, validation and business rules server-side, and audit sensitive reads and meaningful changes. Preserve required API compatibility.
3. **Client.** Desktop, web and mobile interfaces perform persistent operations through authenticated APIs. Client controls may reflect permissions but cannot grant them.

Never introduce direct application database connectivity, database credentials or a SQL fallback in any desktop, web or mobile client. Database credentials belong exclusively in authorized server infrastructure. Existing legacy paths are migration obligations and are never precedent for new work. A layer that needs no change still requires review of its existing contract.


Before planning or editing, read `architecture/codex-prompt-rules.md` completely and follow its routing instructions to the relevant files in `architecture/` and `docs/`.

Inspect related existing tests before changing production code, and maintain those tests as part of the implementation rather than waiting for failures. In the first progress update, report which architecture documents were reviewed.

Do not declare completion until the relevant tests have passed. If a required test is blocked or unexecuted, report the work as unverified rather than claiming success.
