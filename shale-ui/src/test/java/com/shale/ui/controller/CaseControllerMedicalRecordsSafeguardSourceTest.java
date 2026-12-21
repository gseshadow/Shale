package com.shale.ui.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

final class CaseControllerMedicalRecordsSafeguardSourceTest {
    @Test
    void savingCaseUpdatesDoesNotInferMedicalRecordStatus() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/CaseController.java"));
        assertFalse(source.contains("MedicalRecordRequestKeywordMatcher")
                        || source.contains("MedicalRecordsRequestedCaseUpdateSafeguard")
                        || source.contains("This update appears to mention medical records"),
                "Saving a case update must not scan the note or prompt for medical records");
        assertFalse(source.contains("markMedicalRecordsRequested("),
                "Saving a note must not independently mark records requested");
    }

    @Test
    void recordsRequestedRemainsManuallyEditable() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/shale/ui/controller/CaseController.java"));
        assertTrue(source.contains("captureNullableBoolean(detMedicalRecordsRequestedEditor)"),
                "Case Details must still capture the manual records requested selection");
    }
}
