package dev.nikman.inventorytweaks.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI;
import dev.nikman.inventorytweaks.refill.AutoRefill;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.transfer.QuickItemTransfer;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.ContainerPos;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;

import java.util.ArrayList;
import java.util.List;

import static dev.nikman.inventorytweaks.gametest.GameTestSupport.*;

@SuppressWarnings("UnstableApiUsage")
final class ContainerPanelGameTests {
	private ContainerPanelGameTests() {
	}

	static void runAll(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		ensureSurvival(context, singleplayer);

		// 1. Floating preview, nested pinning, sort, scroll, swap, drag-split, quick-insert, shift-click, pop, auto-pop.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			player.getEnderChestInventory().setItem(0, shulkerOf(DyeColor.BLUE,
					new ItemStack(Items.TORCH, 10),
					new ItemStack(Items.APPLE, 4),
					new ItemStack(Items.OAK_PLANKS, 16),
					new ItemStack(Items.OAK_PLANKS, 20),
					new ItemStack(Items.BUNDLE)
			));
			player.getEnderChestInventory().setItem(1, new ItemStack(Items.ENDER_CHEST));
			player.getEnderChestInventory().setItem(2, new ItemStack(Items.GOLD_INGOT, 8));

			player.getInventory().setItem(0, new ItemStack(Items.STICK, 5));
			player.getInventory().setItem(9, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(10, shulkerOf(DyeColor.RED, new ItemStack(Items.EMERALD, 6)));
			player.getInventory().setItem(17, new ItemStack(Items.DIAMOND, 12));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& !client.player.getEnderChestInventory().isEmpty()
				&& client.player.getInventory().getItem(17).is(Items.DIAMOND));

		openInventory(context);

		hoverSlot(context, playerSlot(10));
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPreviewRect(screen) == null) {
				throw new AssertionError("Expected floating preview for hovered Red Shulker Box");
			}
			if (InInventoryContainerUI.getPinnedCount(screen) != 0) {
				throw new AssertionError("Expected 0 pinned panels before tapping Alt");
			}
		});
		context.takeScreenshot("in_inventory_shulker_preview");

		hoverSlot(context, playerSlot(9));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 1) {
				throw new AssertionError("Expected 1 pinned panel (Ender Chest), got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});
		context.takeScreenshot("in_inventory_ender_chest_pinned");

		hoverTopPinnedSlot(context, 0);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPreviewRect(screen) == null) {
				throw new AssertionError("Expected nested Blue Shulker Box preview inside pinned Ender Chest");
			}
		});
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 2) {
				throw new AssertionError("Expected 2 pinned panels (EC + nested Blue Shulker), got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});
		context.takeScreenshot("in_inventory_nested_pinned");

		hoverTopPinnedSlot(context, 0);
		context.getInput().pressKey(InventorySorter.sortKey());
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> items = player.getEnderChestInventory().getItem(0).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(items.get(0), Items.APPLE, 4, "sorted Blue Shulker slot 0");
			assertSlot(items.get(1), Items.BUNDLE, 1, "sorted Blue Shulker slot 1");
			assertSlot(items.get(2), Items.OAK_PLANKS, 36, "sorted & merged Blue Shulker slot 2");
			assertSlot(items.get(3), Items.TORCH, 10, "sorted Blue Shulker slot 3");
		});

		hoverTopPinnedSlot(context, 3);
		context.getInput().scroll(-1.0);
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> items = player.getEnderChestInventory().getItem(0).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(items.get(3), Items.TORCH, 9, "Blue Shulker Torch decremented by scroll down");
			assertSlot(player.getInventory().getItem(11), Items.TORCH, 1, "player received 1 Torch from pinned Shulker");
		});

		hoverTopPinnedSlot(context, 0);
		context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.APPLE, 4, "hotbar slot 0 swapped Apple from pinned Shulker");
			List<ItemStack> items = player.getEnderChestInventory().getItem(0).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(items.get(0), Items.STICK, 5, "pinned Shulker received swapped Stick");
		});

		hoverSlot(context, playerSlot(17));
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.DIAMOND));
		context.waitTicks(2);

		hoverTopPinnedSlot(context, 5);
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_RIGHT, () -> hoverTopPinnedSlot(context, 6));
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 10);
		context.waitTicks(2);

		hoverTopPinnedSlot(context, 1);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> items = player.getEnderChestInventory().getItem(0).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(items.get(5), Items.DIAMOND, 1, "drag-split Diamond slot 5");
			assertSlot(items.get(6), Items.DIAMOND, 1, "drag-split Diamond slot 6");
			List<ItemStack> bundleItems = items.get(1).get(DataComponents.BUNDLE_CONTENTS).itemCopies().toList();
			assertSlot(bundleItems.get(0), Items.DIAMOND, 10, "Quick-inserted 10 Diamonds into Bundle inside pinned Shulker");
		});

		hoverTopPinnedSlot(context, 5);
		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT));
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> items = player.getEnderChestInventory().getItem(0).get(DataComponents.CONTAINER).itemCopies().toList();
			if (!items.get(5).isEmpty()) {
				throw new AssertionError("Expected pinned Shulker slot 5 to be empty after Shift+Click");
			}
		});

		context.getInput().setCursorPos(4.0, 4.0);
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 1) {
				throw new AssertionError("Expected clicking outside to pop only topmost panel (remaining 1), got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});

		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 0) {
				throw new AssertionError("Expected Alt tap to pop final pinned panel, got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});

		hoverSlot(context, playerSlot(10));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 1) {
				throw new AssertionError("Expected Red Shulker Box pinned");
			}
		});
		clickInventorySlot(context, 10, 0);
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 0) {
				throw new AssertionError("Expected pinned panel to auto-pop when backing Shulker Box is picked up");
			}
		});
		clickInventorySlot(context, 10, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		hoverSlot(context, playerSlot(9));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(null);

		// 2. Hotbar Shift+Drag + Scroll + Space+Click into pinned Shulker, plus Bundle scroll & extract inside pinned Shulker.
		context.runOnClient(client -> {
			ModConfig.get().inventoryWorkstations = true;
			ModConfig.save();
		});
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			player.getInventory().setItem(0, new ItemStack(Items.CRAFTING_TABLE));
			player.getInventory().setItem(1, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(2, new ItemStack(Items.LOOM));
			player.getInventory().setItem(3, new ItemStack(Items.BUNDLE));
			player.getInventory().setItem(4, new ItemStack(Items.COBBLESTONE, 10));
			player.getInventory().setItem(17, shulkerOf(bundleOf(new ItemStack(Items.EMERALD, 3), new ItemStack(Items.GOLD_INGOT, 2))));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(17).is(Items.SHULKER_BOX));

		openInventory(context);

		hoverSlot(context, playerSlot(17));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);

		hoverSlot(context, playerSlot(0));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () ->
				withHeldMouse(context, InputConstants.MOUSE_BUTTON_LEFT, () -> {
					hoverSlot(context, playerSlot(1));
					hoverSlot(context, playerSlot(2));
					hoverSlot(context, playerSlot(3));
				}));
		context.waitTicks(3);

		hoverSlot(context, playerSlot(4));
		context.getInput().scroll(1.0);
		context.waitTicks(3);

		spaceClickSlot(context, playerSlot(4));
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			for (int i = 0; i <= 4; i++) {
				if (!player.getInventory().getItem(i).isEmpty()) {
					throw new AssertionError("Expected hotbar slot " + i + " to be moved into pinned Shulker, got " + player.getInventory().getItem(i));
				}
			}
			List<ItemStack> sItems = player.getInventory().getItem(17).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(sItems.get(1), Items.CRAFTING_TABLE, 1, "Crafting Table swept from hotbar");
			assertSlot(sItems.get(2), Items.ENDER_CHEST, 1, "Ender Chest swept from hotbar");
			assertSlot(sItems.get(3), Items.LOOM, 1, "Loom swept from hotbar");
			assertSlot(sItems.get(4), Items.BUNDLE, 1, "Bundle swept from hotbar");
			assertSlot(sItems.get(5), Items.COBBLESTONE, 10, "Cobblestone scrolled & Space+Clicked from hotbar");
		});

		hoverTopPinnedSlot(context, 0);
		context.getInput().scroll(-1.0);
		context.waitTicks(3);
		context.takeScreenshot("in_inventory_pinned_bundle_tooltip");

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			ItemStack bundleInShulker = player.getInventory().getItem(17).get(DataComponents.CONTAINER).copyOne();
			int selected = BundleItem.getSelectedItemIndex(bundleInShulker);
			if (selected < 0) {
				throw new AssertionError("Expected scrolling over Bundle inside pinned Shulker to select an item, got " + selected);
			}
		});

		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		context.waitFor(client -> client.player != null && !client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);
		clickInventorySlot(context, 10, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		closeScreen(context);

		// 3A. Chest screen (ContainerScreen): pin a Shulker Box sitting INSIDE a Chest, transfer items, and verify server Chest NBT persists.
		SimpleContainer chestWithShulker = new SimpleContainer(27);
		chestWithShulker.setItem(18, shulkerOf(DyeColor.LIME, new ItemStack(Items.DIAMOND, 4), new ItemStack(Items.EMERALD, 3)));
		openThreeRowChest(context, singleplayer, chestWithShulker, "Shulker Chest", player -> {
			player.getInventory().setItem(0, new ItemStack(Items.STICK, 2));
			player.getInventory().setItem(17, new ItemStack(Items.IRON_INGOT, 7));
		});

		hoverSlot(context, containerSlot(18));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 1) {
				throw new AssertionError("Expected Chest Shulker Box pinned, got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});

		hoverSlot(context, playerSlot(17));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT));
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!chestWithShulker.getItem(0).isEmpty()) {
				throw new AssertionError("Expected Shift+Click with pinned Shulker to route into pinned Shulker, not Chest slot 0");
			}
			List<ItemStack> sItems = chestWithShulker.getItem(18).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(sItems.get(2), Items.IRON_INGOT, 7, "Iron Ingot entered Chest's pinned Shulker Box");
			if (!player.getInventory().getItem(17).isEmpty()) {
				throw new AssertionError("Expected player slot 17 empty after Shift+Click into Chest Shulker");
			}
		});

		hoverTopPinnedSlot(context, 0);
		context.getInput().holdKey(QuickItemTransfer.transferAllKey());
		try {
			context.waitTick();
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		} finally {
			context.getInput().releaseKey(QuickItemTransfer.transferAllKey());
		}
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.STICK, 2, "hotbar untouched on pinned panel Space+Click");
			assertSlot(player.getInventory().getItem(9), Items.DIAMOND, 4, "dumped Diamond to main inv");
			assertSlot(player.getInventory().getItem(10), Items.EMERALD, 3, "dumped Emerald to main inv");
			assertSlot(player.getInventory().getItem(11), Items.IRON_INGOT, 7, "dumped Iron Ingot to main inv");
			if (!chestWithShulker.getItem(18).get(DataComponents.CONTAINER).copyOne().isEmpty()) {
				throw new AssertionError("Expected Chest Shulker Box empty after Space+Click dump");
			}
		});

		closeContainerScreen(context);

		// 3B. 3-level deep pinning (Shulker -> Ender Chest -> Blue Shulker) + cyclic Ender Chest guard + cascade auto-pop.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			player.getEnderChestInventory().setItem(0, shulkerOf(DyeColor.BLUE, new ItemStack(Items.NETHER_STAR, 1)));
			player.getEnderChestInventory().setItem(1, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(17, shulkerOf(new ItemStack(Items.ENDER_CHEST)));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getInventory().getItem(17).is(Items.SHULKER_BOX)
				&& !client.player.getEnderChestInventory().isEmpty());

		openInventory(context);

		hoverSlot(context, playerSlot(17));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		hoverTopPinnedSlot(context, 0);
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);

		hoverTopPinnedSlot(context, 1);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 2) {
				throw new AssertionError("Expected 2 pinned panels (Shulker -> EC), got " + InInventoryContainerUI.getPinnedCount(screen));
			}
			if (InInventoryContainerUI.getPreviewRect(screen) != null) {
				throw new AssertionError("Expected cyclic Ender Chest inside pinned Ender Chest to show NO duplicate preview");
			}
		});

		hoverTopPinnedSlot(context, 0);
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 3) {
				throw new AssertionError("Expected 3-level pinned stack (Shulker -> EC -> Blue Shulker), got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});

		clickInventorySlot(context, 17, 0);
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 0) {
				throw new AssertionError("Expected picking up root Shulker to cascade-pop all 3 panels, got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});
		clickInventorySlot(context, 17, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		closeScreen(context);

		// 3C-3E: Self-nesting guard, Space+Click, drag-split, PICKUP_ALL, F swap, Q/Ctrl+Q drop, Auto-Refill guard, gap-start Shift+Drag, right-drag pull.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));

			player.getInventory().setItem(0, new ItemStack(Items.DIRT, 1));
			player.getInventory().setItem(1, new ItemStack(Items.OAK_PLANKS, 5));
			player.getInventory().setItem(2, new ItemStack(Items.STONE, 6));
			player.getInventory().setItem(9, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(10, new ItemStack(Items.GOLD_INGOT, 6));
			player.getInventory().setItem(12, new ItemStack(Items.DIRT, 32));
			player.getInventory().setItem(17, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(18, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(19, new ItemStack(Items.BUNDLE));
			player.getInventory().setItem(20, new ItemStack(Items.EMERALD, 9));

			player.getEnderChestInventory().setItem(0, new ItemStack(Items.APPLE, 3));
			player.getEnderChestInventory().setItem(1, new ItemStack(Items.CARROT, 4));
			player.getEnderChestInventory().setItem(2, new ItemStack(Items.BREAD, 2));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getInventory().getSelectedSlot() == 0
				&& client.player.getInventory().getItem(20).is(Items.EMERALD)
				&& !client.player.getEnderChestInventory().isEmpty());

		openInventory(context);

		hoverSlot(context, playerSlot(17));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);

		spaceClickSlot(context, playerSlot(10));
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.DIRT, 1, "hotbar slot 0 untouched by main inv Space+Click");
			assertSlot(player.getInventory().getItem(9), Items.SHULKER_BOX, 1, "second Shulker Box rejected from nesting");
			assertSlot(player.getInventory().getItem(17), Items.SHULKER_BOX, 1, "pinned Shulker Box itself untouched");
			if (!player.getInventory().getItem(10).isEmpty() || !player.containerMenu.getCarried().isEmpty()) {
				throw new AssertionError("Expected Gold Ingot moved and cursor empty after main inv Space+Click");
			}
		});

		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.SHULKER_BOX));
		hoverTopPinnedSlot(context, 20);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
		context.runOnClient(client -> {
			if (!client.player.containerMenu.getCarried().is(Items.SHULKER_BOX)) {
				throw new AssertionError("Expected pinned Shulker Box to reject placing another Shulker Box inside it");
			}
		});
		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		hoverTopPinnedSlot(context, 4);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.EMERALD));
		hoverTopPinnedSlot(context, 10);
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_LEFT, () -> {
			hoverTopPinnedSlot(context, 11);
			hoverTopPinnedSlot(context, 12);
		});
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> sItems = player.getInventory().getItem(17).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(sItems.get(10), Items.EMERALD, 3, "left-drag even split slot 10");
			assertSlot(sItems.get(11), Items.EMERALD, 3, "left-drag even split slot 11");
			assertSlot(sItems.get(12), Items.EMERALD, 3, "left-drag even split slot 12");
		});

		hoverTopPinnedSlot(context, 10);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTick();
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 9);
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		hoverTopPinnedSlot(context, 10);
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> client.player != null && client.player.getOffhandItem().is(Items.EMERALD));
		context.waitTicks(2);

		hoverTopPinnedSlot(context, 0);
		context.getInput().pressKey(options -> options.keyDrop);
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> sItems = player.getInventory().getItem(17).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(sItems.get(0), Items.GOLD_INGOT, 5, "Q dropped 1 Gold Ingot from pinned Shulker");
		});
		withHeldKey(context, InputConstants.KEY_LCONTROL, () -> context.getInput().pressKey(options -> options.keyDrop));
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> sItems = player.getInventory().getItem(17).get(DataComponents.CONTAINER).itemCopies().toList();
			if (!sItems.get(0).isEmpty()) {
				throw new AssertionError("Expected Ctrl+Q to drop whole Gold Ingot stack from pinned Shulker, got " + sItems.get(0));
			}
			for (ItemEntity entity : player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(8.0))) {
				entity.discard();
			}
		});

		hoverTopPinnedSlot(context, 20);
		context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getInventory().getItem(0).isEmpty()) {
				throw new AssertionError("Expected hotbar SWAP into pinned Shulker NOT to trigger Auto-Refill, got " + player.getInventory().getItem(0));
			}
			List<ItemStack> sItems = player.getInventory().getItem(17).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(sItems.get(20), Items.DIRT, 1, "hotbar Dirt swapped into pinned Shulker slot 20");
			assertSlot(sItems.get(1), Items.DIRT, 32, "reserve Dirt inside Shulker untouched by Auto-Refill");
		});

		double[] gapCoords = context.computeOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			ContainerPos pos = (ContainerPos) screen;
			Slot hotbar1 = null;
			for (Slot s : screen.getMenu().slots) {
				if (s.container instanceof Inventory && s.getContainerSlot() == 1) {
					hotbar1 = s;
					break;
				}
			}
			double scale = client.getWindow().getGuiScale();
			return new double[]{(pos.inventorytweaks$getLeftPos() + hotbar1.x + 17) * scale, (pos.inventorytweaks$getTopPos() + hotbar1.y + 8) * scale};
		});
		context.getInput().setCursorPos(gapCoords[0], gapCoords[1]);
		context.waitTicks(2);
		withHeldKey(context, InputConstants.KEY_LSHIFT, () ->
				withHeldMouse(context, InputConstants.MOUSE_BUTTON_LEFT, () -> {
					hoverSlot(context, playerSlot(1));
					hoverSlot(context, playerSlot(2));
				}));
		context.waitTicks(3);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 1) {
				throw new AssertionError("Expected gap-start Shift+Drag NOT to pop pinned panel, got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getInventory().getItem(1).isEmpty() || !player.getInventory().getItem(2).isEmpty()) {
				throw new AssertionError("Expected hotbar slots 1 & 2 swept into pinned Shulker after gap-start Shift+Drag");
			}
		});

		hoverTopPinnedSlot(context, 3);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.BUNDLE));
		clickInventorySlot(context, 0, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());

		hoverTopPinnedSlot(context, 2);
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		clickInventorySlot(context, 0, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.BUNDLE));

		hoverTopPinnedSlot(context, 0);
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_RIGHT, () -> {
			hoverTopPinnedSlot(context, 1);
			hoverTopPinnedSlot(context, 2);
		});
		context.waitTicks(3);
		clickInventorySlot(context, 0, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			for (int i = 0; i <= 2; i++) {
				if (!player.getEnderChestInventory().getItem(i).isEmpty()) {
					throw new AssertionError("Expected pinned Ender Chest slot " + i + " swept into held Bundle, got " + player.getEnderChestInventory().getItem(i));
				}
			}
			BundleContents pulled = player.getInventory().getItem(0).get(DataComponents.BUNDLE_CONTENTS);
			if (pulled == null || pulled.size() != 3) {
				throw new AssertionError("Expected Bundle to pull all 3 items via right-click drag in pinned Ender Chest, got " + pulled);
			}
		});

		closeScreen(context);

		// 3F. Creative Mode preview-only guard.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, shulkerOf(new ItemStack(Items.DIAMOND, 2)));
		});
		singleplayer.getServer().runCommand("gamemode creative @a");
		context.waitFor(client -> client.player != null
				&& client.player.hasInfiniteMaterials()
				&& client.player.getInventory().getItem(0).is(Items.SHULKER_BOX));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(CreativeModeInventoryScreen.class);
		context.waitTicks(2);

		hoverSlot(context, playerSlot(0));
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPreviewRect(screen) == null) {
				throw new AssertionError("Expected Shulker Box floating preview in Creative Mode");
			}
		});
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 0) {
				throw new AssertionError("Expected Creative Mode to stay preview-only (0 pinned), got " + InInventoryContainerUI.getPinnedCount(screen));
			}
		});

		closeScreen(context);
		ensureSurvival(context, singleplayer);

		// 3G. New regression tests: FurnaceScreen (AbstractRecipeBookScreen) pinning, Shift+Scroll & invertScrollDirection on pinned panel,
		// Direction 1 right-click drag across Shulker Boxes inside pinned Ender Chest, and drag-split starting on incompatible slot.
		SimpleContainer furnace = new SimpleContainer(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			List<ItemStack> almostFull = new ArrayList<>(27);
			for (int i = 0; i < 26; i++) {
				almostFull.add(new ItemStack(Items.COBBLESTONE, 64));
			}
			almostFull.add(new ItemStack(Items.OAK_PLANKS, 54)); // room for 10

			player.getEnderChestInventory().setItem(0, shulkerOf(almostFull));
			player.getEnderChestInventory().setItem(1, new ItemStack(Items.SHULKER_BOX));
			player.getEnderChestInventory().setItem(2, new ItemStack(Items.TORCH, 4));
			player.getEnderChestInventory().setItem(3, new ItemStack(Items.TORCH, 6));
			player.getEnderChestInventory().setItem(4, new ItemStack(Items.STONE, 5));

			player.getInventory().setItem(17, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(16, new ItemStack(Items.OAK_PLANKS, 64));
			player.getInventory().setItem(15, new ItemStack(Items.EMERALD, 10));
			AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new FurnaceMenu(id, inv, furnace, new SimpleContainerData(4)),
					Component.literal("Panel Furnace")
			));
		});
		context.waitForScreen(FurnaceScreen.class);
		context.waitFor(client -> client.player != null && !client.player.getEnderChestInventory().isEmpty());
		context.waitTicks(2);

		// Pin Ender Chest on FurnaceScreen (AbstractRecipeBookScreen).
		hoverSlot(context, playerSlot(17));
		context.getInput().pressKey(InInventoryContainerUI.pinContainerKey());
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (InInventoryContainerUI.getPinnedCount(screen) != 1) {
				throw new AssertionError("Expected Ender Chest pinned on FurnaceScreen");
			}
		});

		// invertScrollDirection = true: Scroll UP on pinned EC slot 2 (Torch x4) pulls 1 Torch into player inventory.
		context.runOnClient(client -> {
			ModConfig.get().invertScrollDirection = true;
			ModConfig.save();
		});
		hoverTopPinnedSlot(context, 2);
		context.getInput().scroll(1.0);
		context.waitTicks(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getEnderChestInventory().getItem(2), Items.TORCH, 3, "inverted scroll up pulled 1 Torch from pinned EC");
			assertSlot(player.getInventory().getItem(9), Items.TORCH, 1, "player received 1 Torch on inverted pinned scroll");
		});
		context.runOnClient(client -> {
			ModConfig.get().invertScrollDirection = false;
			ModConfig.save();
		});

		// Shift + Scroll DOWN on EC slot 2 (Torch x3) pulls BOTH remaining Torch stacks (3 + 6 = 9) and merges to 10 in player inventory.
		hoverTopPinnedSlot(context, 2);
		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> {
			context.getInput().scroll(-1.0);
			context.waitTicks(3);
		});
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getEnderChestInventory().getItem(2).isEmpty() || !player.getEnderChestInventory().getItem(3).isEmpty()) {
				throw new AssertionError("Expected Shift+Scroll down to pull all Torches from pinned Ender Chest");
			}
			assertSlot(player.getInventory().getItem(9), Items.TORCH, 10, "player merged all 10 Torches via pinned Shift+Scroll");
		});

		// Direction 1 right-click drag inside pinned Ender Chest: Oak Planks x64 sweeps Shulker 0 (+10) -> Shulker 1 (+54).
		clickInventorySlot(context, 16, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 64);
		hoverTopPinnedSlot(context, 0);
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_RIGHT, () -> hoverTopPinnedSlot(context, 1));
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> s0 = player.getEnderChestInventory().getItem(0).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(s0.get(26), Items.OAK_PLANKS, 64, "pinned EC Shulker 0 topped up to 64 on Direction 1 right-drag");
			ItemStack s1 = player.getEnderChestInventory().getItem(1).get(DataComponents.CONTAINER).copyOne();
			assertSlot(s1, Items.OAK_PLANKS, 54, "pinned EC Shulker 1 received 54 on Direction 1 right-drag");
		});

		// Drag-split starting on incompatible slot 4 (Stone x5) across empty slots 5 and 6 -> splits 10 Emeralds into 5 + 5, Stone untouched.
		clickInventorySlot(context, 15, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 10);
		hoverTopPinnedSlot(context, 4);
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_LEFT, () -> {
			hoverTopPinnedSlot(context, 5);
			hoverTopPinnedSlot(context, 6);
		});
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getEnderChestInventory().getItem(4), Items.STONE, 5, "incompatible Stone slot untouched by drag-split");
			assertSlot(player.getEnderChestInventory().getItem(5), Items.EMERALD, 5, "drag-split slot 5 received 5 Emeralds");
			assertSlot(player.getEnderChestInventory().getItem(6), Items.EMERALD, 5, "drag-split slot 6 received 5 Emeralds");
		});

		closeContainerScreen(context);
		context.runOnClient(client -> {
			resetConfig();
			ModConfig.save();
		});
	}
}
