package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.config.ModConfigScreen;
import dev.nikman.inventorytweaks.sort.InventorySorter;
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
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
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
		config.inventoryWorkstations = false;
		config.maxContainerDepth = 0;
		config.sourceInventory = true;
		config.sourceBundles = true;
		config.sourceShulkerBoxes = true;
		config.sourceEnderChest = true;
	}
}
