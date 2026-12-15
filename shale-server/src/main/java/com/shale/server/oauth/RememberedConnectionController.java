package com.shale.server.oauth;

import com.shale.data.security.ai.*;
import com.shale.server.runtime.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/mcp/connections")
@Conditional(RememberedConnectionCondition.class)
public final class RememberedConnectionController {
    private final Function<AiOAuthExchangeStore.Owner,AiRememberedConnectionStore> stores;
    private final ServerRuntimeSessionState state;
    private final ShaleAuthTokenService tokens;
    public RememberedConnectionController(@Qualifier("rememberedConnections") Function<AiOAuthExchangeStore.Owner,AiRememberedConnectionStore> stores,
            ServerRuntimeSessionState state,ShaleAuthTokenService tokens) {
        this.stores=stores;this.state=state;this.tokens=tokens;
    }
    @GetMapping public ResponseEntity<List<AiRememberedConnectionStore.ConnectionInfo>> list(HttpServletRequest request) {
        var principal=state.requirePrincipal();var web=session(request,principal);
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(stores.apply(new AiOAuthExchangeStore.Owner(principal.shaleClientId(),principal.userId())).list(web));}
        catch(IllegalStateException|SecurityException failure){
            OAuthFailureDiagnostics.rejected(OAuthFailureDiagnostics.Stage.CONNECTION_LIST,failure);
            throw unavailable();
        }
    }
    @PostMapping("/{connectionId}/disconnect") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect(@PathVariable(name="connectionId") UUID connectionId,HttpServletRequest request) {
        var principal=state.requirePrincipal();var web=session(request,principal);
        try{stores.apply(new AiOAuthExchangeStore.Owner(principal.shaleClientId(),principal.userId())).disconnect(web,connectionId);}
        catch(IllegalStateException|SecurityException failure){
            OAuthFailureDiagnostics.rejected(OAuthFailureDiagnostics.Stage.CONNECTION_DISCONNECT,failure);
            throw unavailable();
        }
    }
    private UUID session(HttpServletRequest request,ServerPrincipal principal) {
        String raw=BearerTokenServerSessionResolver.bearerToken(request);
        if(raw==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication is required.");
        return tokens.verifyToken(raw).filter(VerifiedAuthToken::isSessionBound).filter(t->t.principal().userId()==principal.userId() && t.principal().shaleClientId()==principal.shaleClientId())
                .map(VerifiedAuthToken::sessionId).map(UUID::fromString)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"A bound browser session is required."));
    }
    private static ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Connection management is unavailable.");}
}
