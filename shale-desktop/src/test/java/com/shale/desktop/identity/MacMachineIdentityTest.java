package com.shale.desktop.identity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class MacMachineIdentityTest {
	@TempDir Path root;

	@Test void preservedIdentityNeedsNoWritableLock() throws Exception {
		Path id = root.resolve("machine-id");
		UUID original = UUID.randomUUID();
		Files.writeString(id, original + "\n");
		Files.createDirectory(root.resolve("machine-id.lock"));
		for (int i = 0; i < 2; i++) {
			assertEquals(original, FileMachineIdentityStore.macStore(id)
					.getOrCreate(() -> fail("unexpected rotation")).machineId());
		}
	}

	@Test void writableFirstUseConvergesWithLegacyReader() throws Exception {
		Path id = root.resolve("Shale/machine-id");
		var first = FileMachineIdentityStore.macStore(id).getOrCreate(UUID::randomUUID);
		assertEquals(first.machineId(), new FileMachineIdentityStore(id).getOrCreate(UUID::randomUUID).machineId());
	}

	@Test void inaccessibleParentDoesNotYieldAlternateIdentity() throws Exception {
		Path file = Files.createFile(root.resolve("blocked"));
		assertThrows(IOException.class, () -> FileMachineIdentityStore.macStore(file.resolve("machine-id"))
				.getOrCreate(UUID::randomUUID));
	}
}
