package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.ContainerPos;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.WorkstationButton;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.EnumSet;
import java.util.Map;

import static dev.nikman.inventorytweaks.gametest.GameTestSupport.*;

@SuppressWarnings("UnstableApiUsage")
final class WorkstationGameTests {
	private static final Map<PortableWorkstation, Class<? extends Screen>> WORKSTATION_SCREENS = Map.of(
			PortableWorkstation.CRAFTING_TABLE, CraftingScreen.class,
			PortableWorkstation.STONECUTTER, StonecutterScreen.class,
			PortableWorkstation.LOOM, LoomScreen.class,
			PortableWorkstation.SMITHING_TABLE, SmithingScreen.class,
			PortableWorkstation.CARTOGRAPHY_TABLE, CartographyTableScreen.class,
			PortableWorkstation.GRINDSTONE, GrindstoneScreen.class
	);

	private WorkstationGameTests() {
	}

	static void runAll(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		testAirRightClickAllWorkstations(context, singleplayer);
		testNestedInventoryWorkstationsAndEnderChestSync(context, singleplayer);
		testStillValidCursorAndRemoval(context, singleplayer);
	}

	private static void testAirRightClickAllWorkstations(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		ensureSurvival(context, singleplayer);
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

			closeScreen(context);
		}
	}

	private static void testNestedInventoryWorkstationsAndEnderChestSync(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		context.runOnClient(client -> {
			ModConfig config = ModConfig.get();
			config.inventoryWorkstations = true;
			config.maxContainerDepth = 0;
			config.sourceInventory = true;
			config.sourceBundles = true;
			config.sourceShulkerBoxes = true;
			config.sourceEnderChest = true;
		});

		ensureSurvival(context, singleplayer);

		// Populate: direct crafting table + carried ender chest.
		// Inside ender chest: cyclic ender chest + shulker box -> bundle -> loom (depth 3).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			player.getEnderChestInventory().setItem(0, new ItemStack(Items.ENDER_CHEST));
			player.getEnderChestInventory().setItem(1, shulkerOf(bundleOf(new ItemStack(Items.LOOM))));

			player.getInventory().setItem(0, new ItemStack(Items.CRAFTING_TABLE));
			player.getInventory().setItem(1, new ItemStack(Items.ENDER_CHEST));
		});

		context.waitFor(client -> client.player != null && !client.player.getEnderChestInventory().isEmpty());

		// Open survival inventory and verify Crafting Table + nested Loom buttons appear on the left side.
		openInventory(context);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE, PortableWorkstation.LOOM));
		context.takeScreenshot("inventory_workstations_survival");

		// Toggle Recipe Book open: strip must move ABOVE the inventory (y < topPos) instead of overlapping the recipe book.
		toggleRecipeBook(context);
		context.waitTicks(2);
		context.runOnClient(client -> {
			Screen screen = client.gui.screen();
			ContainerPos pos = (ContainerPos) screen;
			for (AbstractWidget widget : Screens.getWidgets(screen)) {
				if (widget instanceof WorkstationButton button && button.visible) {
					if (button.getY() >= pos.inventorytweaks$getTopPos()) {
						throw new AssertionError("Expected workstation strip above inventory when recipe book is open, y="
								+ button.getY() + " topPos=" + pos.inventorytweaks$getTopPos());
					}
				}
			}
		});
		// Close recipe book again to restore default state.
		toggleRecipeBook(context);
		context.waitTicks(2);

		// Click the nested Loom button, verify BackButton appears, and return to InventoryScreen.
		clickWorkstationButton(context, PortableWorkstation.LOOM);
		context.waitForScreen(LoomScreen.class);
		context.waitTicks(2);
		context.takeScreenshot("workstation_back_button");
		clickBackButton(context);
		context.waitForScreen(InventoryScreen.class);
		closeScreen(context);

		// Verify maxContainerDepth=2 hides depth-3 Loom (EC=1 -> Shulker=2 -> Bundle=3 -> Loom).
		context.runOnClient(client -> ModConfig.get().maxContainerDepth = 2);
		openInventory(context);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE));

		// Restoring maxContainerDepth=3 exposes Loom again live while inventory is open.
		context.runOnClient(client -> ModConfig.get().maxContainerDepth = 3);
		context.waitTicks(2);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE, PortableWorkstation.LOOM));
		closeScreen(context);

		// Removing the carried Ender Chest hides the Loom inside the Ender Chest.
		context.runOnClient(client -> ModConfig.get().maxContainerDepth = 0);
		singleplayer.getServer().runOnServer(server -> getSinglePlayer(server).getInventory().setItem(1, ItemStack.EMPTY));
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(1).isEmpty());

		openInventory(context);
		assertVisibleWorkstations(context, EnumSet.of(PortableWorkstation.CRAFTING_TABLE));
		closeScreen(context);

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
		closeScreen(context);
	}

	private static void testStillValidCursorAndRemoval(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		ensureSurvival(context, singleplayer);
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

		// Picking up the only Stonecutter onto the cursor must keep the portable menu open while moving it between slots.
		clickInventorySlot(context, 0, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.STONECUTTER));
		context.waitTicks(3);
		context.runOnClient(client -> {
			if (!(client.gui.screen() instanceof StonecutterScreen)) {
				throw new AssertionError("Expected StonecutterScreen to stay open while holding workstation on cursor");
			}
		});
		clickInventorySlot(context, 0, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		// Removing the workstation entirely closes the screen.
		singleplayer.getServer().runOnServer(server -> getSinglePlayer(server).getInventory().clearContent());
		context.waitForScreen(null);
	}

	private static void toggleRecipeBook(ClientGameTestContext context) {
		context.runOnClient(client -> {
			Screen screen = client.gui.screen();
			for (AbstractWidget widget : Screens.getWidgets(screen)) {
				if (widget instanceof ImageButton button && button.visible) {
					button.onPress(null);
					return;
				}
			}
			throw new AssertionError("Recipe book ImageButton not found on " + screen);
		});
	}
}
