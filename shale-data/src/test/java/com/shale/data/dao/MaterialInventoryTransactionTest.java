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
                !(missingRequest && sql.contains("SELECT Status,RowVer"));
            case "wasNull" -> false;
            case "getBoolean" -> args[0].equals("IsActive") || (sql.contains("RequestStatuses") && args[0].equals(2) && !inactive);
            case "getInt" -> 7;
            case "getLong" -> 8L;
            case "getString" -> sql.contains("SELECT Status,RowVer")?"REQUESTED":sql.contains("RequestStatuses")?"Tenant label":switch(args[0].toString()){
                case "PublicId" -> "00000000-0000-0000-0000-000000000001";
                case "CustodyStatus" -> status;
                default -> null;
            };
            case "getBytes" -> new byte[8];
            case "getTimestamp" -> Timestamp.valueOf("2026-01-01 00:00:00");
            case "getObject" -> sql.contains("ReceiptToken") ? 8L : null;
            case "close","getDate" -> null;
            default -> throw new AssertionError(method);
        });
    }

    private Receive receive(Long request,FulfillmentChoice choice){
        return new Receive(new CreateMaterialItemCommand(7,2,8,request,7,"PAPER","Synthetic",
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
