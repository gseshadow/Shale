package com.shale.ui.services;

import com.shale.contracts.*;

import java.util.Objects;

import com.shale.contracts.CaseRecords;
import com.shale.ui.state.AppState;

public final class CaseDetailService {

    private final CaseRecords caseDao;
    private final AppState appState;

    public CaseDetailService(CaseRecords caseDao, AppState appState) {
        this.caseDao = Objects.requireNonNull(caseDao, "caseDao");
        this.appState = Objects.requireNonNull(appState, "appState");
    }

    public boolean canManageDeletedCases() {
        return appState.isAdmin() || appState.isAttorney();
    }

    public boolean canDeleteCase() {
        return canManageDeletedCases();
    }

    public boolean canRestoreCase() {
        return canManageDeletedCases();
    }

    public boolean canViewDeletedCasesInSearch() {
        return appState.isAdmin();
    }

    public boolean softDeleteCase(long caseId, Integer shaleClientId) {
        if (!canDeleteCase()) {
            throw new IllegalStateException("Only admin and attorney users can delete cases.");
        }
        return caseDao.softDeleteCase(caseId, shaleClientId);
    }

    public boolean restoreCase(long caseId, Integer shaleClientId) {
        if (!canRestoreCase()) {
            throw new IllegalStateException("Only admin and attorney users can restore cases.");
        }
        return caseDao.restoreCase(caseId, shaleClientId);
    }

    public boolean restoreCase(long caseId, Integer shaleClientId, byte[] expectedRowVer) {
        if (!canRestoreCase()) {
            throw new IllegalStateException("Only admin and attorney users can restore cases.");
        }
        return caseDao.restoreCase(caseId, shaleClientId, expectedRowVer);
    }
}
