package com.shale.data.dao;

import com.shale.core.service.MaterialItemServicePort.Transfer;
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
    private String failAt="";
    private final MaterialItemServiceAdapter service=new MaterialItemServiceAdapter(new MaterialItemDao(this::connection));

    private static <T> T proxy(Class<T> type,InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler));
    }

    private Connection connection(){
        return proxy(Connection.class,(object,method,args)->switch(method.getName()){
            case "prepareStatement" -> statement((String)args[0]);
            case "commit","rollback" -> { operations.add(method.getName()); yield null; }
            case "setAutoCommit","close" -> null;
            default -> throw new AssertionError(method);
        });
    }

    private PreparedStatement statement(String sql){
        return proxy(PreparedStatement.class,(object,method,args)->{
            if(method.getName().startsWith("set") || method.getName().equals("close")) return null;
            if(method.getName().equals("executeQuery")){
                if(sql.contains("FROM dbo.MaterialItems") && !operations.contains("commit")) assertTrue(sql.contains("UPDLOCK,HOLDLOCK"));
                return result();
            }
            if(!method.getName().equals("executeUpdate")) throw new AssertionError(method);
            String op=sql.contains("UPDATE dbo.MaterialItems")?"item":sql.contains("UPDATE dbo.Cases")?"case":
                sql.contains("INSERT INTO dbo.EntityActionAuditLog")?"audit":"unexpected";
            operations.add(op);
            if(op.equals(failAt)) throw new SQLException("Synthetic failure");
            return 1;
        });
    }

    private ResultSet result(){
        return proxy(ResultSet.class,(object,method,args)->switch(method.getName()){
            case "next" -> true;
            case "getInt" -> 7;
            case "getLong" -> 8L;
            case "getString" -> switch(args[0].toString()){
                case "PublicId" -> "00000000-0000-0000-0000-000000000001";
                case "CustodyStatus" -> status;
                default -> null;
            };
            case "getBytes" -> new byte[8];
            case "close","getDate","getTimestamp","getObject" -> null;
            default -> throw new AssertionError(method);
        });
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
