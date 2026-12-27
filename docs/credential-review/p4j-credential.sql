CREATE OR ALTER PROCEDURE dbo.WriteEmployeeCredentialV1
    @Target int, @Hash nvarchar(max), @First nvarchar(max)=NULL,
    @Last nvarchar(max)=NULL, @Email nvarchar(max)=NULL,
    @Color nvarchar(max)=NULL, @Initials nvarchar(max)=NULL,
    @Attorney bit=NULL, @Admin bit=NULL
AS
BEGIN
    SET NOCOUNT ON;
    DECLARE @Tenant int=TRY_CONVERT(int,SESSION_CONTEXT(N'ShaleClientId')),
            @Actor int=TRY_CONVERT(int,SESSION_CONTEXT(N'PrincipalUserId'));
    IF @@TRANCOUNT=0 OR NOT EXISTS (
        SELECT 1 FROM dbo.Users WITH(HOLDLOCK)
        WHERE Id=@Actor AND ShaleClientId=@Tenant AND is_admin=1
            AND ISNULL(is_deleted,0)=0 AND ISNULL(IsRemoved,0)=0
    ) THROW 51000,'Active administrator transaction required.',1;
    IF @Hash IS NULL OR LEN(@Hash)<>60 OR @Hash NOT LIKE N'$2[aby]$%'
        THROW 51001,'Invalid credential format.',1;
    IF @Target IS NULL
    BEGIN
        IF @Email IS NULL OR @Attorney IS NULL OR @Admin IS NULL
            THROW 51002,'Invalid employee.',1;
        INSERT dbo.Users(name_first,name_last,email,password_hash,password_alg,
            Color,Initials,is_attorney,is_admin,is_deleted,ShaleClientId)
        VALUES(@First,@Last,@Email,@Hash,'bcrypt',@Color,@Initials,@Attorney,@Admin,0,@Tenant);
        SET @Target=CONVERT(int,SCOPE_IDENTITY());
    END
    ELSE
    BEGIN
        UPDATE dbo.Users SET password_hash=@Hash,password_alg='bcrypt'
        WHERE Id=@Target AND ShaleClientId=@Tenant AND ISNULL(IsRemoved,0)=0;
        IF @@ROWCOUNT<>1 THROW 51003,'Employee unavailable.',1;
    END
    SELECT @Target AS EmployeeId;
END
GO
GRANT EXECUTE ON dbo.WriteEmployeeCredentialV1 TO shale_runtime_role;
GO
