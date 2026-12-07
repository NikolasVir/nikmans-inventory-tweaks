package dev.nikman.inventorytweaks.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.container.ContainerInsert.Indicator;
import dev.nikman.inventorytweaks.refill.AutoRefill;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

import static dev.nikman.inventorytweaks.gametest.GameTestSupport.*;

@SuppressWarnings("UnstableApiUsage")
final class QuickInsertGameTests {
	private QuickInsertGameTests() {
	}

	static void runAll(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		ensureSurvival(context, singleplayer);

		// 1. Indicators (Green/White/Red) + Direction 1 recursive insert (Ender Chest -> Shulker -> Bundle).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			player.getInventory().setItem(9, shulkerOf(new ItemStack(Items.DIAMOND, 10)));
			player.getInventory().setItem(10, new ItemStack(Items.SHULKER_BOX));

			List<ItemStack> fullStone = new ArrayList<>(27);
			for (int i = 0; i < 27; i++) {
				fullStone.add(new ItemStack(Items.STONE, 64));
			}
			player.getInventory().setItem(11, shulkerOf(fullStone));
			player.getInventory().setItem(12, bundleOf(new ItemStack(Items.DIAMOND, 4)));
			player.getInventory().setItem(13, bundleOf(new ItemStack(Items.STICK, 64)));

			player.getEnderChestInventory().setItem(0, shulkerOf(bundleOf(new ItemStack(Items.DIAMOND, 5))));
			player.getInventory().setItem(14, new ItemStack(Items.ENDER_CHEST));

			player.getInventory().setItem(15, new ItemStack(Items.DIAMOND, 20));
			player.getInventory().setItem(16, new ItemStack(Items.EMERALD, 12));
			player.getInventory().setItem(17, new ItemStack(Items.DIRT, 8));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& !client.player.getEnderChestInventory().isEmpty()
				&& client.player.getInventory().getItem(15).is(Items.DIAMOND));

		openInventory(context);

		clickInventorySlot(context, 15, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.DIAMOND));
		context.waitTicks(2);

		assertSlotIndicator(context, 9, Indicator.GREEN);
		assertSlotIndicator(context, 10, Indicator.WHITE);
		assertSlotIndicator(context, 11, Indicator.RED);
		assertSlotIndicator(context, 12, Indicator.GREEN);
		assertSlotIndicator(context, 13, Indicator.RED);
		assertSlotIndicator(context, 14, Indicator.GREEN);
		context.takeScreenshot("quick_insert_indicators");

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

		clickInventorySlot(context, 17, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.DIRT));
		clickInventorySlot(context, 11, 1);
		context.waitTicks(2);
		context.runOnClient(client -> assertSlot(client.player.containerMenu.getCarried(), Items.DIRT, 8, "Dirt stays on cursor after clicking RED Shulker"));
		clickInventorySlot(context, 17, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		closeScreen(context);

		// 2. Upward bubbling (nested Bundle -> parent Shulker) and partial overflow (GREEN -> RED).
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getEnderChestInventory().clearContent();

			List<ItemStack> slots = new ArrayList<>(27);
			slots.add(bundleOf(new ItemStack(Items.OAK_PLANKS, 50)));
			for (int i = 1; i <= 25; i++) {
				slots.add(new ItemStack(Items.STONE, 64));
			}
			slots.add(ItemStack.EMPTY);

			player.getInventory().setItem(9, shulkerOf(slots));
			player.getInventory().setItem(10, new ItemStack(Items.OAK_PLANKS, 32));
			player.getInventory().setItem(11, new ItemStack(Items.OAK_PLANKS, 64));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).is(Items.SHULKER_BOX));

		openInventory(context);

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

		clickInventorySlot(context, 11, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 64);
		assertSlotIndicator(context, 9, Indicator.GREEN);
		clickInventorySlot(context, 9, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 18);
		context.waitTicks(2);
		assertSlotIndicator(context, 9, Indicator.RED);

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

			player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 32));
			player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
			player.getInventory().setItem(9, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(10, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(11, new ItemStack(Items.IRON_INGOT, 16));
			player.getInventory().setItem(12, new ItemStack(Items.BUNDLE));
			player.getInventory().setItem(13, new ItemStack(Items.SHULKER_BOX));

			player.getInventory().setItem(14, bundleOf(new ItemStack(Items.STICK, 52), bundleOf(new ItemStack(Items.OAK_PLANKS, 4))));
			player.getInventory().setItem(15, new ItemStack(Items.OAK_PLANKS, 10));
			player.getInventory().setItem(16, bundleOf(new ItemStack(Items.APPLE, 3)));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(16).is(Items.BUNDLE));

		openInventory(context);

		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.SHULKER_BOX));

		assertSlotIndicator(context, 13, Indicator.RED);
		assertSlotIndicator(context, 12, Indicator.RED);
		assertSlotIndicator(context, 10, Indicator.WHITE);

		clickInventorySlot(context, 0, 1);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(0).isEmpty());
		context.waitTicks(2);

		clickInventorySlot(context, 13, 1);
		context.waitTicks(2);

		clickInventorySlot(context, 12, 1);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(12).isEmpty());
		context.waitTicks(2);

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

		clickInventorySlot(context, 16, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.APPLE));
		clickInventorySlot(context, 11, 0);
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
			player.getInventory().setItem(12, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(13, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(14, new ItemStack(Items.STONE, 12));
			player.getInventory().setItem(15, new ItemStack(Items.TORCH, 8));
			player.getInventory().setItem(17, new ItemStack(Items.DIRT, 6));

			List<ItemStack> almostFull = new ArrayList<>(27);
			for (int i = 0; i < 26; i++) {
				almostFull.add(new ItemStack(Items.COBBLESTONE, 64));
			}
			almostFull.add(new ItemStack(Items.OAK_PLANKS, 54));
			player.getInventory().setItem(18, shulkerOf(almostFull));
			player.getInventory().setItem(19, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(20, new ItemStack(Items.OAK_PLANKS, 64));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(20).is(Items.OAK_PLANKS));

		openInventory(context);

		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.SHULKER_BOX));
		context.waitTicks(2);

		hoverSlot(context, playerSlot(10));
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_RIGHT, () -> {
			hoverSlot(context, playerSlot(11));
			hoverSlot(context, playerSlot(12));
			hoverSlot(context, playerSlot(13));
			hoverSlot(context, playerSlot(14));
			hoverSlot(context, playerSlot(15));
		});
		context.waitTicks(2);

		hoverSlot(context, playerSlot(16));
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_RIGHT, () -> hoverSlot(context, playerSlot(17)));
		context.waitTicks(2);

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

		clickInventorySlot(context, 20, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 64);
		hoverSlot(context, playerSlot(18));
		withHeldMouse(context, InputConstants.MOUSE_BUTTON_RIGHT, () -> hoverSlot(context, playerSlot(19)));
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			List<ItemStack> s18 = player.getInventory().getItem(18).get(DataComponents.CONTAINER).itemCopies().toList();
			assertSlot(s18.get(26), Items.OAK_PLANKS, 64, "first Shulker topped up to 64 on item slide");
			ItemStack s19 = player.getInventory().getItem(19).get(DataComponents.CONTAINER).copyOne();
			assertSlot(s19, Items.OAK_PLANKS, 54, "second Shulker received remaining 54 on item slide");
		});

		closeScreen(context);

		// 5. Ender Chest onto Ender Chest vanilla stacking + Chest ContainerScreen quick-insert + Creative EC guard.
		SimpleContainer chest = new SimpleContainer(27);
		chest.setItem(0, new ItemStack(Items.SHULKER_BOX));
		openThreeRowChest(context, singleplayer, chest, "Quick Insert Chest", player -> {
			player.getEnderChestInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.ENDER_CHEST, 2));
			player.getInventory().setItem(10, new ItemStack(Items.ENDER_CHEST, 1));
			player.getInventory().setItem(11, new ItemStack(Items.GOLD_INGOT, 5));
		});

		// Pick up Ender Chest x2 (slot 9): hovering Ender Chest x1 (slot 10) shows NO indicator, right-click stacks 1 -> x2.
		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.ENDER_CHEST));
		assertSlotIndicator(context, 10, null);
		clickInventorySlot(context, 10, 1);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().getCount() == 1);
		clickInventorySlot(context, 9, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		// Pick up Gold Ingot x5 (slot 11): Chest slot 0 Shulker shows WHITE indicator, right-click inserts into Chest's Shulker.
		clickInventorySlot(context, 11, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.GOLD_INGOT));
		assertMatchingSlotIndicator(context, containerSlot(0), Indicator.WHITE, "chest Shulker slot 0");
		clickMatchingSlot(context, containerSlot(0), 1, "chest Shulker slot 0");
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.ENDER_CHEST, 1, "remaining Ender Chest returned to slot 9");
			assertSlot(player.getInventory().getItem(10), Items.ENDER_CHEST, 2, "Ender Chest stacked cleanly onto Ender Chest");
			if (!player.getEnderChestInventory().isEmpty()) {
				throw new AssertionError("Expected Ender Chest onto Ender Chest not to insert into Ender Chest inventory");
			}
			assertSlot(chest.getItem(0).get(DataComponents.CONTAINER).copyOne(), Items.GOLD_INGOT, 5, "Chest Shulker received Gold Ingot x5");
		});

		closeContainerScreen(context);

		// Creative Mode Ender Chest guard: carrying Diamond on CreativeModeInventoryScreen shows NO indicator on Ender Chest.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.ENDER_CHEST));
			player.getInventory().setItem(1, new ItemStack(Items.DIAMOND, 4));
		});
		singleplayer.getServer().runCommand("gamemode creative @a");
		context.waitFor(client -> client.player != null
				&& client.player.hasInfiniteMaterials()
				&& client.player.getInventory().getItem(1).is(Items.DIAMOND));

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(CreativeModeInventoryScreen.class);
		context.waitTicks(2);

		clickInventorySlot(context, 1, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().is(Items.DIAMOND));
		assertSlotIndicator(context, 0, null);
		clickInventorySlot(context, 1, 0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getCarried().isEmpty());
		context.waitTicks(2);

		closeScreen(context);
		ensureSurvival(context, singleplayer);
	}
}
