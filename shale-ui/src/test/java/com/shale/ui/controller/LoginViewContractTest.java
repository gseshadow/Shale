package com.shale.ui.controller;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

final class LoginViewContractTest {
    private static final Path FXML = Path.of("src/main/resources/fxml/login.fxml");
    private static final Path CONTROLLER = Path.of("src/main/java/com/shale/ui/controller/LoginController.java");

    @Test
    void loginResourceKeepsApprovedCopyAndFunctionalStayLoggedInControl() throws Exception {
        var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(FXML.toFile());
        assertTrue(document.getDocumentElement().getTagName().endsWith("StackPane"),
                "login resource must retain one parseable root");
        String fxml = Files.readString(FXML);

        assertTrue(fxml.contains("text=\"Your practice.\"") && fxml.contains("text=\"In order.\""),
                "approved two-line login headline must remain exact");
        assertTrue(fxml.contains("Cases, tasks, and your team. Together in Shale."),
                "approved login subtitle must remain exact");
        assertTrue(fxml.contains("Welcome back") && fxml.contains("Sign in to your workspace."),
                "the sign-in card must retain its approved hierarchy");
        assertTrue(fxml.contains("Only on your personal device.") && !fxml.contains("Coming soon"),
                "persistent-session copy must retain the device warning without placeholder text");
        assertTrue(fxml.contains("fx:id=\"stayLoggedInCheckBox\"") && !fxml.contains("disable=\"true\""),
                "Stay logged in must be available and unchecked by default");
        // The login-supporting-text CSS class is presentation, not a help destination.
        var controls = document.getElementsByTagName("*");
        for (int i = 0; i < controls.getLength(); i++) {
            Element control = (Element) controls.item(i);
            for (String key : new String[]{"text", "fx:id", "onAction", "accessibleText", "url"}) {
                String value = control.getAttribute(key).toLowerCase(java.util.Locale.ROOT);
                assertFalse(value.contains("forgot") || value.contains("support"),
                        "login must not offer an unimplemented help destination");
            }
        }

		assertTrue(fxml.contains("maxWidth=\"1220\"") && count(fxml, "maxHeight=\"-Infinity\"") == 3,
				"the centered composition and content-sized card must remain bounded");
		assertFalse(fxml.contains("USE_PREF_SIZE"),
				"Region sizing attributes must use numeric values that FXMLLoader can coerce to double");
		for (String attribute : new String[] {
				"minWidth", "prefWidth", "maxWidth", "minHeight", "prefHeight", "maxHeight" }) {
			var elements = document.getElementsByTagName("*");
			for (int index = 0; index < elements.getLength(); index++) {
				Element element = (Element) elements.item(index);
				if (element.hasAttribute(attribute)) {
					assertDoesNotThrow(() -> Double.parseDouble(element.getAttribute(attribute)),
							() -> attribute + " must be a numeric JavaFX Region size on " + element.getTagName());
				}
			}
		}
		assertTrue(fxml.contains("prefWidth=\"540\"") && fxml.contains("prefHeight=\"310\""),
				"the illustration must retain an explicit bounded desktop size");
		assertTrue(fxml.contains("minHeight=\"252\"") && fxml.contains("maxHeight=\"252\""),
				"decorative cards must not inherit unbounded parent height");
		assertTrue(fxml.contains("fx:id=\"loginViewport\" alignment=\"CENTER\"")
				&& fxml.contains("fx:id=\"loginContent\"") && fxml.contains("minHeight=\"0\""),
				"a full-height outer viewport must center the shrinkable, content-height composition");
    }

	private static int count(String value, String target) {
		return (value.length() - value.replace(target, "").length()) / target.length();
	}

    @Test
    void controllerPreservesLoginInteractionAndAnimationLifecycle() throws Exception {
        String source = Files.readString(CONTROLLER).replace("\r\n", "\n");

        assertTrue(source.contains("bindBidirectional(visiblePasswordField.textProperty())"),
                "password reveal must preserve a single entered value");
        assertTrue(source.contains("selectRange(anchor, caret)"),
                "password reveal must restore the selection and caret");
        assertTrue(source.contains("authenticationInProgress.compareAndSet(false, true)"),
                "authentication must reject duplicate submissions");
        assertTrue(source.contains("Boolean.getBoolean(\"shale.ui.reduceMotion\")"),
                "login motion must support the application reduced-motion override");
        assertTrue(source.contains("public void dispose()") && source.contains("backgroundAnimation.stop()"),
                "view-owned background motion must stop when the login view is disposed");
		assertTrue(source.contains("loginRoot.heightProperty().addListener")
				&& source.contains("loginIllustration.setManaged(showBranding && showIllustration)"),
				"responsive layout must consider height and remove decoration before form usability");
    }
}
