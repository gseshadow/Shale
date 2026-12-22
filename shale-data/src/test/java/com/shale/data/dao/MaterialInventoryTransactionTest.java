package com.shale.data.dao;

import com.shale.core.service.MaterialItemServicePort.*;
import com.shale.data.service.adapter.MaterialItemServiceAdapter;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercise the production adapter and transaction seam without a database or real case data. */
class MaterialInventoryTransactionTest {
    private final List<String> operations=new ArrayList<>();
    private String status="IN_FIRM_CUSTODY";
    boolean replay, inactive, missingRequest;
    String target;
    String requestStatus="REQUESTED";
    Long previous, bound;
    final java.util.List<String> actions=new java.util.ArrayList<>();
    private String failAt="";
    private final MaterialItemServiceAdapter service=new MaterialItemServiceAdapter(new MaterialItemDao(this::connection));

    private static <T> T proxy(Class<T> type,InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler));
    }

    private Connection connection(){
        return proxy(Connection.class,(object,method,args)->switch(method.getName()){
            case "getMetaData" -> throw new SQLException("No metadata");
            case "prepareStatement" -> statement((String)args[0]);
            case "commit","rollback" -> { operations.add(method.getName()); yield null; }
            case "setAutoCommit","close" -> null;
            default -> throw new AssertionError(method);
        });
    }

    private PreparedStatement statement(String sql){
        return proxy(PreparedStatement.class,(object,method,args)->{
            if(sql.contains("SET MaterialRequestId=?")&&method.getName().startsWith("set")&&args[0].equals(1))
                bound=method.getName().equals("setNull")?null:(Long)args[1];
            if(sql.contains("INSERT INTO dbo.EntityActionAuditLog")&&method.getName().equals("setString")&&args[0].equals(5))
                actions.add((String)args[1]);
            if(method.getName().equals("setString") && args[0].equals(1) && sql.contains("SET Status="))
                target=(String)args[1];
            if(method.getName().equals("execute")){
                assertTrue(sql.contains("ReceiptToken"));
                operations.add("insert");
                if(failAt.equals("insert"))throw new SQLException("Trigger failure");
                return true;
            }
            if(method.getName().equals("getResultSet"))return result(sql);
            if(method.getName().startsWith("set") || method.getName().equals("close")) return null;
            if(method.getName().equals("executeQuery")){
                if(sql.contains("FROM dbo.MaterialItems") && !operations.contains("commit")) assertTrue(sql.contains("UPDLOCK,HOLDLOCK"));
                if(sql.contains("INSERT dbo.MaterialRequestUpdates"))operations.add("history");
                return result(sql);
            }
            if(!method.getName().equals("executeUpdate")) throw new AssertionError(method);
            String op=sql.contains("UPDATE dbo.MaterialRequests")?"fulfill":
                sql.contains("CaseTimelineEvents")?"timeline":sql.contains("INSERT INTO dbo.AuditLog")?"phi":
                sql.contains("UPDATE dbo.MaterialItems")?"item":sql.contains("UPDATE dbo.Cases")?"case":
                sql.contains("INSERT INTO dbo.EntityActionAuditLog")?"audit":"unexpected";
            operations.add(op);
            if(op.equals(failAt)) throw new SQLException("Synthetic failure");
            return 1;
        });
    }

    private ResultSet result(String sql){
        return proxy(ResultSet.class,(object,method,args)->switch(method.getName()){
            case "next" -> sql.contains("ReceiptToken") && sql.contains("SELECT Id,CaseId") ? replay :
                !(missingRequest && sql.contains("FROM dbo.MaterialRequests WITH"));
            case "wasNull" -> false;
            case "getBoolean" -> args[0].equals("IsActive") || (sql.contains("RequestStatuses") && args[0].equals(2) && !inactive);
            case "getInt" -> 7;
            case "getLong" -> 8L;
            case "getString" -> sql.contains("SELECT Status,RowVer")?requestStatus:sql.contains("RequestStatuses")?"Tenant label":switch(args[0].toString()){
                case "PublicId" -> "00000000-0000-0000-0000-000000000001";
                case "CustodyStatus" -> status;
                default -> null;
            };
            case "getBytes" -> new byte[8];
            case "getTimestamp" -> Timestamp.valueOf("2026-01-01 00:00:00");
            case "getObject" -> args[0].equals("MaterialRequestId")?previous:sql.contains("ReceiptToken") ? 8L : null;
            case "close","getDate" -> null;
            default -> throw new AssertionError(method);
        });
    }

    @Test void materialTypeIsIndependentOnCreate(){
        for(int type:List.of(7,13)){
            service.receive(receive(8L,FulfillmentChoice.UNCHANGED,type));
        }
        assertEquals(2,Collections.frequency(operations,"insert"));
        assertFalse(operations.contains("fulfill"));
    }

    private Receive receive(Long request,FulfillmentChoice choice){
        return receive(request,choice,7);
    }
    private Receive receive(Long request,FulfillmentChoice choice,int type){
        return new Receive(new CreateMaterialItemCommand(7,2,8,request,type,"PAPER","Synthetic",
            null,null,null,null,2,null,null,null,null,null,null,null,null,null,null,null),
            UUID.randomUUID(),new byte[8],choice);
    }

    @Test void independentAndDefaultReceiptsNeverChangeRequest(){
        service.receive(receive(null,null));
        service.receive(receive(8L,FulfillmentChoice.UNCHANGED));
        assertEquals(2,Collections.frequency(operations,"commit"));
        assertFalse(operations.contains("fulfill"));
        assertThrows(IllegalArgumentException.class,()->receive(null,FulfillmentChoice.PARTIAL));
    }

    @Test void canonicalFulfillmentAndReplay(){
        var command=receive(8L,FulfillmentChoice.PARTIAL);
        assertFalse(service.receive(command).replayed());
        assertEquals("PARTIALLY_RECEIVED",target);
        assertTrue(operations.containsAll(List.of("history","timeline","phi","audit","commit")));
        replay=true;
        assertTrue(service.receive(command).replayed());
        assertEquals(1,Collections.frequency(operations,"insert"));
        replay=false;
        service.receive(receive(8L,FulfillmentChoice.FULFILLED));
        assertEquals("FULLY_RECEIVED",target);
    }

    @Test void staleRequestCannotChangeFulfillment(){
        var command=receive(8L,FulfillmentChoice.FULFILLED);
        var stale=new Receive(command.item(),command.token(),new byte[]{1,0,0,0,0,0,0,0},command.choice());
        assertThrows(IllegalStateException.class,()->service.receive(stale));
        assertEquals(List.of("rollback"),operations);
    }
    @Test void unavailableOrWrongCaseRequestsNeverInsert(){
        missingRequest=true;
        assertThrows(IllegalArgumentException.class,()->service.receive(receive(8L,FulfillmentChoice.UNCHANGED)));
        missingRequest=false;inactive=true;
        assertThrows(IllegalArgumentException.class,()->service.receive(receive(8L,FulfillmentChoice.PARTIAL)));
        assertEquals(List.of("rollback","rollback"),operations);
    }

    @Test void fulfillmentAndInventoryFailTogether(){
        for(String point:List.of("fulfill","timeline","audit","insert","phi")){
            operations.clear();failAt=point;
            assertThrows(RuntimeException.class,()->service.receive(receive(8L,FulfillmentChoice.FULFILLED)),point);
            assertTrue(operations.contains(point),point);
            assertFalse(operations.contains("commit"));
            assertEquals("rollback",operations.getLast());
        }
    }

    private UpdateMaterialItemCommand update(RequestAssociation change){
        return new UpdateMaterialItemCommand(7,2,8,8,7,"PAPER","Changed",null,null,null,"Clinic",
            null,null,"COMPLETE",1,null,null,null,new byte[8],"COPY",change);
    }

    @Test void metadataAndLinkShareOneWriteAndAuditOnlyRealChanges(){
        service.updateMaterialItem(update(new RequestAssociation(11L)));
        assertEquals(11L,bound);
        assertEquals(List.of("LINKED","UPDATED"),actions);
        assertEquals(1,java.util.Collections.frequency(operations,"item"));
        previous=11L;actions.clear();bound=null;
        service.updateMaterialItem(update(null));
        assertEquals(11L,bound);
        service.updateMaterialItem(update(new RequestAssociation(11L)));
        assertEquals(List.of("UPDATED","UPDATED"),actions);
        actions.clear();
        service.updateMaterialItem(update(new RequestAssociation(12L)));
        assertEquals(12L,bound);
        assertEquals(List.of("UNLINKED","LINKED","UPDATED"),actions);
        actions.clear();
        service.updateMaterialItem(update(new RequestAssociation(null)));
        assertNull(bound);
        assertEquals(List.of("UNLINKED","UPDATED"),actions);
    }

    @Test void linkRequiresCurrentVersionAndSessionTenant(){
        assertThrows(IllegalStateException.class,()->service.linkMaterialItemToRequest(
            new LinkMaterialItemToRequestCommand(9,2,8,8,12L,new byte[8])));
        assertThrows(IllegalStateException.class,()->service.linkMaterialItemToRequest(
            new LinkMaterialItemToRequestCommand(7,2,8,8,12L,new byte[]{1})));
        assertEquals(List.of("rollback"),operations);
        assertTrue(actions.isEmpty());
    }

    @Test void associationFailureRollsBackMetadata(){
        missingRequest=true;
        assertThrows(IllegalArgumentException.class,()->service.updateMaterialItem(update(new RequestAssociation(11L))));
        assertEquals(List.of("rollback"),operations);
        missingRequest=false;failAt="audit";
        assertThrows(IllegalStateException.class,()->service.updateMaterialItem(update(new RequestAssociation(11L))));
        assertTrue(operations.contains("item"));
        assertFalse(operations.contains("commit"));
        assertEquals("rollback",operations.getLast());
    }

    @Test void returnedMaterialsCanBeReassignedWithoutDuplicateOrFulfillment(){
        previous=11L;status="RETURNED";
        var command=new LinkMaterialItemToRequestCommand(7,2,8,8,12L,new byte[8]);
        service.linkMaterialItemToRequest(command);
        assertEquals(List.of("UNLINKED","LINKED"),actions);
        assertFalse(operations.contains("fulfill"));
        assertFalse(operations.contains("insert"));
        previous=12L;
        assertThrows(IllegalArgumentException.class,()->service.linkMaterialItemToRequest(command));
        assertEquals(2,actions.size());
    }

    @Test void terminalAndCustomRequestsAcceptAssociationWithoutTransition(){
        for(String state:List.of("COMPLETED","FULLY_RECEIVED","CLOSED","CANCELLED","TENANT_REVIEW")){
            requestStatus=state;
            service.receive(receive(8L,FulfillmentChoice.UNCHANGED));
            if(!state.equals("TENANT_REVIEW"))
                assertThrows(IllegalStateException.class,()->service.receive(receive(8L,FulfillmentChoice.PARTIAL)));
        }
        assertFalse(operations.contains("fulfill"));
        assertEquals(5,java.util.Collections.frequency(operations,"insert"));
    }

    private Transfer checkout(int tenant,byte[] version){
        return new Transfer(tenant,2,3,8,"CHECKED_OUT",7,null,null,null,null,null,version);
    }

    @Test void sessionMismatchAndStaleVersionPreventMutation(){
        assertThrows(IllegalStateException.class,()->service.transfer(checkout(9,new byte[8])));
        assertTrue(operations.isEmpty());
        assertThrows(IllegalStateException.class,()->service.transfer(checkout(7,new byte[]{1})));
        assertEquals(List.of("rollback"),operations);
    }

    @Test void triggerFailureRollsBackBeforeCaseTouch(){
        failAt="item";
        assertThrows(IllegalStateException.class,()->service.transfer(checkout(7,new byte[8])));
        assertEquals(List.of("item","rollback"),operations);
    }

    @Test void entityAuditFailureRollsBackMutationAndCaseTouch(){
        failAt="audit";
        assertThrows(IllegalStateException.class,()->service.transfer(checkout(7,new byte[8])));
        assertEquals(List.of("item","case","audit","rollback"),operations);
    }

    @Test void checkoutCommitsOnlyAfterAudit(){
        service.transfer(checkout(7,new byte[8]));
        assertEquals(List.of("item","case","audit","commit"),operations);
    }

    @Test void terminalStateCannotBeCheckedOut(){
        status="DESTROYED";
        assertThrows(IllegalArgumentException.class,()->service.transfer(checkout(7,new byte[8])));
        assertEquals(List.of("rollback"),operations);
    }
}
