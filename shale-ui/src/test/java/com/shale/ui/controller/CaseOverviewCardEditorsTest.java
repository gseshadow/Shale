package com.shale.ui.controller;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CaseOverviewCardEditorsTest {
    private static final Path SOURCE = Path.of("src/main/java/com/shale/ui/controller/CaseController.java");

    @Test
    void fourOverviewEditorsReuseSharedSelectionFieldAndMiniFactoriesByIdentity() throws Exception {
        String source = Files.readString(SOURCE);
        String editors = source.substring(source.indexOf("private void onEditStatusField()"),
                source.indexOf("private boolean ensureTenantAndCaseForFieldDialog"));

        assertTrue(editors.contains("UserSelectionField<T> selector"));
        assertFalse(editors.contains("ChoiceBox<String>"));
        assertTrue(editors.contains("PracticeAreaCardFactory.Variant.MINI"));
        assertTrue(editors.contains("PracticeAreaSelector.showPicker"),
                "Practice Area changes must reuse the same typed card picker as New Intake");
        assertTrue(editors.contains("savePracticeAreaField(v.id())"),
                "Practice Area persistence remains owned by the existing save workflow");
        assertTrue(editors.contains("StatusCardFactory.Variant.MINI"));
        assertTrue(editors.contains("CaseStatusSelector.showPicker"),
                "Case Status changes must reuse the typed card picker used by New Intake");
        assertTrue(editors.contains("saveStatusField(v.id())"));
        assertTrue(editors.contains("Variant.MINI"));
        assertTrue(editors.contains("CaseRecords.StatusRow::id"));
        assertTrue(editors.contains("CaseRecords.PracticeAreaRow::id"));
        assertTrue(editors.contains("CaseRecords.UserRow::id"));
        assertTrue(editors.contains("caseDao.listAttorneysForTenant"));
        assertTrue(editors.contains("caseDao.listUsersForTenant"));
        assertTrue(editors.contains("ControlStyles.Purpose.PRIMARY"));
        assertTrue(editors.contains("ControlStyles.Purpose.SECONDARY"));
        assertTrue(editors.contains("ControlStyles.Purpose.GHOST"));
        assertTrue(editors.contains("this::removePrimaryLegalAssistantField"));
        assertTrue(editors.contains("picker.setResultConverter(buttonType -> null)"),
                "picker shell dismissal must never leak ButtonType as a typed selection");
    }

    @Test
    void currentPersistedValuesAreSynthesizedWhenFilteredFromCandidates() throws Exception {
        String source = Files.readString(SOURCE);
        String editors = source.substring(source.indexOf("private void onEditStatusField()"),
                source.indexOf("private boolean ensureTenantAndCaseForFieldDialog"));
        assertTrue(editors.contains("orElse(new CaseRecords.StatusRow"));
        assertTrue(editors.contains("orElse(new CaseRecords.PracticeAreaRow"));
        assertTrue(editors.contains("orElse(new CaseRecords.UserRow"));
        assertFalse(editors.contains("select(0)"), "a missing persisted value must not select the first option");
    }

    @Test void rolelessParticipantDoesNotExposeTheJdbcNullSentinel() throws Exception {
        var method=CaseController.class.getDeclaredMethod("toPartyRoleLabel",String.class,long.class);
        method.setAccessible(true);
        var controller=new CaseController();
        assertEquals("No roles assigned",method.invoke(controller,null,0L));
        assertEquals("Role 17",method.invoke(controller,null,17L));
    }
}
