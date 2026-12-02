package com.shale.server.oauth;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import javax.sql.DataSource;
import com.microsoft.sqlserver.jdbc.SQLServerDataSource;
import com.shale.server.mcp.UntilRevokedInstallationSources;
import com.shale.data.config.InstallationVerificationBudget;
/** Fixed-production catalog-only verifier. No Spring context, routes, installers or domain calls. */
public final class UntilRevokedInstallationCheck {
 static final String GATE="VERIFY_SHALE_MCP_UNTIL_REVOKED_INSTALLATION_READ_ONLY";
 static final String[] USERS={"shale_prod_ai_case_runtime","shale_prod_ai_catalog_verifier",null,null,"shale_prod_ai_oauth_bootstrap",
  "shale_prod_ai_persistent_case_v1","shale_prod_mcp_reviewer","shale_prod_mcp_publisher","shale_prod_ai_persistent_approval_v1","shale_prod_ai_persistent_onboarding_v1","shale_prod_ai_persistent_browser_v1","shale_prod_ai_persistent_issuer_v1","shale_prod_mcp_metadata","shale_prod_ai_persistent_resolver_v1","shale_prod_mcp_neutral","shale_prod_mcp_dcr_endpoint","shale_prod_mcp_dcr_metadata","shale_prod_ai_persistent_connections_v1"};
 static final String[] CAPS={"case","reviewer","publisher","approval","onboarding","browser","issuer","metadata","resolver","neutral","dcr-endpoint","dcr-metadata","connections"};
 static final String[] ROLES={"AiPersistentCaseRuntimeV1","AiCimdAuthorizationCatalogV1","AiApplicationPublisher","AiPersistentApplicationTenantV1","AiPersistentOnboardingV1","AiPersistentOAuthBrowserV1","AiPersistentOAuthIssuerV1","AiExternalMetadataPublisherV2","AiPersistentOAuthResolverV1","AiExternalOAuthNeutralV2","AiDcrEndpointV3","AiDcrMetadataReaderV2","AiPersistentConnectionUserV1"};
 private static String field(BufferedReader in)throws Exception{String line=in.readLine();if(line==null||line.length()>2048)throw new IllegalArgumentException();return new String(Base64.getDecoder().decode(line),StandardCharsets.UTF_8);}
 public static void main(String[] args){
  long started=System.nanoTime();String phase="INPUT";
  try{
   boolean withSettings=Arrays.asList(args).contains("--with-settings");
   boolean inputOnly=Arrays.asList(args).contains("--validate-input-only");
   if(args.length!=(withSettings?1:0)+(inputOnly?1:0))throw new IllegalArgumentException();
   int identityCount=USERS.length+(withSettings?1:0);
   UntilRevokedInstallationSources.protectLogs();
   var in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));
   if(!GATE.equals(in.readLine()))throw new IllegalArgumentException();
   List<String[]> credentials=new ArrayList<>();Set<String> names=new HashSet<>(),passwords=new HashSet<>();
   for(int i=0;i<identityCount;i++){
    String user=field(in),password=field(in);
    String expected=i<USERS.length?USERS[i]:"shale_prod_ai_tenant_policy_settings_v1";
    if(!user.matches("[A-Za-z0-9_]{1,128}")||Set.of("brian","dbo","sa").contains(user.toLowerCase(Locale.ROOT))||expected!=null&&!expected.equals(user)||password.isEmpty()||password.length()>128||!names.add(user)||!passwords.add(password))throw new IllegalArgumentException();
    credentials.add(new String[]{user,password});
   }
   if(in.readLine()!=null)throw new IllegalArgumentException();
   if(inputOnly){System.out.println("INPUT_ONLY|PASS|"+identityCount);return;}
   if(!"UTC".equals(java.time.ZoneId.systemDefault().getId()))throw new IllegalArgumentException();
   List<DataSource> sources=new ArrayList<>();
   for(String[] pair:credentials){
    var s=new SQLServerDataSource();s.setURL("jdbc:sqlserver://shale.database.windows.net:1433;databaseName=Shale");s.setUser(pair[0]);s.setPassword(pair[1]);s.setEncrypt("true");s.setTrustServerCertificate(false);s.setLoginTimeout(30);s.setSocketTimeout(180000);sources.add(s);Arrays.fill(pair,null);
   }
   credentials.clear();passwords.clear();names.clear();
   phase="IDENTITIES";System.out.println("PHASE|IDENTITIES|START");
   long deadline=InstallationVerificationBudget.deadline();
   Map<String,DataSource> capabilitySources=new LinkedHashMap<>();Map<String,String> roles=new LinkedHashMap<>();
   for(int i=0;i<CAPS.length;i++){capabilitySources.put(CAPS[i],UntilRevokedInstallationSources.bound(sources.get(i+5),deadline));roles.put(CAPS[i],ROLES[i]);}
   if(withSettings){
    capabilitySources.put("tenant-policy-settings",UntilRevokedInstallationSources.bound(sources.get(USERS.length),deadline));
    roles.put("tenant-policy-settings","AiTenantPolicySettingsRoleV1");
   }
   var runtime=new CimdRuntimeConnections(capabilitySources,"Shale");
   runtime.verifyIsolation(roles,List.of(UntilRevokedInstallationSources.bound(sources.get(0),deadline),UntilRevokedInstallationSources.bound(sources.get(2),deadline),UntilRevokedInstallationSources.bound(sources.get(3),deadline),UntilRevokedInstallationSources.bound(sources.get(1),deadline),UntilRevokedInstallationSources.bound(sources.get(4),deadline)));
   System.out.println("PHASE|IDENTITIES|PASS");phase="CATALOG";System.out.println("PHASE|CATALOG|START");
   UntilRevokedInstallationSources.verify(sources);
   if(withSettings)CimdRuntimeConfiguration.verifyTenantPolicySettings(runtime);
   System.out.println("PHASE|CATALOG|PASS");System.out.println("RESULT|PASS|"+((System.nanoTime()-started)/1000000)+"|0");
  }catch(Throwable failure){
   int code=0;for(Throwable t=failure;t!=null;t=t.getCause()){if(t instanceof SQLException s){code=s.getErrorCode();break;}var m=java.util.regex.Pattern.compile("sqlCode=(-?[0-9]+)").matcher(String.valueOf(t.getMessage()));if(m.find())code=Integer.parseInt(m.group(1));}
   System.out.println("FAILURE_PHASE|"+phase);System.out.println("RESULT|FAIL|"+((System.nanoTime()-started)/1000000)+"|"+code);System.exit(1);
  }
 }
}
