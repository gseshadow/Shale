package com.shale.server.mcp;

import com.shale.data.config.AcceptanceVerificationBudget;

import com.shale.data.security.ai.AiBearerParser;
import com.shale.data.security.ai.AiCaseDataAccess.AuthenticationFailure;
import com.shale.data.security.ai.AiInstallationReadiness;
import com.shale.data.security.ai.VerifiedIntegrationContext;
import com.shale.server.oauth.McpOAuthProperties;
import com.shale.server.oauth.OAuthMetadataContract;
import io.modelcontextprotocol.modern.JsonRpc;
import io.modelcontextprotocol.modern.JsonRpc.JSONRPCResponse;
import io.modelcontextprotocol.modern.JsonRpc.JSONRPCResponse.JSONRPCError;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Function;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/** Namespace-only admission. All authority is a request attribute removed in finally; never a session. */
final class McpGate extends OncePerRequestFilter {
    static final String PROTOCOL="2026-07-28", AUTHORITY=McpGate.class.getName()+".authority";
    static final String ACCESS=McpGate.class.getName()+".access";
    static final String DEADLINE=McpGate.class.getName()+".deadline";
    private static final long MAX_NANOS=AcceptanceVerificationBudget.operationNanos(10_000_000_000L);
    private final McpTransportProperties properties;
    private final McpOAuthProperties identity;
    private final boolean global;
    private final java.util.function.BiFunction<String,Long,?> authenticate;
    private final Semaphore active=new Semaphore(5);
    private final java.util.function.LongSupplier nanoTime;
    private final McpAdmissionDiagnostics diagnostics;
    private final io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper mapper=McpTransportConfiguration.mapper();
    McpGate(McpTransportProperties properties, McpOAuthProperties identity, boolean global,
            Function<String,VerifiedIntegrationContext> authenticate) {
        this(properties,identity,global,authenticate,System::nanoTime);
    }
    McpGate(McpTransportProperties properties,McpOAuthProperties identity,boolean global,
            Function<String,VerifiedIntegrationContext> authenticate,java.util.function.LongSupplier nanoTime) {
        this(properties,identity,global,(token,deadline)->authenticate.apply(token),nanoTime);
    }
    McpGate(McpTransportProperties properties,McpOAuthProperties identity,boolean global,
            java.util.function.BiFunction<String,Long,?> authenticate,java.util.function.LongSupplier nanoTime) {
        this.properties=properties;this.identity=identity;this.global=global;this.authenticate=authenticate;this.nanoTime=nanoTime;this.diagnostics=new McpAdmissionDiagnostics(nanoTime);
    }
    @Override protected boolean shouldNotFilterAsyncDispatch() { return false; }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        long deadline=request.getAttribute(McpBodyFilter.ADMISSION) instanceof McpBodyFilter.Admission admission ? admission.deadline : nanoTime.getAsLong()+MAX_NANOS;
        response.setHeader("Cache-Control","no-store");
        if (!properties.enabled()) { fail(response,404,"disabled"); return; }
        String path=request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals(OAuthMetadataContract.PROTECTED_RESOURCE_PATH)) {
            if (!global) { fail(response,404,"disabled");return; }
            if (!request.getMethod().equals("GET")) { response.setHeader("Allow","GET");fail(response,405,"method");return; }
            response.setContentType("application/json");
            response.getOutputStream().write(mapper.writeValueAsBytes(OAuthMetadataContract.protectedResource(identity)));return;
        }
        if (!request.getMethod().equals("POST")) {
            response.setHeader("Allow","POST");fail(response,405,"method");return;
        }
        try { headers(request); }
        catch (Rejected rejected) { fail(response,rejected.status,rejected.code);return; }
        if (!active.tryAcquire()) { response.setHeader("Retry-After","1");fail(response,429,"throttled");return; }
        com.shale.data.security.ai.AiCaseDataRequest access=null;
        try {
            check(deadline);
            VerifiedIntegrationContext authority;
            var attempt=diagnostics.begin(request.getHeader("Mcp-Method"));
            String stage="REQUEST_POLICY";
            try {
                if (!global || request.getQueryString()!=null || request.getCookies()!=null && request.getCookies().length>0) throw new SecurityException();
                stage="BEARER";
                String token=AiBearerParser.extract(Collections.list(request.getHeaders("Authorization")));
                stage="AUTHENTICATE";
                Object authenticated=authenticate.apply(token,deadline);
                stage="PROOF";
                if(authenticated instanceof com.shale.data.security.ai.AiCaseDataRequest owned) { access=owned;authority=owned.authority(); }
                else authority=(VerifiedIntegrationContext)authenticated;
                if (authority==null || authority.credentialId()==null) throw new SecurityException();
            } catch (RuntimeException denied) {
                attempt.rejected(denied);
                if(identity.identity()==McpOAuthProperties.Identity.PRODUCTION && !stage.equals("BEARER") && !stage.equals("REQUEST_POLICY")) {
                    String reason=denied instanceof AuthenticationFailure failure?failure.reason().name():
                            denied instanceof AiInstallationReadiness.Unavailable?"NOT_READY":
                            denied instanceof SecurityException?"PROOF_REJECTED":"UNAVAILABLE";
                    org.slf4j.LoggerFactory.getLogger(McpGate.class).info(
                            "MCP_RESOURCE_AUTH_REJECTED stage={} reason={} remainingMillis={}",stage,reason,
                            Math.max(0,(deadline-nanoTime.getAsLong())/1_000_000L));
                }
                check(deadline);
                if(denied instanceof AuthenticationFailure failure && failure.reason()==AuthenticationFailure.Reason.DEADLINE) {
                    fail(response,504,"deadline");return;
                }
                if(denied instanceof AiInstallationReadiness.Unavailable || !(denied instanceof SecurityException) ||
                        denied instanceof AuthenticationFailure failure && failure.reason()==AuthenticationFailure.Reason.UNAVAILABLE) {
                    fail(response,503,"unavailable");return;
                }
                response.setHeader("WWW-Authenticate","Bearer resource_metadata=\""+identity.publicOrigin()+OAuthMetadataContract.PROTECTED_RESOURCE_PATH+"\"");
                fail(response,401,"unauthorized");return;
            }
            attempt.accepted();
            check(deadline);
            byte[] body;
            if (request.getContentLengthLong()>8192) throw new Rejected(413,"body_limit");
            try (var input=request.getInputStream()) { body=input.readNBytes(8193); }
            if (body.length>8192) throw new Rejected(413,"body_limit");
            check(deadline);
            // SDK owns JSON-RPC parsing; this preliminary SDK parse adds only Shale envelope ceilings.
            // The mounted SDK servlet independently validates metadata/header equality and dispatches.
            JsonRpc.JSONRPCMessage message;
            try { message=JsonRpc.deserializeMessage(mapper,StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(body)).toString()); }
            catch (IOException malformed) { rpc(response,400,null,-32700,"Parse error");return; }
            catch (IllegalArgumentException invalid) { rpc(response,400,null,-32600,"Invalid request");return; }
            if (message instanceof JsonRpc.JSONRPCRequest rpc) {
                if (rpc.id() instanceof String id && (id.length()>64 || !id.chars().allMatch(c->c>=32 && c<=126)) ||
                        rpc.method().isEmpty() || rpc.method().length()>128) {
                    rpc(response,400,null,-32600,"Invalid request");return;
                }
                // Let an unmodified auto-negotiating client discover this modern-only server.
                // Reject a valid legacy handshake; never dispatch it or relax modern tool headers.
                if(rpc.method().equals("initialize") && request.getHeader("Mcp-Method")==null &&
                        rpc.params() instanceof Map<?,?> parameters &&
                        parameters.get("protocolVersion") instanceof String version &&
                        Set.of("2025-03-26","2025-06-18","2025-11-25").contains(version) &&
                        (request.getHeader("MCP-Protocol-Version")==null || version.equals(request.getHeader("MCP-Protocol-Version"))) &&
                        parameters.get("capabilities") instanceof Map<?,?> && parameters.get("clientInfo") instanceof Map<?,?>) {
                    rpc(response,404,rpc.id(),-32601,"Method not found");return;
                }
            } else if (!(message instanceof JsonRpc.JSONRPCNotification notification) ||
                    !notification.method().equals("notifications/cancelled") ||
                    !notification.method().equals(request.getHeader("Mcp-Method")) ||
                    !PROTOCOL.equals(request.getHeader("MCP-Protocol-Version")) ||
                    !(notification.params() instanceof Map<?,?> params) || !(params.get("_meta") instanceof Map<?,?> meta) ||
                    !PROTOCOL.equals(meta.get(io.modelcontextprotocol.modern.McpSchema.MetaKeys.PROTOCOL_VERSION)) ||
                    !(meta.get(io.modelcontextprotocol.modern.McpSchema.MetaKeys.CLIENT_CAPABILITIES) instanceof Map<?,?>)) {
                rpc(response,400,null,-32600,"Invalid request");return;
            }
            if(access!=null)access.requireInstallationReady();
            request.setAttribute(AUTHORITY,authority);
            if(access!=null)request.setAttribute(ACCESS,access);
            request.setAttribute(DEADLINE,deadline);
            var buffered=new ContentCachingResponseWrapper(response);
            try {chain.doFilter(new BodyRequest(request,body),buffered);}
            catch(IOException internalEncoding) {throw new Rejected(503,"unavailable");}
            check(deadline);
            byte[] result=buffered.getContentAsByteArray();
            if (result.length>("get_case_overview".equals(request.getHeader("Mcp-Name"))?32768:65536) || buffered.getContentType()!=null && !buffered.getContentType().startsWith("application/json"))
                throw new Rejected(503,"unavailable");
            try {
            if (result.length>0) {
                var parsed=McpTransportConfiguration.responseMapper().readValue(result,JSONRPCResponse.class);
                if (parsed.error()!=null) {
                    // SDK error strings can contain client method/parameter names. Preserve only closed codes/data.
                    var error=parsed.error();
                    Object data=error.code()==io.modelcontextprotocol.modern.McpSchema.ErrorCodes.UNSUPPORTED_PROTOCOL_VERSION ?
                            error.data() : null;
                    String safe=switch(error.code()) {
                        case -32700 -> "Parse error";
                        case -32600 -> "Invalid request";
                        case -32601 -> "Method not found";
                        case -32602 -> "Invalid parameters";
                        case -32020 -> "Header mismatch";
                        default -> "Protocol error";
                    };
                    result=mapper.writeValueAsBytes(JSONRPCResponse.error(parsed.id(),new JSONRPCError(error.code(),safe,data)));
                }
            }
            } catch(IOException internalEncoding) {throw new Rejected(503,"unavailable");}
            if(access!=null)access.requireInstallationReady();
            check(deadline);
            response.setStatus(buffered.getStatus());response.setContentType("application/json");
            response.setHeader("Cache-Control","no-store");response.setContentLength(result.length);
            response.getOutputStream().write(result);
        } catch (Rejected rejected) { fail(response,rejected.status,rejected.code); }
        catch (IOException disconnected) { throw disconnected; }
        catch (Exception unavailable) { fail(response,503,"unavailable"); }
        finally { if(access!=null)access.close();request.removeAttribute(ACCESS);request.removeAttribute(AUTHORITY);request.removeAttribute(DEADLINE);active.release(); }
    }
    private void headers(HttpServletRequest request) {
        for (var header:Map.of("Authorization",50,"Origin",240,"MCP-Protocol-Version",32,"Accept",256,
                "Content-Type",128,"Mcp-Method",128,"Mcp-Name",256).entrySet()) {
            var values=Collections.list(request.getHeaders(header.getKey()));
            if(values.size()>1) throw new Rejected(400,"headers");
            for(String value:values) if(value.length()>header.getValue() || value.chars().anyMatch(c->c<32 || c>126))
                throw new Rejected(400,"headers");
        }
        var names=Collections.list(request.getHeaderNames());
        if (names.stream().anyMatch(n->n.toLowerCase(Locale.ROOT).startsWith("mcp-param-")) ||
                request.getHeader("Mcp-Session-Id")!=null || request.getHeader("Content-Encoding")!=null)
            throw new Rejected(400,"headers");
        String origin=request.getHeader("Origin");
        if(origin!=null && !properties.allowedOrigins().contains(origin)) throw new Rejected(403,"origin");
        // Missing Origin is permitted for nonbrowser clients, never used as authority.
        try {
            var type=MediaType.parseMediaType(Objects.requireNonNull(request.getContentType()));
            if(!type.getType().equals("application") || !type.getSubtype().equals("json") ||
                    type.getParameters().keySet().stream().anyMatch(p->!p.equals("charset")) ||
                    type.getCharset()!=null && !type.getCharset().equals(StandardCharsets.UTF_8)) throw new Rejected(415,"media");
        } catch (Rejected invalid) { throw invalid; }
        catch (RuntimeException invalid) { throw new Rejected(415,"media"); }
        try {
            String accept=Objects.requireNonNull(request.getHeader("Accept"));
            int specificity=-1;double quality=0;
            for(var type:MediaType.parseMediaTypes(accept)) {
                if(!type.isCompatibleWith(MediaType.APPLICATION_JSON))continue;
                if(type.getParameters().keySet().stream().anyMatch(p->!p.equals("q")))continue;
                int score=type.isWildcardType()?0:type.isWildcardSubtype()?1:2;
                if(score>specificity){specificity=score;quality=type.getQualityValue();}
                else if(score==specificity)quality=Math.max(quality,type.getQualityValue());
            }
            if(quality<=0)throw new Rejected(406,"accept");
        } catch (Rejected invalid) { throw invalid; }
        catch (RuntimeException invalid) { throw new Rejected(406,"accept"); }
        if(request.getContentLengthLong()>8192)throw new Rejected(413,"body_limit");
    }
    private void check(long deadline) { if(deadline-nanoTime.getAsLong()<=0 || Thread.currentThread().isInterrupted()) throw new Rejected(504,"deadline"); }
    private void rpc(HttpServletResponse response,int status,Object id,int code,String message)throws IOException {
        response.setStatus(status);response.setContentType("application/json");
        response.getOutputStream().write(mapper.writeValueAsBytes(JSONRPCResponse.error(id,new JSONRPCError(code,message))));
    }
    private static void fail(HttpServletResponse response,int status,String code)throws IOException {
        response.setStatus(status);response.setContentType("application/json");
        response.getOutputStream().write(("{\"error\":\""+code+"\"}").getBytes(StandardCharsets.US_ASCII));
    }
    private static final class Rejected extends RuntimeException {
        final int status;final String code;
        Rejected(int status,String code) { super(null,null,false,false);this.status=status;this.code=code; }
    }
    static final class BodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        BodyRequest(HttpServletRequest request,byte[] body) { super(request);this.body=body; }
        @Override public int getContentLength() { return body.length; }
        @Override public long getContentLengthLong() { return body.length; }
        @Override public String getCharacterEncoding() { return "UTF-8"; }
        @Override public ServletInputStream getInputStream() {
            var stream=new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return stream.read(); }
                @Override public boolean isFinished() { return stream.available()==0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
            };
        }
    }
}
