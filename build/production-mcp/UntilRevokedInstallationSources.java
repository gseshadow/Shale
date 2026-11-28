package com.shale.server.mcp;
import javax.sql.DataSource;
import java.util.*;
import java.util.function.LongFunction;
import com.shale.data.security.ai.*;
/** Standalone read-only adapter; calls exact deployed verifier classes, not a Spring application. */
public final class UntilRevokedInstallationSources {
 private UntilRevokedInstallationSources(){}
 public static void protectLogs(){McpPayloadLogFilter.installSqlProtection();}
 public static DataSource bound(DataSource s,long deadline){return McpJdbcDeadline.installation(s,deadline);}
 public static void verify(List<DataSource> sources){
  LongFunction<AiCaseDataAttestation> predecessor=d->new AiCaseDataAttestation(bound(sources.get(0),d),bound(sources.get(1),d),
   List.of(bound(sources.get(2),d),bound(sources.get(3),d),bound(sources.get(4),d)),"Shale","https://api.myshale.com/oauth/mcp","https://api.myshale.com/mcp",true,AiCaseDataAttestation.Contract.V2,AiExternalContract.UNTIL_REVOKED_V1);
  LongFunction<DataSource> data=d->bound(sources.get(5),d),review=d->bound(sources.get(6),d);
  try(var external=new AiCimdCaseData(predecessor,data,review,"Shale","https://api.myshale.com/oauth/mcp","https://api.myshale.com/mcp",AiExternalContract.UNTIL_REVOKED_V1,data,review)){external.requireInstallationReady();}
 }
}
