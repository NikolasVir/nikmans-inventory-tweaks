package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.config.ModConfigScreen;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.BackButton;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.WorkstationButton;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@SuppressWarnings("UnstableApiUsage")
public class InventoryTweaksClientGameTest implements FabricClientGameTest {
	private static final Map<PortableWorkstation, Class<? extends Screen>> WORKSTATION_SCREENS = Map.of(
			PortableWorkstation.CRAFTING_TABLE, CraftingScreen.class,
			PortableWorkstation.STONECUTTER, StonecutterScreen.class,
			PortableWorkstation.LOOM, LoomScreen.class,
			PortableWorkstation.SMITHING_TABLE, SmithingScreen.class,
			PortableWorkstation.CARTOGRAPHY_TABLE, CartographyTableScreen.class,
			PortableWorkstation.GRINDSTONE, GrindstoneScreen.class
	);

	@Override
	public void runTest(ClientGameTestContext context) {
		testConfigScreen(context);

		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			testAirRightClickAllWorkstations(context, singleplayer);
			testNestedInventoryWorkstationsAndEnderChestSync(context, singleplayer);
			testStillValidClosesWhenWorkstationRemoved(context, singleplayer);
		} finally {
			resetConfig();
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

	private static void testAirRightClickAllWorkstations(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());
		context.getInput().lookAt(0.0F, -89.0F);
		context.waitTick();

		for (PortableWorkstation workstation : PortableWorkstation.values()) {
			Item item = workstation.item();
			Class<? extends Screen> expectedScreen = WORKSTATION_SCREENS.get(workstation);

			singleplayer.getServer().runOnServer(server -> {
				ServerPlayer player = getSinglePlayer(server);
				player.getInventory().clearContent();
				player.getInventory().setSelectedSlot(0);
				player.getInventory().setItem(0, new ItemStack(item));
			});
			context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(item));

			context.getInput().pressKey(options -> options.keyUse);
			context.waitForScreen(expectedScreen);
			context.waitTicks(3);

			context.runOnClient(client -> {
				if (!expectedScreen.isInstance(client.gui.screen())) {
					throw new AssertionError("Expected " + expectedScreen.getSimpleName() + " to remain open");
				}
				if (!client.player.getMainHandItem().is(item)) {
					throw new AssertionError("Expected " + workstation + " item to remain in hand (not placed)");
				}
				if (findBackButton(client.gui.screen()) != null) {
					throw new AssertionError("Did not expect BackButton when opening via air right-click");
				}
			});

			context.setScreen(() -> null);
			context.waitForScreen(null);
		}
	}

	private static void testNestedInventoryWorkstationsAndEnderChestSync(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		ModConfig config = ModConfig.get();
		config.inventoryWorkstations = true;
		config.maxContainerDepth = 0;
		config.sourceInventory = true;
		config.sourceBundles = true;
		config.sourceShulkerBoxes = true;
		config.sourceEnderChest = true;

		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());

		// Populate: direct crafting table + carried ender chest.
		// Inside ender chest: cyclic ender chest + shulker box -> bundle -> loom (depth 3).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			ItemStack bundle = new ItemStack(Items.BUNDLE);
			bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.LOOM))));

			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(bundle)));

			player.getEnderChestInventory().setItem(0, new ItemStack(Items.ENDER_CHEST));
			player.getEnderChestInventory().setItem(1, shulker);

			player.getInventory().setItem(0, new ItemStack(Items.CRAFTING_TABLE));
			player.getInventory().setItem(1, new ItemStack(Items.ENDER_CHEST));
		});

		context.waitFor(client -> client.player != null && !client.player.getEnderChestInventory().isEmpty());

		// Open survival inventory and verify Crafting Table + nested Loom buttons appear.
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE, PortableWorkstation.LOOM));
		context.takeScreenshot("inventory_workstations_survival");

		// Click the nested Loom button, verify BackButton appears, and return to InventoryScreen.
		clickWorkstationButton(context, PortableWorkstation.LOOM);
		context.waitForScreen(LoomScreen.class);
		context.waitTicks(2);
		context.takeScreenshot("workstation_back_button");
		clickBackButton(context);
		context.waitForScreen(InventoryScreen.class);
		context.setScreen(() -> null);
		context.waitForScreen(null);

		// Verify maxContainerDepth=2 hides depth-3 Loom (EC=1 -> Shulker=2 -> Bundle=3 -> Loom).
		config.maxContainerDepth = 2;
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE));

		// Restoring maxContainerDepth=3 exposes Loom again live while inventory is open.
		config.maxContainerDepth = 3;
		context.waitTicks(2);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE, PortableWorkstation.LOOM));
		context.setScreen(() -> null);
		context.waitForScreen(null);

		// Removing the carried Ender Chest hides the Loom inside the Ender Chest.
		config.maxContainerDepth = 0;
		singleplayer.getServer().runOnServer(server -> getSinglePlayer(server).getInventory().setItem(1, ItemStack.EMPTY));
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(1).isEmpty());

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE));
		context.setScreen(() -> null);
		context.waitForScreen(null);

		// Restore carried Ender Chest, switch to Creative, verify CreativeModeInventoryScreen strip works too.
		singleplayer.getServer().runOnServer(server -> getSinglePlayer(server).getInventory().setItem(1, new ItemStack(Items.ENDER_CHEST)));
		singleplayer.getServer().runCommand("gamemode creative @a");
		context.waitFor(client -> client.player != null
				&& client.player.hasInfiniteMaterials()
				&& client.player.getInventory().getItem(1).is(Items.ENDER_CHEST));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(CreativeModeInventoryScreen.class);
		context.waitTicks(2);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE, PortableWorkstation.LOOM));
		context.takeScreenshot("inventory_workstations_creative");

		clickWorkstationButton(context, PortableWorkstation.CRAFTING_TABLE);
		context.waitForScreen(CraftingScreen.class);
		context.waitTicks(2);
		clickBackButton(context);
		context.waitForScreen(CreativeModeInventoryScreen.class);
		context.setScreen(() -> null);
		context.waitForScreen(null);
	}

	private static void testStillValidClosesWhenWorkstationRemoved(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());
		context.getInput().lookAt(0.0F, -89.0F);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(0, new ItemStack(Items.STONECUTTER));
		});
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(Items.STONECUTTER));

		context.getInput().pressKey(options -> options.keyUse);
		context.waitForScreen(StonecutterScreen.class);

		singleplayer.getServer().runOnServer(server -> getSinglePlayer(server).getInventory().clearContent());
		context.waitForScreen(null);
	}

	private static void assertVisibleWorkstations(ClientGameTestContext context, Set<PortableWorkstation> expected) {
		context.runOnClient(client -> {
			Screen screen = client.gui.screen();
			if (screen == null) {
				throw new AssertionError("Expected inventory screen to be open");
			}
			Set<PortableWorkstation> actual = EnumSet.noneOf(PortableWorkstation.class);
			for (AbstractWidget widget : Screens.getWidgets(screen)) {
				if (widget instanceof WorkstationButton button && button.visible) {
					actual.add(button.workstation());
				}
			}
			if (!actual.equals(expected)) {
				throw new AssertionError("Expected visible workstations " + expected + " but got " + actual);
			}
		});
	}

	private static void clickWorkstationButton(ClientGameTestContext context, PortableWorkstation workstation) {
		context.runOnClient(client -> {
			Screen screen = client.gui.screen();
			if (screen == null) {
				throw new AssertionError("Expected inventory screen to be open");
			}
			for (AbstractWidget widget : Screens.getWidgets(screen)) {
				if (widget instanceof WorkstationButton button && button.visible && button.workstation() == workstation) {
					button.onPress(null);
					return;
				}
			}
			throw new AssertionError("WorkstationButton not found or not visible for " + workstation);
		});
	}

	private static void clickBackButton(ClientGameTestContext context) {
		context.runOnClient(client -> {
			BackButton button = findBackButton(client.gui.screen());
			if (button == null || !button.visible) {
				throw new AssertionError("Expected visible BackButton on workstation screen");
			}
			button.onPress(null);
		});
	}

	private static BackButton findBackButton(Screen screen) {
		if (screen == null) {
			return null;
		}
		for (AbstractWidget widget : Screens.getWidgets(screen)) {
			if (widget instanceof BackButton button) {
				return button;
			}
		}
		return null;
	}

	private static ServerPlayer getSinglePlayer(net.minecraft.server.MinecraftServer server) {
		return server.getPlayerList().getPlayers().getFirst();
	}

	private static void resetConfig() {
		ModConfig config = ModConfig.get();
		config.inventoryWorkstations = false;
		config.maxContainerDepth = 0;
		config.sourceInventory = true;
		config.sourceBundles = true;
		config.sourceShulkerBoxes = true;
		config.sourceEnderChest = true;
	}
}
