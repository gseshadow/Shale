package com.shale.data.dao;
import static org.junit.jupiter.api.Assertions.*;import java.nio.file.*;import org.junit.jupiter.api.Test;
class SessionInvalidationPhase8AContractTest{
	@Test void adminRevocationIsExactTenantSessionAuditedBeforeCommitAndPublishedAfterCommit()throws Exception{String s=Files.readString(Path.of("..","shale-server","src","main","java","com","shale","server","runtime","SessionManagementService.java"));String mutate=method(s,"private List<UUID> mutate");String sql=method(s,"private static String revocationSql");assertTrue(mutate.contains("revocationSql(admin, others)"));assertTrue(sql.contains("WHERE ShaleClientId=?"));assertTrue(sql.contains("AND SessionId=?"));int audit=mutate.indexOf("appendAudit(c, actor");assertTrue(audit>=0 && audit<mutate.indexOf("c.commit()"),"security audit must be in the mutation transaction");String admin=method(s,"public void revokeTenantSessionAsAdmin");assertTrue(admin.contains("publishAfterCommit(actor,mutate("),"publication must only receive the committed mutation result");}
    @Test void disableRemovalAndCredentialResetRevokeDurableSessionsInTheirTransactions() throws Exception {
        String source=Files.readString(Path.of("src/main/java/com/shale/data/dao/UserDao.java"));
        for (String signature : new String[]{"public boolean deactivateUser(", "public boolean resetPassword(",
                "public boolean removeUserFromTenant("}) {
            String body=method(source,signature);
            int revoke=body.indexOf("revokeAllSessions(con,");
            assertTrue(revoke>=0, signature+" must revoke durable sessions");
            assertTrue(body.indexOf("con.setAutoCommit(false)")>=0 && body.indexOf("con.setAutoCommit(false)")<revoke,
                    signature+" must revoke within the account mutation transaction");
            assertTrue(revoke<body.indexOf("con.commit()"), signature+" must revoke before commit");
        }
        String revoke=method(source,"private static int revokeAllSessions(");
        assertTrue(revoke.contains("RevocationReason='SECURITY'"));
        assertTrue(revoke.contains("WHERE ShaleClientId=? AND UserId=? AND RevokedAt IS NULL"));
    }

	@Test void boundValidationAlsoRequiresCurrentAccountEligibility()throws Exception{String s=Files.readString(Path.of("src/main/java/com/shale/data/dao/UserSessionDao.java"));assertTrue(s.contains("JOIN dbo.Users u"));assertTrue(s.contains("COALESCE(u.is_deleted,0)=0"));assertTrue(s.contains("COALESCE(u.IsRemoved,0)=0"));}

	private static String method(String source,String signature){int start=source.indexOf(signature);if(start<0)throw new AssertionError("Missing method: "+signature);int open=source.indexOf('{',start),depth=0;for(int i=open;i<source.length();i++){char value=source.charAt(i);if(value=='{')depth++;if(value=='}'&&--depth==0)return source.substring(start,i+1);}throw new AssertionError("Unclosed method: "+signature);}
}
