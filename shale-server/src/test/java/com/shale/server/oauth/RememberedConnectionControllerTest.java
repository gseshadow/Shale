package com.shale.server.oauth;
import com.shale.data.security.ai.*;
import com.shale.server.runtime.*;
import java.time.Clock;
import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class RememberedConnectionControllerTest {
 @Test void dormantConfigurationCreatesNoManagementRoute(){
  var runner=new ApplicationContextRunner().withUserConfiguration(RememberedConnectionController.class);
  runner.run(c->{assertNull(c.getStartupFailure());assertTrue(c.getBeansOfType(RememberedConnectionController.class).isEmpty());});
  runner.withPropertyValues("shale.ai.cimd.contract-version=REMEMBERED_V1","shale.ai.cimd.enabled=false").run(c->{assertNull(c.getStartupFailure());assertTrue(c.getBeansOfType(RememberedConnectionController.class).isEmpty());});
 }
 @Test void listAndDisconnectDeriveOwnerFromNormalBoundAuthentication()throws Exception {
  var f=fixture();when(f.store.list(f.web)).thenReturn(List.of());
  f.mvc.perform(get("/api/mcp/connections").param("tenant","8").param("user","82").header("Authorization","Bearer "+f.bearer)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(content().json("[]"));
  var target=UUID.randomUUID();f.mvc.perform(post("/api/mcp/connections/"+target+"/disconnect").header("Authorization","Bearer "+f.bearer)).andExpect(status().isNoContent());
  verify(f.store).list(f.web);verify(f.store).disconnect(f.web,target);
 }
 @Test void opaqueMcpTokenOrMissingBearerCannotManageConnections()throws Exception {
  var f=fixture();f.mvc.perform(get("/api/mcp/connections")).andExpect(status().isUnauthorized());
  f.mvc.perform(get("/api/mcp/connections").header("Authorization","Bearer "+"a".repeat(43))).andExpect(status().isUnauthorized());verifyNoInteractions(f.store);
 }
 @Test void databaseFailureNeverReturnsItsRawMessage()throws Exception {
  var f=fixture();when(f.store.list(f.web)).thenThrow(new IllegalStateException("synthetic-private-database-detail"));
  var response=f.mvc.perform(get("/api/mcp/connections").header("Authorization","Bearer "+f.bearer)).andExpect(status().isServiceUnavailable()).andReturn().getResponse();
  assertFalse(response.getContentAsString().contains("synthetic-private-database-detail"));
 }
 static Fixture fixture(){
  var state=mock(ServerRuntimeSessionState.class);var principal=new ServerPrincipal(72,7,"synthetic@example.invalid");when(state.requirePrincipal()).thenReturn(principal);
  var tokens=new ShaleAuthTokenService("synthetic-test-auth-secret-long-enough",3600,Clock.systemUTC());UUID web=UUID.randomUUID();String bearer=tokens.issueBound(tokens.prepare(principal),web);
  var store=mock(AiRememberedConnectionStore.class);Function<AiOAuthExchangeStore.Owner,AiRememberedConnectionStore> factory=owner->{assertEquals(new AiOAuthExchangeStore.Owner(7,72),owner);return store;};
  return new Fixture(store,web,bearer,MockMvcBuilders.standaloneSetup(new RememberedConnectionController(factory,state,tokens)).build());
 }
 record Fixture(AiRememberedConnectionStore store,UUID web,String bearer,MockMvc mvc){}
}
