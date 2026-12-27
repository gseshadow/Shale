package com.shale.ui.controller;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;

final class CaseMaterialsPhase4UiContractTest {
  private static String read(String p){ try { return Files.readString(Path.of(p)); } catch(Exception e){ throw new RuntimeException(e);} }
  private static final String CTRL = read("src/main/java/com/shale/ui/controller/CaseController.java");
  private static final String FXML = read("src/main/resources/fxml/case.fxml");
  private static final String MAT = read("src/main/java/com/shale/ui/controller/CaseMaterialsTabController.java");

  @Test void requestsRemainInTabOrderWithMaterialsAdjacent() {
    assertEquals(java.util.List.of("Overview", "Details", "Case Updates", "Parties", "Tasks", "Calendar", "Dates", "Requests", "Materials", "Links", "Timeline"),
        CaseController.sectionOrderForTesting());
    assertTrue(CTRL.contains("case \"Requests\" -> showRequestsTab();"));
    assertFalse(CTRL.contains("case \"Case Materials\""));
    assertTrue(CTRL.contains("showMaterialsTab"));
    assertTrue(FXML.contains("fx:id=\"caseCalendarTabPane\""));
    assertTrue(FXML.contains("fx:id=\"caseRequestsTabPane\""));
    assertTrue(FXML.contains("fx:id=\"caseMaterialsTabPane\""));
    assertTrue(FXML.contains("fx:id=\"caseMaterialsContentHost\""));
    assertTrue(FXML.contains("fx:id=\"caseLinksTabPane\""));
  }

  @Test void eachTabHasIndependentControllerAndLoadFailureMessaging() {
    assertTrue(MAT.contains("final class CaseMaterialRequestsTabController"));
    assertTrue(MAT.contains("final class CaseMaterialItemsTabController"));
    assertTrue(MAT.contains("case-material-requests-worker"));
    assertTrue(read("src/main/java/com/shale/ui/controller/MaterialWindows.java").contains("case-material-items-worker"));
    assertTrue(MAT.contains("Material requests could not be loaded."));
    assertTrue(MAT.contains("Case materials could not be loaded."));
    assertTrue(MAT.contains("LOG.warn"));
    assertTrue(MAT.contains("listMaterialRequests(cid,tid,include)"));
    assertTrue(MAT.contains("listMaterialItems(cid,tenant)"));
    assertFalse(MAT.contains("The materials change could not be completed"));
  }

  @Test void caseMaterialsPrimaryLoadIsDecoupledFromRequestChoices() {
    String refresh = MAT.substring(MAT.indexOf("void refreshItems()"), MAT.indexOf("void renderItems()"));
    assertTrue(refresh.contains("listMaterialItems(cid,tenant)"));
    assertFalse(refresh.contains("listMaterialRequests"));
    assertTrue(MAT.contains("requests.listMaterialRequests(cid,tenant)"));
    assertTrue(MAT.contains("new Lookup<>(this::allRequests"));
    assertTrue(read("src/main/java/com/shale/ui/controller/MaterialWindows.java").contains("Could not load this window"));
  }

  @Test void requestTabSupportsEditableRequestsWhileCaseMaterialsStillUseItemForms() {
    String requestController = MAT.substring(MAT.indexOf("final class CaseMaterialRequestsTabController"), MAT.indexOf("final class CaseMaterialItemsTabController"));
    assertTrue(requestController.contains("semanticButton(ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD, \"New Request\",null)"));
    assertFalse(requestController.contains("ButtonType(\"Edit\")"));
    assertFalse(requestController.contains("openEditor"));
    assertTrue(requestController.contains("createMaterialRequest"));
    assertTrue(requestController.contains("updateMaterialRequest"));
    assertFalse(MAT.contains("final class MaterialRequestForm"));
    assertTrue(requestController.contains("listMaterialRequests(cid,tid,include)"));
    assertTrue(requestController.contains("svc.getMaterialRequest(capturedCase,requestId,capturedTenant,capturedActor)"));
    assertFalse(requestController.contains("ButtonType.CLOSE"));
    assertTrue(MAT.contains("void receipt("));
    assertTrue(MAT.contains("CreateMaterialItemCommand"));
    assertTrue(MAT.contains("Material Type *"));
    assertTrue(MAT.contains("Associated Request"));
    assertTrue(MAT.contains("External link"));
    assertTrue(MAT.contains("Storage location"));
    assertFalse(MAT.contains("setTitle(\"Confirmation\")"));
  }


  @Test void requestTabNewRequestActionIsHeaderStyledAndCreatesThroughService() {
    String requestController = MAT.substring(MAT.indexOf("final class CaseMaterialRequestsTabController"), MAT.indexOf("final class CaseMaterialItemsTabController"));
    String materialsUi = MAT.substring(MAT.indexOf("final class MaterialsUi"));
    int headerAction = requestController.indexOf("Button newRequestButton=semanticButton(ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD, \"New Request\",null)");
    int rootSection = requestController.indexOf("section(title,newRequestButton,status,list)");
    int listCreation = requestController.indexOf("list=new VBox(10)");
    assertTrue(headerAction >= 0);
    assertTrue(rootSection > headerAction);
    assertTrue(listCreation >= 0 && headerAction > listCreation);
    assertTrue(requestController.contains("newRequestButton.setOnAction(e->openNewRequestWindow())"));
    assertTrue(materialsUi.contains("ActionButtonFactory.primary(s,null)"));
    assertTrue(requestController.contains("AppDialogs.createModalStage(owner.get(),\"New Request\")"));
    assertTrue(requestController.contains("AppDialogs.createSecondaryWindowShell(stage,\"New Request\",stage::close,body)"));
    assertTrue(requestController.contains("private void openNewRequestWindow()"));
    String placeholder = requestController.substring(requestController.indexOf("private void openNewRequestWindow()"), requestController.indexOf("private void openDetail"));
    assertTrue(placeholder.contains("VBox body=newRequestBody(stage)"));
    assertTrue(placeholder.contains("TextField titleField=new TextField()"));
    assertTrue(placeholder.contains("titleField.setPromptText(\"New Request\")"));
    assertFalse(placeholder.contains("MaterialRequestForm"));
    assertTrue(placeholder.contains("add(fields,1,\"Requested From *:\",requestedFromBox)"));
    assertTrue(placeholder.contains("TextArea description=new TextArea()"));
    assertTrue(placeholder.contains("ColorCodedComboBox<MaterialTypeDto> materialType"));
    assertFalse(placeholder.contains("new ComboBox<MaterialTypeDto>"));
    assertTrue(placeholder.contains("ChoiceBox<String> followUpInterval"));
    assertTrue(placeholder.contains("\"Request Date:\",requestDate"));
    assertTrue(placeholder.contains("\"Due Date:\",dueDate"));
    assertTrue(placeholder.contains("\"Requested Date Start:\",requestedRangeStart"));
    assertTrue(placeholder.contains("\"Requested Date End:\",requestedRangeEnd"));
    assertFalse(placeholder.contains("Requested At:"));
    assertFalse(placeholder.contains("Due At:"));
    assertFalse(placeholder.contains("Next Follow-up At:"));
    assertFalse(placeholder.contains("ButtonType.OK"));
    assertTrue(requestController.contains("CreateMaterialRequestCommand"));
    assertTrue(requestController.contains("semanticButton(ControlStyles.Purpose.PRIMARY, ControlStyles.Size.STANDARD, \"Save\",null)"));
    assertTrue(requestController.contains("createMaterialRequest"));
    assertTrue(requestController.contains("updateMaterialRequest"));
    assertFalse(MAT.contains("final class MaterialRequestForm"));
  }
  @Test void newRequestRequestedFromUsesSharedPartyEntityChooserWithoutCasePartyMutation() {
    String requestController = MAT.substring(MAT.indexOf("final class CaseMaterialRequestsTabController"), MAT.indexOf("final class CaseMaterialItemsTabController"));
    String dialog = read("src/main/java/com/shale/ui/controller/support/RequestedFromWorkflowDialog.java");
    String body = requestController.substring(requestController.indexOf("VBox newRequestBody"), requestController.indexOf("private void loadNewRequestLookups"));
    assertTrue(body.contains("add(fields,1,\"Requested From *:\",requestedFromBox)"));
    assertTrue(body.contains("semanticButton(ControlStyles.Purpose.SECONDARY, ControlStyles.Size.STANDARD, \"Add\",null)"));
    assertTrue(body.contains("requestedFromAction.setText(v==null?\"Add\":\"Change\")"));
    assertTrue(body.contains("semanticButton(ControlStyles.Purpose.GHOST, ControlStyles.Size.SMALL, \"Remove\",null)"));
    assertTrue(body.contains("AtomicReference<RequestedFromSelection>"));
    assertTrue(requestController.contains("record RequestedFromSelection(String entityType, Long entityId, String label, ContactCardFactory.ContactCardModel contactModel, OrganizationCardFactory.OrganizationCardModel organizationModel)"));
    assertTrue(body.contains("contactCards.create(v.contactModel(),ContactCardFactory.Variant.MINI)"));
    assertTrue(body.contains("organizationCards.create(v.organizationModel(),OrganizationCardFactory.Variant.MINI)"));
    assertTrue(body.contains("showRequestedFromChooser(stage)"));
    assertTrue(requestController.contains("RequestedFromWorkflowDialog.show"));
    assertTrue(requestController.contains("caseDao.findSelectableContactsForTenant()"));
    assertTrue(requestController.contains("caseDao.findSelectableOrganizationsForTenant()"));
    assertTrue(requestController.contains("contactDao.createContact(new ContactRecords.CreateContactRequest"));
    assertTrue(requestController.contains("organizationDao.create(new OrganizationRows.OrganizationCreateRequest"));
    assertFalse(requestController.contains("caseDao.addCaseParty"));
    assertTrue(requestController.contains("createMaterialRequest"));
    assertTrue(requestController.contains("updateMaterialRequest"));
    assertFalse(MAT.contains("final class MaterialRequestForm"));
    assertTrue(dialog.contains("public record Selection"));
    assertTrue(dialog.contains("public static Selection show"));
    assertTrue(dialog.contains("Select Existing or Create New"));
    assertTrue(dialog.contains("Contact or Organization"));
  }



  @Test void itemDetailsAndExplicitItemOperationsRemainSeparated() {
    for (String command : new String[]{"UpdateMaterialItemCommand","ChangeMaterialItemLocationCommand","LinkMaterialItemToRequestCommand","UnlinkMaterialItemFromRequestCommand","ReleaseOrReturnMaterialItemCommand","SoftDeleteMaterialItemCommand"}) assertTrue(MAT.contains(command), command);
    assertTrue(MAT.contains("Edit Material"));
    assertTrue(MAT.contains("Change request"));
    assertTrue(MAT.contains("Move Material"));
    assertTrue(MAT.contains("Record destruction"));
    assertTrue(MAT.contains("d.rowVer()"));
    assertTrue(MAT.contains("item.rowVer()"));
  }

  @Test void scopeGuardsNoForbiddenWork() {
    assertFalse(MAT.contains("FileChooser"));
    assertFalse(MAT.toLowerCase().contains("download action"));
    assertFalse(MAT.toLowerCase().contains("ocr action"));
    assertFalse(MAT.contains("CREATE TABLE"));
    assertFalse(MAT.contains("DELETE FROM dbo.MaterialRequestFollowUps"));
    assertFalse(MAT.contains("UPDATE dbo.MaterialRequestFollowUps"));
    assertFalse(MAT.toLowerCase().contains("timeline"));
  }
}
