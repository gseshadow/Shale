CREATE TABLE dbo.AiRememberedAccessV1(
 Id bigint IDENTITY CONSTRAINT Remembered_C4a_PK_AiOAuthCredential PRIMARY KEY, ShaleClientId int NOT NULL, IntegrationId uniqueidentifier NOT NULL, UserId int NOT NULL,
 GrantId uniqueidentifier NOT NULL, SessionId uniqueidentifier NOT NULL,
 CredentialHash binary(32) NOT NULL CONSTRAINT Remembered_C4a_UQ_AiOAuthCredential_01 UNIQUE, Kind varchar(8) NOT NULL CONSTRAINT Remembered_C4a_CK_AiOAuthCredential_01 CHECK(Kind='ACCESS'),
 ScopeMask tinyint NOT NULL CONSTRAINT Remembered_C4a_CK_AiOAuthCredential_02 CHECK(ScopeMask BETWEEN 1 AND 3), Generation int NOT NULL CONSTRAINT Remembered_C4a_CK_AiOAuthCredential_03 CHECK(Generation>=0),
 IssuedAt datetime2(7) NOT NULL CONSTRAINT Remembered_C4a_DF_AiOAuthCredential_01 DEFAULT(SYSUTCDATETIME()), ExpiresAt datetime2(7) NOT NULL,
 ConsumedAt datetime2(7) NULL, RevokedAt datetime2(7) NULL,
 CONSTRAINT Remembered_C4a_CK_AiOAuthCredential_04 CHECK(ExpiresAt>IssuedAt AND ExpiresAt<=DATEADD(hour,24,IssuedAt)),
 CONSTRAINT Remembered_C4a_CK_AiOAuthCredential_05 CHECK(Kind<>'ACCESS' OR ExpiresAt<=DATEADD(minute,5,IssuedAt)),
 CONSTRAINT Remembered_C4a_FK_AiOAuthCredential_01 FOREIGN KEY(ShaleClientId,SessionId,GrantId,IntegrationId,UserId) REFERENCES dbo.AiRememberedLeafV1(ShaleClientId,SessionId,GrantId,IntegrationId,UserId)
);
CREATE UNIQUE INDEX Remembered_AccessOwner ON dbo.AiRememberedAccessV1(ShaleClientId,Id,SessionId,GrantId,IntegrationId,UserId);
CREATE TABLE dbo.AiRememberedInvocationV1(
 InvocationId uniqueidentifier NOT NULL PRIMARY KEY, CorrelationId uniqueidentifier NOT NULL,
 ShaleClientId int NOT NULL,UserId int NOT NULL,IntegrationId uniqueidentifier NOT NULL,GrantId uniqueidentifier NOT NULL,SessionId uniqueidentifier NOT NULL,AccessCredentialId bigint NOT NULL,
 ClientId varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,KeyId uniqueidentifier NULL,
 Issuer nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,Resource nvarchar(256) COLLATE Latin1_General_100_BIN2 NOT NULL,
 ScopeMask tinyint NOT NULL CHECK(ScopeMask BETWEEN 1 AND 3),CapabilityRevision bigint NOT NULL,PolicyRevision bigint NOT NULL,IntegrationRevision bigint NOT NULL,GrantRevision bigint NOT NULL,
 AdmittedAt datetime2(7) NOT NULL,DeadlineUtc datetime2(7) NOT NULL,HistoricalOnly bit NOT NULL,
 Operation tinyint NULL CHECK(Operation IN(1,2)),SearchPage int NULL CHECK(SearchPage BETWEEN 0 AND 9),RequestedCaseId int NULL CHECK(RequestedCaseId>0),
 DispatchClaimed bit NOT NULL DEFAULT(0),ReadFailed bit NOT NULL DEFAULT(0),ReadEventId bigint NULL,HandoffConsumed bit NOT NULL DEFAULT(0),
 FOREIGN KEY(ShaleClientId,UserId) REFERENCES dbo.Users(ShaleClientId,id),
 FOREIGN KEY(ShaleClientId,SessionId,GrantId,IntegrationId,UserId) REFERENCES dbo.AiDelegatedSession(ShaleClientId,SessionId,GrantId,IntegrationId,UserId),
 FOREIGN KEY(ShaleClientId,AccessCredentialId,SessionId,GrantId,IntegrationId,UserId) REFERENCES dbo.AiRememberedAccessV1(ShaleClientId,Id,SessionId,GrantId,IntegrationId,UserId),
 FOREIGN KEY(ShaleClientId,ReadEventId) REFERENCES dbo.IntegrationAccessAuditLog(ShaleClientId,Id)
);
GO
ALTER SECURITY POLICY sec.TenantFilter ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedAccessV1, ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedAccessV1 AFTER INSERT, ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedAccessV1 AFTER UPDATE;
GO
ALTER SECURITY POLICY sec.TenantFilter ADD FILTER PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedInvocationV1, ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedInvocationV1 AFTER INSERT, ADD BLOCK PREDICATE sec.fn_FilterByTenant(ShaleClientId) ON dbo.AiRememberedInvocationV1 AFTER UPDATE;
GO
