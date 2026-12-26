package com.shale.desktop.session;

import com.shale.core.service.MaterialItemServicePort.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MaterialInventoryClientTest {
    @Test void closedDocumentCannotSend() {
        var session=new ApiSession(java.net.URI.create("http://127.0.0.1:8080"),java.util.UUID.randomUUID());
        var closed=new MaterialInventoryClient(session,()->false,()->{});
        var failure=assertThrows(IllegalStateException.class,()->closed.selections(31,7,4,0));
        org.junit.jupiter.api.Assertions.assertEquals("Document closed.",failure.getMessage());
    }

    @Test void activeLocationsUseCaseScopedBearerSession() throws Exception {
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var session=new DesktopServerSession();
        session.install(new DesktopServerSession.Credential("synthetic",java.util.UUID.randomUUID(),
            java.util.UUID.randomUUID(),java.time.Instant.now().plusSeconds(60)));
        server.createContext("/api/cases/31/materials/locations",exchange->{
            boolean valid="Bearer synthetic".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                && "offset=100".equals(exchange.getRequestURI().getQuery());
            byte[] response=MaterialInventoryClient.JSON.toJson(java.util.List.of(
                new Location(9,"Archive",null,null,"BOTH",0,true,new byte[8]))).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(valid?200:403,response.length);
            try(var out=exchange.getResponseBody()){out.write(response);}
        });
        server.start();
        try{
            var client=new MaterialInventoryClient("http://127.0.0.1:"+server.getAddress().getPort(),session);
            assertEquals("Archive",client.selections(31,7,4,100).getFirst().name());
            session.clear();
            assertThrows(java.util.NoSuchElementException.class,()->client.selections(31,7,4,100));
        }finally{server.stop(0);}
    }

    @Test void omittedClearAndReplaceHaveDistinctWireShapes(){
        var json=MaterialInventoryClient.JSON;
        var old=json.fromJson("{\"materialItemId\":7}",UpdateMaterialItemCommand.class);
        assertNull(old.association());
        for(Long id:java.util.Arrays.asList(null,17L)){
            var command=new UpdateMaterialItemCommand(1,2,3,7,4,"PAPER","Synthetic",null,null,null,"Clinic",
                null,null,"UNKNOWN",1,null,null,null,new byte[8],"COPY",new RequestAssociation(id));
            var decoded=json.fromJson(json.toJson(command),UpdateMaterialItemCommand.class);
            assertEquals(command.association(),decoded.association());
        }
    }

    @Test void staleWriteTokenAndReturnDateSurviveDesktopJson(){
        var command=new Transfer(1,2,3,4,"CHECKED_OUT",5,null,null,null,LocalDate.of(2030,1,1),null,new byte[]{1,2,3});
        var json=MaterialInventoryClient.JSON.toJson(command);
        assertTrue(json.contains("AQID"),"Server expects Base64 RowVer");
        assertTrue(json.contains("2030-01-01"));
        var decoded=MaterialInventoryClient.JSON.fromJson(json,Transfer.class);
        assertArrayEquals(command.version(),decoded.version());
        assertEquals(command.expectedReturn(),decoded.expectedReturn());
    }
}
