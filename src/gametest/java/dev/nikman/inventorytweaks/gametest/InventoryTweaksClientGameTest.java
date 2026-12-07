package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.config.ModConfigScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

@SuppressWarnings("UnstableApiUsage")
public class InventoryTweaksClientGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		testConfigScreen(context);

		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			WorkstationGameTests.runAll(context, singleplayer);
			SortGameTests.runAll(context, singleplayer);
			PickBlockGameTests.runAll(context, singleplayer);
			AutoRefillGameTests.runAll(context, singleplayer);
			QuickTransferGameTests.runAll(context, singleplayer);
			QuickInsertGameTests.runAll(context, singleplayer);
			ContainerPanelGameTests.runAll(context, singleplayer);
		} finally {
			context.runOnClient(client -> GameTestSupport.resetConfig());
		}
	}

	private static void testConfigScreen(ClientGameTestContext context) {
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
