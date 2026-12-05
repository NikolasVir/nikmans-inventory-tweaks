package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.config.ModConfigScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

@SuppressWarnings("UnstableApiUsage")
public class InventoryTweaksClientGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		context.setScreen(() -> ModConfigScreen.create(null));
		context.waitTick();
		context.runOnClient(client -> {
			if (client.gui.screen() == null) {
				throw new AssertionError("Expected ModConfigScreen to be open");
			}
		});
		context.takeScreenshot("config_screen");
		context.setScreen(() -> null);
		context.waitTick();
	}
}
