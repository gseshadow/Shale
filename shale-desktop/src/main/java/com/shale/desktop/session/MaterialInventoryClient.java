package com.shale.desktop.session;

import com.google.gson.*;
import com.shale.core.dto.*;
import com.shale.core.service.MaterialItemServicePort;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;

public final class MaterialInventoryClient implements MaterialItemServicePort {
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final DesktopServerSession session;
    private final String base;
    static final Gson JSON=codec();

    private static <T> void scalar(GsonBuilder builder,Class<T> type,Function<String,T> parse,Function<T,String> format){
        builder.registerTypeAdapter(type,(JsonSerializer<T>)(v,t,c)->new JsonPrimitive(format.apply(v)));
        builder.registerTypeAdapter(type,(JsonDeserializer<T>)(v,t,c)->parse.apply(v.getAsString()));
    }

    private static Gson codec(){
        var builder=new GsonBuilder();
        scalar(builder,LocalDate.class,LocalDate::parse,LocalDate::toString);
        scalar(builder,LocalDateTime.class,LocalDateTime::parse,LocalDateTime::toString);
        scalar(builder,byte[].class,Base64.getDecoder()::decode,Base64.getEncoder()::encodeToString);
        return builder.create();
    }

    public MaterialInventoryClient(String apiBase,DesktopServerSession session){
        this.base=apiBase.replaceAll("/+$","")+"/api/";
        this.session=session;
    }

    private ApiSession workspace;
    private Runnable ended;
    private java.util.function.BooleanSupplier current;

    public MaterialInventoryClient(ApiSession workspace,java.util.function.BooleanSupplier current,Runnable ended){
        this.base=null;
        this.session=null;
        this.workspace=workspace;
        this.current=current;
        this.ended=ended;
    }

    private <T> T call(String path,Object body,Class<T> type){
        if(workspace!=null) {
            if(!current.getAsBoolean()) throw new IllegalStateException("Document closed.");
            try {
                var value=workspace.inventory(path,body,type);
                if(!current.getAsBoolean()) throw new IllegalStateException("Document closed.");
                return value;
            } catch(ApiSession.Conflict stale) {
                throw new IllegalStateException("Material operation failed (409)");
            } catch(ApiSession.Ended revoked) {
                javafx.application.Platform.runLater(ended);
                throw new SecurityException("Session ended.");
            } catch(Exception failure) {
                throw new IllegalStateException("Material operation could not be confirmed. Refresh before retrying.");
            }
        }
        return session.request(()->callAuthorized(path,body,type));
    }

    private <T> T callAuthorized(String path,Object body,Class<T> type){
        var request=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(30))
            .header("Authorization","Bearer "+session.bearerToken().orElseThrow());
        if(body!=null) request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(body)));
        try{
            var result=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
            if(result.statusCode()==404 && body==null && type==MaterialItemDetailDto.class) return null;
            if(result.statusCode()/100!=2) throw new IllegalStateException("Material operation failed ("+result.statusCode()+")");
            return type==Void.class?null:JSON.fromJson(result.body(),type);
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Material operation interrupted");
        }catch(java.io.IOException | JsonParseException ex){
            throw new IllegalStateException("Material service unavailable");
        }
    }

    private static String path(long id){return "cases/"+id+"/materials/";}
    public List<Location> locations(int tenant,int actor,boolean admin,Integer id,int offset){
        var result=List.of(call("admin/material-locations?offset="+offset+(id==null?"":"&id="+id),null,Location[].class));
        return admin?result:result.stream().filter(Location::active).toList();
    }
    public List<Location> selections(long caseId,int tenant,int actor,int offset){
        return selections(caseId,offset);
    }
    public List<Location> selections(long caseId,int offset){
        return List.of(call(path(caseId)+"locations?offset="+offset,null,Location[].class));
    }
    public int saveLocation(int tenant,int actor,Location v){return call("admin/material-locations",v,Integer.class);}
    public List<MaterialItemSummaryDto> search(long caseId,int tenant,Search f){
        return List.of(call(path(caseId)+"search",f,MaterialItemSummaryDto[].class));
    }
    public List<MaterialItemSummaryDto> listMaterialItems(long caseId,int tenant){
        List<MaterialItemSummaryDto> items=new ArrayList<>();
        List<MaterialItemSummaryDto> page;
        do {
            page=search(caseId,tenant,new Search(null,null,null,null,null,null,null,null,items.size()));
            items.addAll(page);
        } while(page.size()==100);
        return List.copyOf(items);
    }
    public Optional<MaterialItemDetailDto> getMaterialItem(long caseId,long id,int tenant,int actor){
        return Optional.ofNullable(call(path(caseId)+id,null,MaterialItemDetailDto.class));
    }
    public Optional<MaterialItemDetailDto> identify(long caseId,int tenant,String key){
        if(!key.matches("MAT-[0-9]{6,19}|[a-fA-F0-9-]{36}")) throw new IllegalArgumentException("Invalid identifier");
        return Optional.ofNullable(call(path(caseId)+"identify/"+key,null,MaterialItemDetailDto.class));
    }
    public List<CustodyEvent> history(long caseId,long id,int tenant,long after){
        return List.of(call(path(caseId)+id+"/history?after="+after,null,CustodyEvent[].class));
    }
    public MaterialItemDetailDto createMaterialItem(CreateMaterialItemCommand c){
        return call(path(c.caseId())+"createMaterialItem",c,MaterialItemDetailDto.class);
    }
    public MaterialItemDetailDto updateMaterialItem(UpdateMaterialItemCommand c){
        return call(path(c.caseId())+"updateMaterialItem",c,MaterialItemDetailDto.class);
    }
    public MaterialItemDetailDto changeMaterialItemLocation(ChangeMaterialItemLocationCommand c){
        return call(path(c.caseId())+"changeMaterialItemLocation",c,MaterialItemDetailDto.class);
    }
    public MaterialItemDetailDto linkMaterialItemToRequest(LinkMaterialItemToRequestCommand c){
        return call(path(c.caseId())+"linkMaterialItemToRequest",c,MaterialItemDetailDto.class);
    }
    public MaterialItemDetailDto unlinkMaterialItemFromRequest(UnlinkMaterialItemFromRequestCommand c){
        return call(path(c.caseId())+"unlinkMaterialItemFromRequest",c,MaterialItemDetailDto.class);
    }
    public MaterialItemDetailDto releaseOrReturnMaterialItem(ReleaseOrReturnMaterialItemCommand c){
        return call(path(c.caseId())+"releaseOrReturnMaterialItem",c,MaterialItemDetailDto.class);
    }
    public Receipt receive(Receive command){
        return call(path(command.item().caseId())+"receive",command,Receipt.class);
    }
    public List<RequestCount> requestCounts(long caseId,int tenant){
        return List.of(call(path(caseId)+"request-counts",null,RequestCount[].class));
    }
    public MaterialItemDetailDto transfer(Transfer c){
        return call(path(c.caseId())+"transfer",c,MaterialItemDetailDto.class);
    }
    public void softDeleteMaterialItem(SoftDeleteMaterialItemCommand c){
        call(path(c.caseId())+"softDeleteMaterialItem",c,Void.class);
    }
}
