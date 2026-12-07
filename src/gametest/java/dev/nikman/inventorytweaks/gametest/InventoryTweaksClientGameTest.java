package dev.nikman.inventorytweaks.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.config.ModConfigScreen;
import dev.nikman.inventorytweaks.container.ContainerIndicatorOverlay;
import dev.nikman.inventorytweaks.container.ContainerInsert.Indicator;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.transfer.QuickItemTransfer;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.BackButton;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.WorkstationButton;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;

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
			testAutoSortInventoryAndChest(context, singleplayer);
			testRecursiveSurvivalPickBlock(context, singleplayer);
			testAutoRefill(context, singleplayer);
			testQuickItemTransfer(context, singleplayer);
			testQuickContainerInsertAndHighlights(context, singleplayer);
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

	private static void testAutoSortInventoryAndChest(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());

		// 1. Sort player main inventory (hotbar untouched).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.DIRT, 10));
			player.getInventory().setItem(8, new ItemStack(Items.TORCH, 7));
			player.getInventory().setItem(9, new ItemStack(Items.STONE, 20));
			player.getInventory().setItem(10, new ItemStack(Items.OAK_PLANKS, 30));
			player.getInventory().setItem(11, new ItemStack(Items.APPLE, 5));
			player.getInventory().setItem(12, new ItemStack(Items.OAK_PLANKS, 50));
			player.getInventory().setItem(13, new ItemStack(Items.DIAMOND_SWORD, 1));
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(13).is(Items.DIAMOND_SWORD));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTick();

		// Hover hotbar slot 0 first: pressing sort must NOT sort main inventory.
		hoverSlot(context, slot -> slot.container == slot.container && slot.getContainerSlot() == 0);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			if (!client.player.getInventory().getItem(9).is(Items.STONE)) {
				throw new AssertionError("Expected hovering hotbar to leave main inventory unsorted");
			}
		});

		// Hover main inventory slot 9 and press sort key (R).
		hoverSlot(context, slot -> slot.getContainerSlot() == 9);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitFor(client -> client.player != null
				&& client.player.getInventory().getItem(9).is(Items.APPLE)
				&& client.player.getInventory().getItem(11).getCount() == 64);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.DIRT, 10, "hotbar slot 0");
			assertSlot(player.getInventory().getItem(8), Items.TORCH, 7, "hotbar slot 8");
			assertSlot(player.getInventory().getItem(9), Items.APPLE, 5, "inv slot 9");
			assertSlot(player.getInventory().getItem(10), Items.DIAMOND_SWORD, 1, "inv slot 10");
			assertSlot(player.getInventory().getItem(11), Items.OAK_PLANKS, 64, "inv slot 11");
			assertSlot(player.getInventory().getItem(12), Items.OAK_PLANKS, 16, "inv slot 12");
			assertSlot(player.getInventory().getItem(13), Items.STONE, 20, "inv slot 13");
			if (!player.getInventory().getItem(14).isEmpty()) {
				throw new AssertionError("Expected slot 14 to be empty after merging");
			}
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 2. Open a chest container: hovering chest sorts only chest; hovering player inventory sorts only player inventory.
		SimpleContainer chest = new SimpleContainer(27);
		chest.setItem(0, new ItemStack(Items.SPRUCE_PLANKS, 40));
		chest.setItem(1, new ItemStack(Items.COBBLESTONE, 12));
		chest.setItem(2, new ItemStack(Items.SPRUCE_PLANKS, 40));
		chest.setItem(5, new ItemStack(Items.APPLE, 3));

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.STICK, 4));
			player.getInventory().setItem(10, new ItemStack(Items.TORCH, 5));
			player.getInventory().setItem(11, new ItemStack(Items.DIRT, 3));
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, chest),
					Component.literal("Test Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTick();

		// Sort chest only.
		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 0);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitFor(client -> client.player != null
				&& client.player.containerMenu.getSlot(0).getItem().is(Items.APPLE)
				&& client.player.containerMenu.getSlot(2).getItem().getCount() == 64);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(chest.getItem(0), Items.APPLE, 3, "chest slot 0");
			assertSlot(chest.getItem(1), Items.COBBLESTONE, 12, "chest slot 1");
			assertSlot(chest.getItem(2), Items.SPRUCE_PLANKS, 64, "chest slot 2");
			assertSlot(chest.getItem(3), Items.SPRUCE_PLANKS, 16, "chest slot 3");
			assertSlot(player.getInventory().getItem(10), Items.TORCH, 5, "player inv untouched");
		});

		// Sort player main inventory while chest is open.
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 10);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).is(Items.DIRT));
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.STICK, 4, "hotbar untouched");
			assertSlot(player.getInventory().getItem(9), Items.DIRT, 3, "player slot 9");
			assertSlot(player.getInventory().getItem(10), Items.TORCH, 5, "player slot 10");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 3. Sort a Shulker Box containing a Bundle + all 6 workstations + Ender Chest: Bundle must NOT swallow items!
		SimpleContainer shulkerContainer = new SimpleContainer(27);
		shulkerContainer.setItem(0, new ItemStack(Items.CRAFTING_TABLE));
		shulkerContainer.setItem(1, new ItemStack(Items.STONECUTTER));
		shulkerContainer.setItem(2, new ItemStack(Items.LOOM));
		shulkerContainer.setItem(3, new ItemStack(Items.SMITHING_TABLE));
		shulkerContainer.setItem(4, new ItemStack(Items.CARTOGRAPHY_TABLE));
		shulkerContainer.setItem(5, new ItemStack(Items.GRINDSTONE));
		shulkerContainer.setItem(6, new ItemStack(Items.BUNDLE));
		shulkerContainer.setItem(7, new ItemStack(Items.ENDER_CHEST));

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new ShulkerBoxMenu(id, inv, shulkerContainer),
					Component.literal("Test Shulker")
			));
		});
		context.waitForScreen(ShulkerBoxScreen.class);
		context.waitTick();

		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 6);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitFor(client -> client.player != null
				&& client.player.containerMenu.getSlot(0).getItem().is(Items.BUNDLE)
				&& client.player.containerMenu.getSlot(7).getItem().is(Items.STONECUTTER));
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ItemStack sortedBundle = shulkerContainer.getItem(0);
			assertSlot(sortedBundle, Items.BUNDLE, 1, "shulker slot 0");
			BundleContents contents = sortedBundle.get(DataComponents.BUNDLE_CONTENTS);
			if (contents != null && !contents.isEmpty()) {
				throw new AssertionError("Bundle swallowed items during sort: " + contents);
			}
			assertSlot(shulkerContainer.getItem(1), Items.CARTOGRAPHY_TABLE, 1, "shulker slot 1");
			assertSlot(shulkerContainer.getItem(2), Items.CRAFTING_TABLE, 1, "shulker slot 2");
			assertSlot(shulkerContainer.getItem(3), Items.ENDER_CHEST, 1, "shulker slot 3");
			assertSlot(shulkerContainer.getItem(4), Items.GRINDSTONE, 1, "shulker slot 4");
			assertSlot(shulkerContainer.getItem(5), Items.LOOM, 1, "shulker slot 5");
			assertSlot(shulkerContainer.getItem(6), Items.SMITHING_TABLE, 1, "shulker slot 6");
			assertSlot(shulkerContainer.getItem(7), Items.STONECUTTER, 1, "shulker slot 7");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 4. 100% FULL 27-slot container with a Bundle (0 empty slots): hotbar SWAP fallback sorts cleanly & preserves hotbar.
		SimpleContainer fullChest = new SimpleContainer(27);
		for (int i = 0; i < 25; i++) {
			fullChest.setItem(i, new ItemStack(Items.STONE, 64));
		}
		fullChest.setItem(25, new ItemStack(Items.BUNDLE));
		fullChest.setItem(26, new ItemStack(Items.APPLE, 12));

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, fullChest),
					Component.literal("Full Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTick();

		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 25);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitFor(client -> client.player != null
				&& client.player.containerMenu.getSlot(0).getItem().is(Items.APPLE)
				&& client.player.containerMenu.getSlot(1).getItem().is(Items.BUNDLE));
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(fullChest.getItem(0), Items.APPLE, 12, "full chest slot 0");
			assertSlot(fullChest.getItem(1), Items.BUNDLE, 1, "full chest slot 1");
			BundleContents contents = fullChest.getItem(1).get(DataComponents.BUNDLE_CONTENTS);
			if (contents != null && !contents.isEmpty()) {
				throw new AssertionError("Bundle swallowed items in full chest: " + contents);
			}
			assertSlot(fullChest.getItem(26), Items.STONE, 64, "full chest slot 26");
			assertSlot(player.getInventory().getItem(0), Items.DIAMOND_PICKAXE, 1, "hotbar slot 0 preserved after SWAP");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 5. Double Chest (54 slots): sorts across both halves without touching player inventory.
		SimpleContainer doubleChest = new SimpleContainer(54);
		doubleChest.setItem(0, new ItemStack(Items.TORCH, 5));
		doubleChest.setItem(53, new ItemStack(Items.APPLE, 4));
		doubleChest.setItem(30, new ItemStack(Items.APPLE, 6));

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.sixRows(id, inv, doubleChest),
					Component.literal("Double Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTick();

		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 53);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitFor(client -> client.player != null
				&& client.player.containerMenu.getSlot(0).getItem().is(Items.APPLE)
				&& client.player.containerMenu.getSlot(0).getItem().getCount() == 10);
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			assertSlot(doubleChest.getItem(0), Items.APPLE, 10, "double chest slot 0");
			assertSlot(doubleChest.getItem(1), Items.TORCH, 5, "double chest slot 1");
			if (!doubleChest.getItem(53).isEmpty()) {
				throw new AssertionError("Expected double chest slot 53 to be empty");
			}
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 6. Crafting Table: hovering crafting grid must NOT sort it; non-empty cursor must NOT sort player inventory.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.CRAFTING_TABLE));
			player.getInventory().setItem(9, new ItemStack(Items.TORCH, 5));
			player.getInventory().setItem(10, new ItemStack(Items.APPLE, 2));
			PortableWorkstation.CRAFTING_TABLE.open(player);
		});
		context.waitForScreen(CraftingScreen.class);
		context.waitTick();

		// Put items in 3x3 grid slots 1 & 2 via menu and verify hovering crafting grid ignores sort.
		hoverSlot(context, slot -> slot.index == 1);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.TORCH, 5, "inv untouched when hovering crafting grid");
		});

		// Pick up slot 9 onto cursor: pressing sort with non-empty cursor must do nothing.
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9) {
					((dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess) screen).inventorytweaks$clickSlot(
							slot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP
					);
					break;
				}
			}
		});
		context.waitTicks(2);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			if (!client.player.containerMenu.getCarried().is(Items.TORCH)) {
				throw new AssertionError("Expected carried Torch to remain on cursor");
			}
			if (!client.player.getInventory().getItem(10).is(Items.APPLE)) {
				throw new AssertionError("Expected inventory to remain unsorted while cursor holds item");
			}
			// Put carried item back into slot 9 so closing the screen doesn't drop it on the ground.
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9) {
					((dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess) screen).inventorytweaks$clickSlot(
							slot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP
					);
					break;
				}
			}
		});
		context.waitTicks(2);

		context.setScreen(() -> null);
		context.waitForScreen(null);
	}

	private static void testRecursiveSurvivalPickBlock(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());

		// Place target blocks in front of player.
		BlockPos[] targetPositions = new BlockPos[2];
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			BlockPos base = player.blockPosition();
			targetPositions[0] = base.offset(0, 1, 2);
			targetPositions[1] = base.offset(2, 1, 0);
			player.level().setBlockAndUpdate(targetPositions[0], Blocks.OAK_PLANKS.defaultBlockState());
			player.level().setBlockAndUpdate(targetPositions[1], Blocks.COBBLESTONE.defaultBlockState());
		});
		context.waitTicks(2);

		// 1. Pick Oak Planks from a Shulker Box (depth 1) into an empty hotbar slot.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(0, new ItemStack(Items.DIRT, 5));

			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
					new ItemStack(Items.OAK_PLANKS, 32),
					new ItemStack(Items.STONE, 16)
			)));
			player.getInventory().setItem(9, shulker);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).is(Items.SHULKER_BOX));

		context.getInput().lookAt(targetPositions[0]);
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyPickItem);
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(Items.OAK_PLANKS));
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.DIRT, 5, "hotbar slot 0 untouched");
			assertSlot(player.getInventory().getItem(1), Items.OAK_PLANKS, 32, "hotbar slot 1 picked");
			ItemContainerContents updated = player.getInventory().getItem(9).get(DataComponents.CONTAINER);
			List<ItemStack> remaining = updated.itemCopies().toList();
			if (!remaining.get(0).isEmpty()) {
				throw new AssertionError("Expected extracted Oak Planks slot in Shulker Box to be empty");
			}
			assertSlot(remaining.get(1), Items.STONE, 16, "shulker slot 1 untouched");
		});

		// 2. Pick Cobblestone from depth-3 (Ender Chest -> Shulker Box -> Bundle) and verify maxContainerDepth sync.
		context.runOnClient(client -> {
			ModConfig.get().maxContainerDepth = 2;
			ModConfig.save();
		});
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(9, new ItemStack(Items.ENDER_CHEST));

			ItemStack bundle = new ItemStack(Items.BUNDLE);
			bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.COBBLESTONE, 40))));
			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(bundle)));
			player.getEnderChestInventory().setItem(0, shulker);
		});
		context.waitTicks(2);

		context.getInput().lookAt(targetPositions[1]);
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyPickItem);
		context.waitTicks(3);
		context.runOnClient(client -> {
			if (!client.player.getMainHandItem().isEmpty()) {
				throw new AssertionError("Expected maxContainerDepth=2 to block depth-3 pick-block");
			}
		});

		// Raise maxContainerDepth to infinite (0) and pick again.
		context.runOnClient(client -> {
			ModConfig.get().maxContainerDepth = 0;
			ModConfig.save();
		});
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyPickItem);
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(Items.COBBLESTONE));
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getMainHandItem(), Items.COBBLESTONE, 40, "depth-3 picked Cobblestone");
			ItemStack shulker = player.getEnderChestInventory().getItem(0);
			ItemStack bundle = shulker.get(DataComponents.CONTAINER).copyOne();
			BundleContents contents = bundle.get(DataComponents.BUNDLE_CONTENTS);
			if (contents != null && !contents.isEmpty()) {
				throw new AssertionError("Expected Bundle in Ender Chest Shulker to be empty after extraction");
			}
		});

		// 3. 36/36 full inventory atomic swap + self-nesting guard when hotbar slot 0 holds the Shulker Box itself.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			for (int i = 0; i < 36; i++) {
				player.getInventory().setItem(i, new ItemStack(Items.STICK, 1));
			}
			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.OAK_PLANKS, 16))));
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(0, shulker);
			player.getInventory().setItem(1, new ItemStack(Items.DIRT, 3));
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(0).is(Items.SHULKER_BOX));

		context.getInput().lookAt(targetPositions[0]);
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyPickItem);
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(Items.OAK_PLANKS));
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			// Hotbar slot 0 must keep the Shulker Box (never self-nested), and slot 1 receives Oak Planks while Dirt swaps into the Shulker Box.
			assertSlot(player.getInventory().getItem(0), Items.SHULKER_BOX, 1, "hotbar slot 0 keeps Shulker Box");
			assertSlot(player.getInventory().getItem(1), Items.OAK_PLANKS, 16, "hotbar slot 1 receives Oak Planks");
			ItemStack swapped = player.getInventory().getItem(0).get(DataComponents.CONTAINER).copyOne();
			assertSlot(swapped, Items.DIRT, 3, "Shulker Box receives displaced Dirt");
		});

		// 4. Sparse Shulker Box in hotbar displaced to free main inventory slot: must not dupe or shift slot indices.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			for (int i = 0; i < 9; i++) {
				player.getInventory().setItem(i, new ItemStack(Items.STICK, 1));
			}
			List<ItemStack> sparse = new java.util.ArrayList<>(java.util.Collections.nCopies(11, ItemStack.EMPTY));
			sparse.set(5, new ItemStack(Items.OAK_PLANKS, 20));
			sparse.set(10, new ItemStack(Items.STONE, 10));
			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(sparse));
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, shulker);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getInventory().getSelectedSlot() == 0
				&& client.player.getMainHandItem().is(Items.SHULKER_BOX));
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyPickItem);
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(Items.OAK_PLANKS));
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.OAK_PLANKS, 20, "slot 0 receives picked Oak Planks");
			assertSlot(player.getInventory().getItem(9), Items.SHULKER_BOX, 1, "slot 9 receives displaced Shulker Box");
			List<ItemStack> remaining = player.getInventory().getItem(9).get(DataComponents.CONTAINER).itemCopies().toList();
			if (!remaining.get(5).isEmpty()) {
				throw new AssertionError("Expected displaced Shulker Box slot 5 to be empty (no duplication)");
			}
			assertSlot(remaining.get(10), Items.STONE, 10, "sparse Shulker Box slot 10 preserved at exact index");
		});

		// 5. 36/36 full Bundle-in-Bundle swap: skips illegal Shulker (slot 0) and outer-overflow Cobblestone x48 (slot 1),
		// swaps Dirt x4 (slot 2) into Inner Bundle and merges with existing Dirt x8 -> Dirt x12.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			for (int i = 0; i < 36; i++) {
				player.getInventory().setItem(i, new ItemStack(Items.STICK, 1));
			}
			ItemStack innerBundle = new ItemStack(Items.BUNDLE);
			innerBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
					new ItemStackTemplate(Items.OAK_PLANKS, 16),
					new ItemStackTemplate(Items.DIRT, 8)
			)));
			ItemStack outerBundle = new ItemStack(Items.BUNDLE);
			outerBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
					new ItemStackTemplate(Items.STICK, 32),
					ItemStackTemplate.fromNonEmptyStack(innerBundle)
			)));
			player.getInventory().setItem(9, outerBundle);
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 48));
			player.getInventory().setItem(2, new ItemStack(Items.DIRT, 4));
		});
		context.waitFor(client -> client.player != null
				&& client.player.getInventory().getSelectedSlot() == 0
				&& client.player.getMainHandItem().is(Items.SHULKER_BOX));
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyPickItem);
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(Items.OAK_PLANKS));
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.SHULKER_BOX, 1, "illegal Shulker Box untouched");
			assertSlot(player.getInventory().getItem(1), Items.COBBLESTONE, 48, "outer-overflow Cobblestone untouched");
			assertSlot(player.getInventory().getItem(2), Items.OAK_PLANKS, 16, "slot 2 receives Oak Planks");
			BundleContents outer = player.getInventory().getItem(9).get(DataComponents.BUNDLE_CONTENTS);
			List<ItemStack> outerItems = outer.itemCopies().toList();
			assertSlot(outerItems.get(0), Items.STICK, 32, "outer Bundle Stick untouched");
			BundleContents inner = outerItems.get(1).get(DataComponents.BUNDLE_CONTENTS);
			List<ItemStack> innerItems = inner.itemCopies().toList();
			if (innerItems.size() != 1) {
				throw new AssertionError("Expected swapped Dirt to merge into a single Bundle stack, got " + innerItems);
			}
			assertSlot(innerItems.get(0), Items.DIRT, 12, "merged Dirt inside inner Bundle");
		});

		// 6. 36/36 full impossible swap (all hotbar slots hold Shulker Boxes): safely does nothing without corruption.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			for (int i = 0; i < 9; i++) {
				player.getInventory().setItem(i, new ItemStack(Items.SHULKER_BOX));
			}
			for (int i = 9; i < 36; i++) {
				player.getInventory().setItem(i, new ItemStack(Items.STICK, 1));
			}
			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.OAK_PLANKS, 16))));
			player.getInventory().setItem(9, shulker);
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
		});
		context.waitFor(client -> client.player != null
				&& client.player.getInventory().getSelectedSlot() == 0
				&& client.player.getMainHandItem().is(Items.SHULKER_BOX));
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyPickItem);
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getMainHandItem(), Items.SHULKER_BOX, 1, "hotbar Shulker Box unchanged when swap impossible");
			assertSlot(player.getInventory().getItem(9).get(DataComponents.CONTAINER).copyOne(), Items.OAK_PLANKS, 16, "shulker Oak Planks preserved");
		});
	}

	private static void testAutoRefill(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());

		BlockPos[] placeTarget = new BlockPos[1];
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			BlockPos base = player.blockPosition();
			placeTarget[0] = base.offset(0, 1, 2);
			player.level().setBlockAndUpdate(placeTarget[0], Blocks.STONE.defaultBlockState());
			player.level().setBlockAndUpdate(base.offset(0, 1, 1), Blocks.AIR.defaultBlockState());
		});
		context.waitTicks(2);

		// 1. Placing last Oak Plank refills from Bundle inside Shulker Box (depth 2).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 1));

			ItemStack bundle = new ItemStack(Items.BUNDLE);
			bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.OAK_PLANKS, 24))));
			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(bundle)));
			player.getInventory().setItem(9, shulker);
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getInventory().getSelectedSlot() == 0
				&& client.player.getMainHandItem().is(Items.OAK_PLANKS)
				&& client.player.getMainHandItem().getCount() == 1);
		context.waitTicks(2);

		context.getInput().lookAt(placeTarget[0]);
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.OAK_PLANKS)
				&& client.player.getMainHandItem().getCount() == 24);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getMainHandItem(), Items.OAK_PLANKS, 24, "refilled Oak Planks from Bundle in Shulker");
			ItemStack bundle = player.getInventory().getItem(9).get(DataComponents.CONTAINER).copyOne();
			BundleContents contents = bundle.get(DataComponents.BUNDLE_CONTENTS);
			if (contents != null && !contents.isEmpty()) {
				throw new AssertionError("Expected Bundle to be empty after Auto-Refill");
			}
		});

		// 2. Dropping a damaged Wooden Pickaxe (Q) refills from main inventory (depth 0 beats Shulker depth 1), ignoring durability.
		context.getInput().lookAt(0.0F, 0.0F);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));

			ItemStack wornPick = new ItemStack(Items.WOODEN_PICKAXE);
			wornPick.setDamageValue(50);
			player.getInventory().setItem(0, wornPick);
			player.getInventory().setItem(10, new ItemStack(Items.WOODEN_PICKAXE));

			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.WOODEN_PICKAXE))));
			player.getInventory().setItem(9, shulker);
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().getDamageValue() == 50);
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyDrop);
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.WOODEN_PICKAXE)
				&& client.player.getMainHandItem().getDamageValue() == 0);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getMainHandItem(), Items.WOODEN_PICKAXE, 1, "refilled fresh Wooden Pickaxe");
			if (!player.getInventory().getItem(10).isEmpty()) {
				throw new AssertionError("Expected main inventory slot 10 (depth 0) to be used before Shulker Box");
			}
			assertSlot(player.getInventory().getItem(9).get(DataComponents.CONTAINER).copyOne(), Items.WOODEN_PICKAXE, 1, "shulker pickaxe untouched");
		});

		// 3. Throwing last Snowball from offhand refills offhand from Ender Chest.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, new ItemStack(Items.SNOWBALL, 1));
			player.getInventory().setItem(9, new ItemStack(Items.ENDER_CHEST));
			player.getEnderChestInventory().setItem(0, new ItemStack(Items.SNOWBALL, 16));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getOffhandItem().is(Items.SNOWBALL));
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> client.player != null
				&& client.player.getOffhandItem().is(Items.SNOWBALL)
				&& client.player.getOffhandItem().getCount() == 16);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getOffhandItem(), Items.SNOWBALL, 16, "refilled offhand Snowballs from Ender Chest");
			if (!player.getEnderChestInventory().getItem(0).isEmpty()) {
				throw new AssertionError("Expected Ender Chest slot 0 to be empty after offhand refill");
			}
		});

		// 4. False-positive guard: pressing F (swap hands) must NOT trigger auto-refill into emptied main hand.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(0, new ItemStack(Items.DIRT, 1));
			player.getInventory().setItem(10, new ItemStack(Items.DIRT, 32));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(Items.DIRT));
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> client.player != null && client.player.getOffhandItem().is(Items.DIRT));
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getMainHandItem().isEmpty()) {
				throw new AssertionError("Expected offhand swap (F) NOT to trigger Auto-Refill, got " + player.getMainHandItem());
			}
			assertSlot(player.getInventory().getItem(10), Items.DIRT, 32, "reserve Dirt untouched after offhand swap");
		});

		// 5. False-positive guard: moving active hotbar item in InventoryScreen must NOT trigger auto-refill.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, new ItemStack(Items.DIRT, 1));
			player.getInventory().setItem(10, new ItemStack(Items.DIRT, 32));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.DIRT)
				&& client.player.getMainHandItem().getCount() == 1);
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);

		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 0) {
					((dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess) screen).inventorytweaks$clickSlot(
							slot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP
					);
					break;
				}
			}
		});
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getMainHandItem().isEmpty()) {
				throw new AssertionError("Expected GUI click NOT to trigger Auto-Refill, got " + player.getMainHandItem());
			}
			assertSlot(player.containerMenu.getCarried(), Items.DIRT, 1, "carried Dirt on cursor");
			assertSlot(player.getInventory().getItem(10), Items.DIRT, 32, "reserve Dirt untouched after GUI click");
		});

		// Put carried item back before closing screen.
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 0) {
					((dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess) screen).inventorytweaks$clickSlot(
							slot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP
					);
					break;
				}
			}
		});
		context.waitTicks(2);
		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 6. Hotbar/offhand depth-0 protection + refilling from a Bundle held in the offhand.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			BlockPos base = player.blockPosition();
			player.level().setBlockAndUpdate(placeTarget[0], Blocks.STONE.defaultBlockState());
			player.level().setBlockAndUpdate(base.offset(0, 1, 1), Blocks.AIR.defaultBlockState());
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 1));
			player.getInventory().setItem(1, new ItemStack(Items.OAK_PLANKS, 32));
			player.getInventory().setItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, new ItemStack(Items.OAK_PLANKS, 16));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.OAK_PLANKS)
				&& client.player.getMainHandItem().getCount() == 1);
		context.getInput().lookAt(placeTarget[0]);
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().isEmpty());
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getMainHandItem().isEmpty()) {
				throw new AssertionError("Expected Auto-Refill NOT to pull from other hotbar slots or offhand at depth 0");
			}
			assertSlot(player.getInventory().getItem(1), Items.OAK_PLANKS, 32, "hotbar slot 1 untouched");
			assertSlot(player.getOffhandItem(), Items.OAK_PLANKS, 16, "offhand untouched");
		});

		// Now put a Bundle in the offhand (depth 1): Auto-Refill must skip hotbar slot 1 and pull from the offhand Bundle.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			BlockPos base = player.blockPosition();
			player.level().setBlockAndUpdate(base.offset(0, 1, 1), Blocks.AIR.defaultBlockState());
			player.getInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 1));
			player.getInventory().setItem(1, new ItemStack(Items.OAK_PLANKS, 32));
			ItemStack offhandBundle = new ItemStack(Items.BUNDLE);
			offhandBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.OAK_PLANKS, 12))));
			player.getInventory().setItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, offhandBundle);
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.OAK_PLANKS)
				&& client.player.getOffhandItem().is(Items.BUNDLE));
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.OAK_PLANKS)
				&& client.player.getMainHandItem().getCount() == 12);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getMainHandItem(), Items.OAK_PLANKS, 12, "refilled from offhand Bundle");
			assertSlot(player.getInventory().getItem(1), Items.OAK_PLANKS, 32, "hotbar slot 1 still untouched");
			BundleContents remaining = player.getOffhandItem().get(DataComponents.BUNDLE_CONTENTS);
			if (remaining != null && !remaining.isEmpty()) {
				throw new AssertionError("Expected offhand Bundle to be empty after refill");
			}
		});

		// 7. Real in-world tool breakage (1-durability Flint and Steel) refills fresh replacement from Shulker Box.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			BlockPos base = player.blockPosition();
			player.level().setBlockAndUpdate(placeTarget[0], Blocks.STONE.defaultBlockState());
			player.level().setBlockAndUpdate(base.offset(0, 0, 1), Blocks.STONE.defaultBlockState());
			player.level().setBlockAndUpdate(base.offset(0, 1, 1), Blocks.AIR.defaultBlockState());
			player.getInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			ItemStack almostBroken = new ItemStack(Items.FLINT_AND_STEEL);
			almostBroken.setDamageValue(almostBroken.getMaxDamage() - 1);
			player.getInventory().setItem(0, almostBroken);
			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.FLINT_AND_STEEL))));
			player.getInventory().setItem(9, shulker);
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.FLINT_AND_STEEL)
				&& client.player.getMainHandItem().getDamageValue() > 0);
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.FLINT_AND_STEEL)
				&& client.player.getMainHandItem().getDamageValue() == 0);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			BlockPos base = player.blockPosition();
			player.level().setBlockAndUpdate(base.offset(0, 1, 1), Blocks.AIR.defaultBlockState());
			player.level().setBlockAndUpdate(base.offset(0, 0, 1), Blocks.AIR.defaultBlockState());
			assertSlot(player.getMainHandItem(), Items.FLINT_AND_STEEL, 1, "refilled fresh Flint and Steel after breakage");
			if (!player.getInventory().getItem(9).get(DataComponents.CONTAINER).copyOne().isEmpty()) {
				throw new AssertionError("Expected Shulker Box Flint and Steel to be consumed");
			}
		});

		// 8. Auto-Refill respects synced source toggles and maxContainerDepth.
		context.runOnClient(client -> {
			ModConfig.get().sourceInventory = false;
			ModConfig.get().maxContainerDepth = 1;
			ModConfig.save();
		});
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			BlockPos base = player.blockPosition();
			player.level().setBlockAndUpdate(base.offset(0, 1, 1), Blocks.AIR.defaultBlockState());
			player.getInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 1));
			player.getInventory().setItem(10, new ItemStack(Items.OAK_PLANKS, 32));
			ItemStack bundle = new ItemStack(Items.BUNDLE);
			bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.OAK_PLANKS, 16))));
			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(bundle)));
			player.getInventory().setItem(9, shulker);
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.OAK_PLANKS)
				&& client.player.getMainHandItem().getCount() == 1);
		context.waitTicks(2);

		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> client.player != null && client.player.getMainHandItem().isEmpty());
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getMainHandItem().isEmpty()) {
				throw new AssertionError("Expected sourceInventory=false + maxContainerDepth=1 to block both reserves");
			}
			assertSlot(player.getInventory().getItem(10), Items.OAK_PLANKS, 32, "main inventory blocked by sourceInventory=false");
		});

		context.runOnClient(client -> {
			resetConfig();
			ModConfig.save();
		});
		context.waitTicks(2);
	}

	private static void testQuickItemTransfer(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());

		// 1. Chest: mouse wheel single-item pull/push, pull-back/push-back, and invertScrollDirection config.
		SimpleContainer chest = new SimpleContainer(27);
		chest.setItem(0, new ItemStack(Items.OAK_PLANKS, 10));
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 10));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, chest),
					Component.literal("Quick Transfer Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTicks(2);

		// Scroll DOWN on chest slot 0 -> pulls 1 Oak Plank into player inventory.
		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 0);
		context.getInput().scroll(-1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().getCount() == 9);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(chest.getItem(0), Items.OAK_PLANKS, 9, "chest after scroll down 1");
			assertSlot(player.getInventory().getItem(10), Items.OAK_PLANKS, 1, "player received 1 Oak Plank");
		});

		// Without moving mouse off chest slot 0, scroll UP -> pushes 1 Oak Plank back into chest slot 0.
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().getCount() == 10);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(chest.getItem(0), Items.OAK_PLANKS, 10, "chest restored after scroll up push-back");
			if (!player.getInventory().getItem(10).isEmpty()) {
				throw new AssertionError("Expected player slot 10 to be empty after push-back");
			}
		});

		// Hover player slot 9 (Cobblestone x10): scroll UP pushes 1 into chest, scroll DOWN pulls 1 back.
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).getCount() == 9);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			assertSlot(chest.getItem(1), Items.COBBLESTONE, 1, "chest received 1 Cobblestone on scroll up");
		});

		context.getInput().scroll(-1.0);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).getCount() == 10);
		context.waitTicks(2);

		// Invert scroll direction: scroll UP on chest now pulls into player inventory.
		context.runOnClient(client -> {
			ModConfig.get().invertScrollDirection = true;
			ModConfig.save();
		});
		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 0);
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().getCount() == 9);
		context.waitTicks(2);
		context.runOnClient(client -> {
			ModConfig.get().invertScrollDirection = false;
			ModConfig.save();
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 2. Chest: Shift + Scroll moves all stacks of the same item type (leaves other types untouched).
		SimpleContainer matchChest = new SimpleContainer(27);
		matchChest.setItem(0, new ItemStack(Items.OAK_PLANKS, 10));
		matchChest.setItem(1, new ItemStack(Items.DIRT, 5));
		matchChest.setItem(4, new ItemStack(Items.OAK_PLANKS, 20));
		matchChest.setItem(12, new ItemStack(Items.OAK_PLANKS, 30));
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, matchChest),
					Component.literal("Shift Scroll Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTicks(2);

		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 0);
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		try {
			context.waitTick();
			context.getInput().scroll(-1.0);
			context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).getCount() == 60);
			context.waitTicks(2);
		} finally {
			context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		}

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.OAK_PLANKS, 60, "player merged all 60 Oak Planks");
			assertSlot(matchChest.getItem(1), Items.DIRT, 5, "unrelated Dirt untouched in chest");
			if (!matchChest.getItem(0).isEmpty() || !matchChest.getItem(4).isEmpty() || !matchChest.getItem(12).isEmpty()) {
				throw new AssertionError("Expected all Oak Planks stacks to be pulled from chest");
			}
		});

		// Shift + Scroll UP from player pushes all Oak Planks back into chest.
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		try {
			context.waitTick();
			context.getInput().scroll(1.0);
			context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).isEmpty());
			context.waitTicks(2);
		} finally {
			context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		}

		singleplayer.getServer().runOnServer(server -> {
			assertSlot(matchChest.getItem(0), Items.OAK_PLANKS, 60, "chest received all 60 Oak Planks back");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 3. Chest: Shift + Left-Click Drag sweeps multiple different item types and locks side direction.
		SimpleContainer dragChest = new SimpleContainer(27);
		dragChest.setItem(0, new ItemStack(Items.APPLE, 4));
		dragChest.setItem(1, new ItemStack(Items.STONE, 12));
		dragChest.setItem(2, new ItemStack(Items.TORCH, 8));
		dragChest.setItem(3, new ItemStack(Items.DIAMOND, 2));
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.STICK, 5));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, dragChest),
					Component.literal("Drag Sweep Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTicks(2);

		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 0);
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		try {
			context.waitTicks(2);
			hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 1);
			hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 2);
			hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 3);
			// Intentionally cross into player inventory slot 9: direction lock must prevent pushing Stick back into chest!
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		} finally {
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		}
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			for (int i = 0; i < 4; i++) {
				if (!dragChest.getItem(i).isEmpty()) {
					throw new AssertionError("Expected drag chest slot " + i + " to be swept empty, got " + dragChest.getItem(i));
				}
			}
			assertSlot(player.getInventory().getItem(9), Items.STICK, 5, "player Stick untouched across drag boundary");
			assertSlot(player.getInventory().getItem(10), Items.APPLE, 4, "swept Apple");
			assertSlot(player.getInventory().getItem(11), Items.STONE, 12, "swept Stone");
			assertSlot(player.getInventory().getItem(12), Items.TORCH, 8, "swept Torch");
			assertSlot(player.getInventory().getItem(13), Items.DIAMOND, 2, "swept Diamond");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 4. Chest: Space + Left-Click on any item transfers whole inventory (Space alone / empty slot / hotbar do nothing + partial-fit overflow).
		SimpleContainer spaceChest = new SimpleContainer(27);
		spaceChest.setItem(0, new ItemStack(Items.STONE, 10));
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.TORCH, 7));
			player.getInventory().setItem(9, new ItemStack(Items.APPLE, 3));
			player.getInventory().setItem(10, new ItemStack(Items.DIRT, 5));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, spaceChest),
					Component.literal("Space Transfer Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTicks(2);

		// Pressing Space alone (without clicking) must do nothing.
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.getInput().pressKey(QuickItemTransfer.transferAllKey());
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.APPLE, 3, "Space alone without click must not transfer");
		});

		// Space + Left-Click on an EMPTY main inventory slot (11) must do nothing.
		spaceClickSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 11);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.APPLE, 3, "Space + click on empty slot must not transfer");
		});

		// Space + Left-Click on hotbar slot 0 must do nothing (hotbar untouched & cursor stays empty).
		spaceClickSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.TORCH, 7, "hotbar untouched on Space + click over hotbar");
			assertSlot(player.getInventory().getItem(9), Items.APPLE, 3, "main inv untouched when Space + clicking hotbar");
			if (!player.containerMenu.getCarried().isEmpty()) {
				throw new AssertionError("Expected empty cursor after Space + clicking hotbar");
			}
		});

		// Space + Left-Click on any main inventory item (slot 10 Dirt): moves Apple & Dirt to chest, leaves hotbar Torch untouched.
		spaceClickSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 10);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).isEmpty() && client.player.getInventory().getItem(10).isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.TORCH, 7, "hotbar Torch untouched after Space + click push");
			assertSlot(spaceChest.getItem(0), Items.STONE, 10, "chest Stone");
			assertSlot(spaceChest.getItem(1), Items.APPLE, 3, "chest Apple");
			assertSlot(spaceChest.getItem(2), Items.DIRT, 5, "chest Dirt");
		});

		// Space + Left-Click on any chest item (slot 2 Dirt): pulls all chest items into main inventory (9..35), hotbar (0..8) untouched.
		spaceClickSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 2);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.TORCH, 7, "hotbar slot 0 untouched");
			for (int i = 1; i < 9; i++) {
				if (!player.getInventory().getItem(i).isEmpty()) {
					throw new AssertionError("Expected hotbar slot " + i + " to remain untouched by Space + click, got " + player.getInventory().getItem(i));
				}
			}
			assertSlot(player.getInventory().getItem(9), Items.STONE, 10, "main inv Stone");
			assertSlot(player.getInventory().getItem(10), Items.APPLE, 3, "main inv Apple");
			assertSlot(player.getInventory().getItem(11), Items.DIRT, 5, "main inv Dirt");
		});

		// Overflow test: 5 stacks in chest, only 2 empty main inv slots (hotbar has empty slots) -> only 2 move, hotbar untouched.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			for (int i = 9; i < 34; i++) {
				player.getInventory().setItem(i, new ItemStack(Items.STICK, 1));
			}
			for (int i = 0; i < 5; i++) {
				spaceChest.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
			}
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitTicks(3);

		spaceClickSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 0);
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			for (int i = 0; i < 9; i++) {
				if (!player.getInventory().getItem(i).isEmpty()) {
					throw new AssertionError("Expected hotbar slot " + i + " to stay empty on Space overflow");
				}
			}
			assertSlot(player.getInventory().getItem(34), Items.COBBLESTONE, 64, "main inv slot 34 filled");
			assertSlot(player.getInventory().getItem(35), Items.COBBLESTONE, 64, "main inv slot 35 filled");
			assertSlot(spaceChest.getItem(2), Items.COBBLESTONE, 64, "overflow stack 2 remained in chest");
			assertSlot(spaceChest.getItem(4), Items.COBBLESTONE, 64, "overflow stack 4 remained in chest");
			if (!player.containerMenu.getCarried().isEmpty()) {
				throw new AssertionError("Expected empty cursor after Space overflow");
			}
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 5. Special-slot container: Furnace (validity + fuel-before-material priority + result slot + Smoker).
		SimpleContainer furnace = new SimpleContainer(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.TORCH, 5));
			player.getInventory().setItem(9, new ItemStack(Items.EGG, 16));
			player.getInventory().setItem(10, new ItemStack(Items.OAK_LOG, 64));
			player.getInventory().setItem(11, new ItemStack(Items.OAK_LOG, 32));
			player.getInventory().setItem(12, new ItemStack(Items.COAL, 8));
			player.getInventory().setItem(13, new ItemStack(Items.RAW_IRON, 10));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new FurnaceMenu(id, inv, furnace, new SimpleContainerData(4)),
					Component.literal("Test Furnace")
			));
		});
		context.waitForScreen(FurnaceScreen.class);
		context.waitTicks(2);

		// Egg cannot go into fuel OR material (and must NOT jump to hotbar).
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.getInput().scroll(1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.EGG, 16, "Egg rejected by Furnace");
			if (!furnace.getItem(0).isEmpty() || !furnace.getItem(1).isEmpty()) {
				throw new AssertionError("Expected Furnace to remain empty after pushing Egg");
			}
		});

		// Scroll UP 1 Oak Log -> MUST go into Fuel slot (1), NOT Material slot (0)!
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 10);
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(1).getItem().getCount() == 1);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(furnace.getItem(1), Items.OAK_LOG, 1, "Furnace fuel received Oak Log first");
			if (!furnace.getItem(0).isEmpty()) {
				throw new AssertionError("Expected Furnace material slot to remain empty while fuel has space");
			}
		});

		// Shift + Scroll UP Oak Log -> fills Fuel slot (1) to 64, then spills remaining 32 into Material slot (0)!
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		try {
			context.waitTick();
			context.getInput().scroll(1.0);
			context.waitFor(client -> client.player != null
					&& client.player.containerMenu.getSlot(1).getItem().getCount() == 64
					&& client.player.containerMenu.getSlot(0).getItem().getCount() == 32);
			context.waitTicks(2);
		} finally {
			context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		}
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(furnace.getItem(1), Items.OAK_LOG, 64, "Furnace fuel filled to 64 Oak Logs");
			assertSlot(furnace.getItem(0), Items.OAK_LOG, 32, "Furnace material received overflow 32 Oak Logs");
		});

		// Clear Material slot 0; pushing Coal when Fuel slot 1 is full must NOT put Coal into Material slot 0!
		singleplayer.getServer().runOnServer(server -> furnace.setItem(0, ItemStack.EMPTY));
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().isEmpty());
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 12);
		context.getInput().scroll(1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(12), Items.COAL, 8, "Coal stays in player inv when fuel full");
			if (!furnace.getItem(0).isEmpty()) {
				throw new AssertionError("Coal must NOT spill into Furnace material slot");
			}
		});

		// Push Raw Iron via Shift + Scroll UP -> goes into Material slot 0!
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 13);
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		try {
			context.waitTick();
			context.getInput().scroll(1.0);
			context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().is(Items.RAW_IRON));
			context.waitTicks(2);
		} finally {
			context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		}
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(furnace.getItem(0), Items.RAW_IRON, 10, "Raw Iron inserted into Furnace material slot");
			// Also populate FurnaceResultSlot (2) to verify Space pulls smelted output cleanly without touching hotbar.
			furnace.setItem(2, new ItemStack(Items.IRON_INGOT, 5));
		});
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(2).getItem().is(Items.IRON_INGOT));

		spaceClickSlot(context, slot -> slot.index == 2);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(2).getItem().isEmpty());
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!furnace.getItem(0).isEmpty() || !furnace.getItem(1).isEmpty() || !furnace.getItem(2).isEmpty()) {
				throw new AssertionError("Expected Space over Furnace to empty all 3 furnace slots");
			}
			assertSlot(player.getInventory().getItem(0), Items.TORCH, 5, "hotbar Torch untouched on Furnace Space");
			for (int i = 1; i < 9; i++) {
				if (!player.getInventory().getItem(i).isEmpty()) {
					throw new AssertionError("Expected hotbar slot " + i + " untouched on Furnace Space");
				}
			}
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// Smoker check: accepts Raw Beef in material, rejects Raw Iron, and Oak Log goes to fuel ONLY (not material).
		SimpleContainer smoker = new SimpleContainer(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.RAW_IRON, 5));
			player.getInventory().setItem(10, new ItemStack(Items.BEEF, 6));
			player.getInventory().setItem(11, new ItemStack(Items.OAK_LOG, 64));
			player.getInventory().setItem(12, new ItemStack(Items.OAK_LOG, 10));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new SmokerMenu(id, inv, smoker, new SimpleContainerData(4)),
					Component.literal("Test Smoker")
			));
		});
		context.waitForScreen(SmokerScreen.class);
		context.waitTicks(2);

		spaceClickSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().is(Items.BEEF));
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(smoker.getItem(0), Items.BEEF, 6, "Smoker accepted Raw Beef");
			assertSlot(smoker.getItem(1), Items.OAK_LOG, 64, "Smoker accepted Oak Log as fuel");
			assertSlot(player.getInventory().getItem(9), Items.RAW_IRON, 5, "Smoker rejected Raw Iron");
			assertSlot(player.getInventory().getItem(12), Items.OAK_LOG, 10, "Smoker did not spill extra Oak Log into material");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 6. Special-slot container: Brewing Stand (Blaze Powder prioritizes Fuel slot 4 over Ingredient slot 3).
		SimpleContainer brewing = new SimpleContainer(5);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.EGG, 4));
			player.getInventory().setItem(10, new ItemStack(Items.BLAZE_POWDER, 64));
			player.getInventory().setItem(11, new ItemStack(Items.BLAZE_POWDER, 10));
			player.getInventory().setItem(12, PotionContents.createItemStack(Items.POTION, Potions.WATER));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new BrewingStandMenu(id, inv, brewing, new SimpleContainerData(4)),
					Component.literal("Test Brewing Stand")
			));
		});
		context.waitForScreen(BrewingStandScreen.class);
		context.waitTicks(2);

		spaceClickSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(4).getItem().is(Items.BLAZE_POWDER));
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.EGG, 4, "Brewing Stand rejected Egg");
			assertSlot(brewing.getItem(4), Items.BLAZE_POWDER, 64, "Brewing Stand fuel filled first");
			assertSlot(brewing.getItem(3), Items.BLAZE_POWDER, 10, "Brewing Stand ingredient received overflow Blaze Powder");
			assertSlot(brewing.getItem(0), Items.POTION, 1, "Brewing Stand potion slot received Water Bottle");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 7. Bundle & Shulker Box edge cases: non-empty Bundle scroll preserved, Shift+Scroll moves Bundle intact, Shulker rejects Shulker.
		SimpleContainer bundleChest = new SimpleContainer(27);
		ItemStack filledBundle = new ItemStack(Items.BUNDLE);
		filledBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
				new ItemStackTemplate(Items.APPLE, 4),
				new ItemStackTemplate(Items.STONE, 8)
		)));
		bundleChest.setItem(0, filledBundle);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, bundleChest),
					Component.literal("Bundle Chest")
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTicks(2);

		// Plain scroll on non-empty Bundle must preserve vanilla Bundle item selection (Bundle stays in chest).
		hoverSlot(context, slot -> !(slot.container instanceof net.minecraft.world.entity.player.Inventory) && slot.getContainerSlot() == 0);
		context.getInput().scroll(-1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(bundleChest.getItem(0), Items.BUNDLE, 1, "non-empty Bundle stays in chest on plain scroll");
		});

		// Shift + Scroll DOWN moves the non-empty Bundle intact into player inventory (neither extracting nor losing items).
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		try {
			context.waitTick();
			context.getInput().scroll(-1.0);
			context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).is(Items.BUNDLE));
			context.waitTicks(2);
		} finally {
			context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		}
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			ItemStack moved = player.getInventory().getItem(9);
			assertSlot(moved, Items.BUNDLE, 1, "Bundle moved to player inventory");
			BundleContents contents = moved.get(DataComponents.BUNDLE_CONTENTS);
			if (contents == null || contents.size() != 2) {
				throw new AssertionError("Expected Bundle contents intact after transfer, got " + contents);
			}
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// Shulker Box container rejects Shulker Box item cleanly without cursor leak.
		SimpleContainer shulkerInv = new SimpleContainer(27);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(10, new ItemStack(Items.DIAMOND, 3));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new ShulkerBoxMenu(id, inv, shulkerInv),
					Component.literal("Shulker Guard")
			));
		});
		context.waitForScreen(ShulkerBoxScreen.class);
		context.waitTicks(2);

		spaceClickSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().is(Items.DIAMOND));
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.SHULKER_BOX, 1, "Shulker Box rejected by Shulker Box container");
			assertSlot(shulkerInv.getItem(0), Items.DIAMOND, 3, "Diamond accepted by Shulker Box container");
			if (!player.containerMenu.getCarried().isEmpty()) {
				throw new AssertionError("Expected empty cursor after Shulker Box transfer");
			}
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 8. Constraint: Crafting interfaces unsupported & Anvil text box captures Space.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.CRAFTING_TABLE));
			player.getInventory().setItem(9, new ItemStack(Items.OAK_PLANKS, 16));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			PortableWorkstation.CRAFTING_TABLE.open(player);
		});
		context.waitForScreen(CraftingScreen.class);
		context.waitTicks(2);

		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.getInput().scroll(1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.OAK_PLANKS, 16, "Crafting Table must NOT quick-transfer");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// Anvil rename box focused: pressing Space while hovering player inventory must NOT trigger transfer.
		BlockPos[] anvilPos = new BlockPos[1];
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			anvilPos[0] = player.blockPosition().offset(0, 0, 1);
			player.level().setBlockAndUpdate(anvilPos[0], Blocks.ANVIL.defaultBlockState());
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.DIAMOND_SWORD));
			player.getInventory().setItem(10, new ItemStack(Items.IRON_INGOT, 4));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new AnvilMenu(id, inv, ContainerLevelAccess.create(player.level(), anvilPos[0])),
					Component.literal("Test Anvil")
			));
		});
		context.waitForScreen(AnvilScreen.class);
		context.waitTicks(2);

		// Put sword into Anvil slot 0 via scroll UP (makes Anvil rename EditBox editable & focused!).
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 9);
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().is(Items.DIAMOND_SWORD));
		context.waitTicks(2);

		// Now with rename box focused/editable, Space + Left-Click must NOT bulk-transfer (acts as normal click).
		spaceClickSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 10);
		context.waitTicks(2);
		// Put carried Iron Ingot back if normal click picked it up, and confirm Anvil slot 1 remained empty.
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (!screen.getMenu().getCarried().isEmpty()) {
				for (Slot slot : screen.getMenu().slots) {
					if (slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 10) {
						((dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess) screen).inventorytweaks$clickSlot(
								slot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP
						);
						break;
					}
				}
			}
		});
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(10), Items.IRON_INGOT, 4, "Anvil EditBox captured Space + Click");
			if (!player.containerMenu.getSlot(1).getItem().isEmpty()) {
				throw new AssertionError("Expected Anvil slot 1 to remain empty when EditBox captures Space");
			}
			player.level().setBlockAndUpdate(anvilPos[0], Blocks.AIR.defaultBlockState());
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);
	}

	private static void spaceClickSlot(ClientGameTestContext context, java.util.function.Predicate<Slot> matcher) {
		hoverSlot(context, matcher);
		context.getInput().holdKey(QuickItemTransfer.transferAllKey());
		try {
			context.waitTick();
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		} finally {
			context.getInput().releaseKey(QuickItemTransfer.transferAllKey());
		}
	}

	private static void testQuickContainerInsertAndHighlights(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer
	) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());

		// 1. Indicators (Green/White/Red) + Direction 1 recursive insert (Ender Chest -> Shulker -> Bundle).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			// Slot 9: Shulker with Diamond x10 (GREEN)
			ItemStack greenShulker = new ItemStack(Items.SHULKER_BOX);
			greenShulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 10))));
			player.getInventory().setItem(9, greenShulker);

			// Slot 10: Empty Shulker (WHITE)
			player.getInventory().setItem(10, new ItemStack(Items.SHULKER_BOX));

			// Slot 11: 27/27 full Stone Shulker (RED)
			List<ItemStack> fullStone = new java.util.ArrayList<>(27);
			for (int i = 0; i < 27; i++) {
				fullStone.add(new ItemStack(Items.STONE, 64));
			}
			ItemStack redShulker = new ItemStack(Items.SHULKER_BOX);
			redShulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(fullStone));
			player.getInventory().setItem(11, redShulker);

			// Slot 12: Bundle with Diamond x4 (GREEN)
			ItemStack greenBundle = new ItemStack(Items.BUNDLE);
			greenBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.DIAMOND, 4))));
			player.getInventory().setItem(12, greenBundle);

			// Slot 13: 64/64 full Stick Bundle (RED)
			ItemStack redBundle = new ItemStack(Items.BUNDLE);
			redBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.STICK, 64))));
			player.getInventory().setItem(13, redBundle);

			// Slot 14: Ender Chest whose EC holds Shulker -> Bundle -> Diamond x5 (GREEN)
			ItemStack ecBundle = new ItemStack(Items.BUNDLE);
			ecBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.DIAMOND, 5))));
			ItemStack ecShulker = new ItemStack(Items.SHULKER_BOX);
			ecShulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(ecBundle)));
			player.getEnderChestInventory().setItem(0, ecShulker);
			player.getInventory().setItem(14, new ItemStack(Items.ENDER_CHEST));

			// Slot 15: Diamond x20 to pick up onto cursor; Slot 16: Emerald x12; Slot 17: Dirt x8
			player.getInventory().setItem(15, new ItemStack(Items.DIAMOND, 20));
			player.getInventory().setItem(16, new ItemStack(Items.EMERALD, 12));
			player.getInventory().setItem(17, new ItemStack(Items.DIRT, 8));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& !client.player.getEnderChestInventory().isEmpty()
				&& client.player.getInventory().getItem(15).is(Items.DIAMOND));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);

		// Pick up Diamond x20 onto cursor.
		clickInventorySlot(context, 15, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.DIAMOND));
		context.waitTicks(2);

		// Assert all 6 container indicators and capture screenshot.
		assertSlotIndicator(context, 9, Indicator.GREEN);
		assertSlotIndicator(context, 10, Indicator.WHITE);
		assertSlotIndicator(context, 11, Indicator.RED);
		assertSlotIndicator(context, 12, Indicator.GREEN);
		assertSlotIndicator(context, 13, Indicator.RED);
		assertSlotIndicator(context, 14, Indicator.GREEN);
		context.takeScreenshot("quick_insert_indicators");

		// Right-click Ender Chest (slot 14) -> Diamond x20 inserts recursively into EC -> Shulker -> Bundle (5 + 20 = 25).
		clickInventorySlot(context, 14, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			ItemStack ecShulker = player.getEnderChestInventory().getItem(0);
			ItemStack ecBundle = ecShulker.get(DataComponents.CONTAINER).copyOne();
			List<ItemStack> bundleItems = ecBundle.get(DataComponents.BUNDLE_CONTENTS).itemCopies().toList();
			assertSlot(bundleItems.get(0), Items.DIAMOND, 25, "EC -> Shulker -> Bundle merged 25 Diamonds");
		});

		// Pick up Emerald x12, right-click empty Shulker (slot 10) -> inserted cleanly.
		clickInventorySlot(context, 16, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.EMERALD));
		clickInventorySlot(context, 10, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			ItemStack stored = player.getInventory().getItem(10).get(DataComponents.CONTAINER).copyOne();
			assertSlot(stored, Items.EMERALD, 12, "empty Shulker received Emerald x12");
		});

		// Pick up Dirt x8, right-click 27/27 full Shulker (slot 11) -> fails cleanly (Dirt stays on cursor), then return Dirt.
		clickInventorySlot(context, 17, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.DIRT));
		clickInventorySlot(context, 11, 1);
		context.waitTicks(2);
		context.runOnClient(client -> {
			assertSlot(client.player.containerMenu.getCarried(), Items.DIRT, 8, "Dirt stays on cursor after clicking RED Shulker");
		});
		clickInventorySlot(context, 17, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 2. Upward bubbling (nested Bundle -> parent Shulker) and partial overflow (GREEN -> RED).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			ItemStack nestedBundle = new ItemStack(Items.BUNDLE);
			nestedBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.OAK_PLANKS, 50))));

			List<ItemStack> slots = new java.util.ArrayList<>(27);
			slots.add(nestedBundle); // slot 0: Bundle with 50 Oak Planks (room for 14)
			for (int i = 1; i <= 25; i++) {
				slots.add(new ItemStack(Items.STONE, 64)); // slots 1..25: full Stone
			}
			// slot 26: empty (room for 64 Oak Planks on bubble-up!)
			slots.add(ItemStack.EMPTY);

			ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
			shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(slots));
			player.getInventory().setItem(9, shulker);
			player.getInventory().setItem(10, new ItemStack(Items.OAK_PLANKS, 32));
			player.getInventory().setItem(11, new ItemStack(Items.OAK_PLANKS, 64));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).is(Items.SHULKER_BOX));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);

		// Pick up Oak Planks x32 -> right-click Shulker: 14 fill Bundle (64/64), 18 bubble up to Shulker slot 26!
		clickInventorySlot(context, 10, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.OAK_PLANKS));
		assertSlotIndicator(context, 9, Indicator.GREEN);
		clickInventorySlot(context, 9, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> slots = player.getInventory().getItem(9).get(DataComponents.CONTAINER).itemCopies().toList();
			List<ItemStack> bundleItems = slots.get(0).get(DataComponents.BUNDLE_CONTENTS).itemCopies().toList();
			assertSlot(bundleItems.get(0), Items.OAK_PLANKS, 64, "nested Bundle filled to 64");
			assertSlot(slots.get(26), Items.OAK_PLANKS, 18, "bubbled remainder 18 into parent Shulker slot 26");
		});

		// Now pick up Oak Planks x64: Bundle is 64/64 full, Shulker slot 26 has 18 (room for 46) -> 46 bubble up, 18 stay on cursor, indicator flips to RED!
		clickInventorySlot(context, 11, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 64);
		assertSlotIndicator(context, 9, Indicator.GREEN);
		clickInventorySlot(context, 9, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 18);
		context.waitTicks(2);
		assertSlotIndicator(context, 9, Indicator.RED);

		// Put remaining 18 back into slot 11.
		clickInventorySlot(context, 11, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 3. Direction 2 (cursor container -> clicked item) + Auto-Refill GUI guard + Nesting rules + Nested Bundle weight cap + Vanilla Bundle extract.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));

			player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 32)); // active hotbar slot (tests Auto-Refill guard!)
			player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64)); // reserve Cobblestone
			player.getInventory().setItem(9, new ItemStack(Items.SHULKER_BOX)); // cursor Shulker
			player.getInventory().setItem(10, new ItemStack(Items.ENDER_CHEST)); // cursor Ender Chest
			player.getInventory().setItem(11, new ItemStack(Items.IRON_INGOT, 16));
			player.getInventory().setItem(12, new ItemStack(Items.BUNDLE)); // Bundle to pull into Shulker
			player.getInventory().setItem(13, new ItemStack(Items.SHULKER_BOX)); // second Shulker (must reject nesting!)

			// Outer Bundle at 60/64 weight (Stick x52 + Inner Bundle(Oak Planks x4) = 52/64 + 4/64 + 4/64 = 60/64, remaining 4/64).
			ItemStack innerBundle = new ItemStack(Items.BUNDLE);
			innerBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.OAK_PLANKS, 4))));
			ItemStack outerBundle = new ItemStack(Items.BUNDLE);
			outerBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
					new ItemStackTemplate(Items.STICK, 52),
					ItemStackTemplate.fromNonEmptyStack(innerBundle)
			)));
			player.getInventory().setItem(14, outerBundle);
			player.getInventory().setItem(15, new ItemStack(Items.OAK_PLANKS, 10));

			// Non-empty Bundle for vanilla empty-cursor right-click extract coexistence test.
			ItemStack extractBundle = new ItemStack(Items.BUNDLE);
			extractBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.APPLE, 3))));
			player.getInventory().setItem(16, extractBundle);
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(16).is(Items.BUNDLE));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);

		// Pick up Shulker Box (slot 9) onto cursor.
		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.SHULKER_BOX));

		// Holding Shulker Box: second Shulker (13) is RED, Bundle (12) is RED, Ender Chest (10) is WHITE.
		assertSlotIndicator(context, 13, Indicator.RED);
		assertSlotIndicator(context, 12, Indicator.RED);
		assertSlotIndicator(context, 10, Indicator.WHITE);

		// Right-click hotbar slot 0 (Cobblestone x32) while holding Shulker -> pulls into Shulker, hotbar 0 stays empty (no Auto-Refill!).
		clickInventorySlot(context, 0, 1);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(0).isEmpty());
		context.waitTicks(2);

		// Right-click second Shulker (slot 13) -> nesting rejected, both Shulkers remain separate.
		clickInventorySlot(context, 13, 1);
		context.waitTicks(2);

		// Right-click Bundle (slot 12) while holding Shulker -> pulls Bundle INTO cursor Shulker!
		clickInventorySlot(context, 12, 1);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(12).isEmpty());
		context.waitTicks(2);

		// Right-click Ender Chest (slot 10) while holding Shulker -> inserts cursor Shulker INTO Ender Chest!
		clickInventorySlot(context, 10, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getInventory().getItem(0).isEmpty()) {
				throw new AssertionError("Expected hotbar slot 0 to stay empty (no Auto-Refill on GUI pull)");
			}
			assertSlot(player.getInventory().getItem(13), Items.SHULKER_BOX, 1, "second Shulker not nested into first Shulker");
			ItemStack ecShulker = player.getEnderChestInventory().getItem(0);
			assertSlot(ecShulker, Items.SHULKER_BOX, 1, "Shulker inserted into Ender Chest");
			List<ItemStack> shulkerSlots = ecShulker.get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(shulkerSlots.get(0), Items.COBBLESTONE, 32, "Shulker pulled Cobblestone x32");
			assertSlot(shulkerSlots.get(1), Items.BUNDLE, 1, "Shulker pulled Bundle");
		});

		// Pick up Ender Chest (slot 10) onto cursor, right-click Iron Ingot (slot 11) -> pulls into Ender Chest, then return Ender Chest.
		clickInventorySlot(context, 10, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.ENDER_CHEST));
		clickInventorySlot(context, 11, 1);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(11).isEmpty());
		clickInventorySlot(context, 10, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getEnderChestInventory().getItem(1), Items.IRON_INGOT, 16, "Ender Chest pulled Iron Ingot x16");
		});

		// Nested Bundle weight cap: Outer Bundle has 4/64 remaining -> inserting Oak Planks x10 adds only 4 into Inner Bundle, leaves 6 on cursor, flips RED.
		clickInventorySlot(context, 15, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 10);
		assertSlotIndicator(context, 14, Indicator.GREEN);
		clickInventorySlot(context, 14, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 6);
		context.waitTicks(2);
		assertSlotIndicator(context, 14, Indicator.RED);
		clickInventorySlot(context, 15, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> outerItems = player.getInventory().getItem(14).get(DataComponents.BUNDLE_CONTENTS).itemCopies().toList();
			List<ItemStack> innerItems = outerItems.get(1).get(DataComponents.BUNDLE_CONTENTS).itemCopies().toList();
			assertSlot(innerItems.get(0), Items.OAK_PLANKS, 8, "Inner Bundle capped at 4 + 4 = 8 Oak Planks by Outer Bundle weight");
		});

		// Vanilla Bundle empty-cursor right-click extract STILL works!
		clickInventorySlot(context, 16, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.APPLE));
		clickInventorySlot(context, 11, 0); // deposit extracted Apple into empty slot 11 before closing
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		context.setScreen(() -> null);
		context.waitForScreen(null);

		// 4. Right-click drag (sliding) with a cursor Shulker Box + starting from empty slot + item sliding across two Shulker Boxes.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			player.getInventory().setItem(9, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(10, new ItemStack(Items.APPLE, 4));
			// slot 11 intentionally empty (must NOT drop Shulker Box mid-slide!)
			player.getInventory().setItem(12, new ItemStack(Items.ENDER_CHEST)); // must NOT swallow cursor Shulker mid-slide!
			player.getInventory().setItem(13, new ItemStack(Items.SHULKER_BOX)); // incompatible, must be skipped cleanly
			player.getInventory().setItem(14, new ItemStack(Items.STONE, 12));
			player.getInventory().setItem(15, new ItemStack(Items.TORCH, 8));
			// slot 16 empty, slot 17 Dirt x6 (test starting right-click drag on empty slot 16 -> slot 17)
			player.getInventory().setItem(17, new ItemStack(Items.DIRT, 6));

			// Row 2: item sliding across two Shulker Boxes (slot 18 has room for 10 Oak Planks, slot 19 empty, slot 20 Oak Planks x64)
			List<ItemStack> almostFull = new java.util.ArrayList<>(27);
			for (int i = 0; i < 26; i++) {
				almostFull.add(new ItemStack(Items.COBBLESTONE, 64));
			}
			almostFull.add(new ItemStack(Items.OAK_PLANKS, 54)); // room for 10
			ItemStack partialShulker = new ItemStack(Items.SHULKER_BOX);
			partialShulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(almostFull));
			player.getInventory().setItem(18, partialShulker);
			player.getInventory().setItem(19, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(20, new ItemStack(Items.OAK_PLANKS, 64));
			dev.nikman.inventorytweaks.refill.AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(20).is(Items.OAK_PLANKS));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);

		// Pick up Shulker Box (slot 9) onto cursor.
		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.SHULKER_BOX));
		context.waitTicks(2);

		// Hold Right-Click on slot 10 (Apple) and slide across slots 11 (empty), 12 (EC), 13 (Shulker), 14 (Stone), 15 (Torch).
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 10);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		try {
			context.waitTicks(2);
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 11);
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 12);
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 13);
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 14);
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 15);
		} finally {
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		}
		context.waitTicks(2);

		// Start a second right-click drag from EMPTY slot 16 and slide onto slot 17 (Dirt x6).
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 16);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		try {
			context.waitTicks(2);
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 17);
		} finally {
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		}
		context.waitTicks(2);

		// Put cursor Shulker Box back into slot 9.
		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.SHULKER_BOX, 1, "Shulker Box returned to slot 9");
			assertSlot(player.getInventory().getItem(12), Items.ENDER_CHEST, 1, "Ender Chest untouched during Shulker slide");
			assertSlot(player.getInventory().getItem(13), Items.SHULKER_BOX, 1, "second Shulker skipped during Shulker slide");
			if (!player.getInventory().getItem(10).isEmpty()
					|| !player.getInventory().getItem(14).isEmpty()
					|| !player.getInventory().getItem(15).isEmpty()
					|| !player.getInventory().getItem(17).isEmpty()) {
				throw new AssertionError("Expected all swept items to be pulled into Shulker Box");
			}
			List<ItemStack> scooped = player.getInventory().getItem(9).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(scooped.get(0), Items.APPLE, 4, "slid Apple");
			assertSlot(scooped.get(1), Items.STONE, 12, "slid Stone");
			assertSlot(scooped.get(2), Items.TORCH, 8, "slid Torch");
			assertSlot(scooped.get(3), Items.DIRT, 6, "slid Dirt starting from empty slot");
		});

		// Pick up Oak Planks x64 (slot 20) and right-click slide across Shulker 18 (takes 10) -> Shulker 19 (takes 54).
		clickInventorySlot(context, 20, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 64);
		hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 18);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		try {
			context.waitTicks(2);
			hoverSlot(context, slot -> slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == 19);
		} finally {
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		}
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> s18 = player.getInventory().getItem(18).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(s18.get(26), Items.OAK_PLANKS, 64, "first Shulker topped up to 64 on item slide");
			ItemStack s19 = player.getInventory().getItem(19).get(DataComponents.CONTAINER).copyOne();
			assertSlot(s19, Items.OAK_PLANKS, 54, "second Shulker received remaining 54 on item slide");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);
	}

	private static void clickInventorySlot(ClientGameTestContext context, int containerSlot, int buttonNum) {
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == containerSlot) {
					((dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess) screen).inventorytweaks$clickSlot(
							slot, buttonNum, net.minecraft.world.inventory.ContainerInput.PICKUP
					);
					return;
				}
			}
			throw new AssertionError("Inventory slot not found: " + containerSlot);
		});
	}

	private static void assertSlotIndicator(ClientGameTestContext context, int containerSlot, Indicator expected) {
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.container instanceof net.minecraft.world.entity.player.Inventory && slot.getContainerSlot() == containerSlot) {
					Indicator actual = ContainerIndicatorOverlay.getDisplayedIndicator(screen, slot);
					if (actual != expected) {
						throw new AssertionError("Expected slot " + containerSlot + " indicator " + expected + " but got " + actual);
					}
					return;
				}
			}
			throw new AssertionError("Inventory slot not found: " + containerSlot);
		});
	}

	private static void hoverSlot(ClientGameTestContext context, java.util.function.Predicate<Slot> matcher) {
		double[] coords = context.computeOnClient(client -> {
			if (!(client.gui.screen() instanceof AbstractContainerScreen<?> screen)) {
				throw new AssertionError("Expected AbstractContainerScreen");
			}
			dev.nikman.inventorytweaks.workstation.WorkstationStrip.ContainerPos pos =
					(dev.nikman.inventorytweaks.workstation.WorkstationStrip.ContainerPos) screen;
			for (Slot slot : screen.getMenu().slots) {
				if (slot.isActive() && matcher.test(slot)) {
					double scale = client.getWindow().getGuiScale();
					double screenX = (pos.inventorytweaks$getLeftPos() + slot.x + 8) * scale;
					double screenY = (pos.inventorytweaks$getTopPos() + slot.y + 8) * scale;
					return new double[]{screenX, screenY};
				}
			}
			throw new AssertionError("Matching slot not found");
		});
		context.getInput().setCursorPos(coords[0], coords[1]);
		context.waitTicks(2);
	}

	private static void assertSlot(ItemStack stack, Item expectedItem, int expectedCount, String label) {
		if (!stack.is(expectedItem) || stack.getCount() != expectedCount) {
			throw new AssertionError("Expected " + label + " to be " + expectedItem + " x" + expectedCount + " but got " + stack);
		}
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
		config.invertScrollDirection = false;
		config.inventoryWorkstations = false;
		config.maxContainerDepth = 0;
		config.sourceInventory = true;
		config.sourceBundles = true;
		config.sourceShulkerBoxes = true;
		config.sourceEnderChest = true;
	}
}
