Development Rules

- Reuse existing card factories.
- Reuse existing mini cards.
- Do not create duplicate navigation systems.
- Follow existing DAO/service/controller patterns.
- Use service ports rather than bypassing architecture.
- Preserve tenant isolation.
- Prefer extending existing components rather than creating new ones.
- Unless specifically requested, use existing card designs.
## Logging Rules

## Permanent requirement for persistent application data

Every new feature involving persistent application data must address all three layers. Reuse existing implementations wherever possible and document the contract and verification for each layer in the change.

1. **Database.** Define storage, queries, transactions, concurrency and data integrity. Preserve tenant policies and enforce constraints at the storage boundary.
2. **API.** Authenticate requests, derive actor and tenant from the authenticated context, enforce authorization, tenant isolation, validation and business rules server-side, and audit sensitive reads and meaningful changes. Preserve required API compatibility.
3. **Client.** Desktop, web and mobile interfaces perform persistent operations through authenticated APIs. Client controls may reflect permissions but cannot grant them.

Never introduce direct application database connectivity, database credentials or a SQL fallback in any desktop, web or mobile client. Database credentials belong exclusively in authorized server infrastructure. Existing legacy paths are migration obligations and are never precedent for new work. A layer that needs no change still requires review of its existing contract.


- Normal desktop application runs default to `INFO` for the root logger, Shale packages, and HikariCP.
- Enable diagnostic Shale logging explicitly with `-DSHALE_LOG_LEVEL=DEBUG`; enable Hikari diagnostics only when needed with `-DSHALE_HIKARI_LOG_LEVEL=DEBUG`.
- Use `TRACE` only for narrow troubleshooting of a specific logger/package, and sanitize any payload before logging it.
- Logs must never include credentials, tokens, signed URLs, Azure Function keys, authorization headers, database credentials, PHI, raw sensitive payloads, or unnecessary user identity details such as raw email addresses.
- Performance logging thresholds are: under 1,000 ms at `DEBUG`, 1,000-1,999 ms at `INFO`, 2,000 ms or greater at `WARN`, and failed operations at `ERROR` with the cause retained.
- New production diagnostics should use the established logger abstraction (`SLF4J` where available) instead of direct `System.out` or `System.err` printing. Keep direct console output only for intentional CLI/test-harness/user-facing output.
