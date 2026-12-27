package com.shale.ui.controller;

import com.shale.contracts.*;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import com.shale.contracts.EmployeeWorkspace;
import com.shale.contracts.UserRecords;
import com.shale.ui.component.DefinitionManagementResult;
import com.shale.ui.component.DefinitionManagementSession;
import com.shale.ui.component.DefinitionManagementWindow;
import javafx.stage.Window;

/** Single construction boundary for tenant User Management. */
public final class UserManagementLauncher {
    private EmployeeWorkspace remote;
    
    private final Executor executor;
    public static UserManagementLauncher authenticated(EmployeeWorkspace remote, Executor executor) {
        return new UserManagementLauncher(executor,remote);
    }
    private UserManagementLauncher(Executor executor, EmployeeWorkspace remote) {
        this.remote=Objects.requireNonNull(remote);
        
        this.executor=Objects.requireNonNull(executor);
    }
    public void open(Window owner, int tenantId, int actorUserId, Consumer<DefinitionManagementResult> onClosed) {
        DefinitionManagementSession session=new DefinitionManagementSession();
        UserManagementPane pane=new UserManagementPane(remote,executor,session.changes(),tenantId,actorUserId);
        session.show(owner,"User Management","Manage users for the current tenant.",pane.node(),
                DefinitionManagementWindow.ContentMode.FIXED,()->!pane.mutationInFlight(),pane::dispose,onClosed);
        pane.open();
    }
}
