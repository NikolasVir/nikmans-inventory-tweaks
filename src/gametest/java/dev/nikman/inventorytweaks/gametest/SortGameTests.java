package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;

import static dev.nikman.inventorytweaks.gametest.GameTestSupport.*;

@SuppressWarnings("UnstableApiUsage")
final class SortGameTests {
	private SortGameTests() {
	}

	static void runAll(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		ensureSurvival(context, singleplayer);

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

		// Hover actual hotbar slot 0 first: pressing sort must NOT sort hotbar or main inventory.
		hoverSlot(context, playerSlot(0));
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			if (!client.player.getInventory().getItem(9).is(Items.STONE)) {
				throw new AssertionError("Expected hovering hotbar to leave main inventory unsorted");
			}
		});

		// Hover main inventory slot 9 and press sort key.
		hoverSlot(context, playerSlot(9));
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

		closeScreen(context);

		// 2. Open a chest container: hovering chest sorts only chest; hovering player inventory sorts only player inventory.
		SimpleContainer chest = new SimpleContainer(27);
		chest.setItem(0, new ItemStack(Items.SPRUCE_PLANKS, 40));
		chest.setItem(1, new ItemStack(Items.COBBLESTONE, 12));
		chest.setItem(2, new ItemStack(Items.SPRUCE_PLANKS, 40));
		chest.setItem(5, new ItemStack(Items.APPLE, 3));

		openThreeRowChest(context, singleplayer, chest, "Test Chest", player -> {
			player.getInventory().setItem(0, new ItemStack(Items.STICK, 4));
			player.getInventory().setItem(10, new ItemStack(Items.TORCH, 5));
			player.getInventory().setItem(11, new ItemStack(Items.DIRT, 3));
		});

		hoverSlot(context, containerSlot(0));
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

		hoverSlot(context, playerSlot(10));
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

		// 3. Sort a Shulker Box containing a Bundle + all 6 workstations + Ender Chest: Bundle must NOT swallow items.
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

		hoverSlot(context, containerSlot(6));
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

		closeScreen(context);

		// 4. 100% FULL 27-slot container with a Bundle (0 empty slots): hotbar SWAP fallback sorts cleanly & preserves hotbar.
		SimpleContainer fullChest = new SimpleContainer(27);
		for (int i = 0; i < 25; i++) {
			fullChest.setItem(i, new ItemStack(Items.STONE, 64));
		}
		fullChest.setItem(25, new ItemStack(Items.BUNDLE));
		fullChest.setItem(26, new ItemStack(Items.APPLE, 12));

		openThreeRowChest(context, singleplayer, fullChest, "Full Chest", player ->
				player.getInventory().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE)));

		hoverSlot(context, containerSlot(25));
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

		hoverSlot(context, containerSlot(53));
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

		hoverSlot(context, slot -> slot.index == 1);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.TORCH, 5, "inv untouched when hovering crafting grid");
		});

		hoverSlot(context, playerSlot(9));
		clickInventorySlot(context, 9, 0);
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
		});
		clickInventorySlot(context, 9, 0);
		context.waitTicks(2);

		context.setScreen(() -> null);
		context.waitForScreen(null);
	}
}
