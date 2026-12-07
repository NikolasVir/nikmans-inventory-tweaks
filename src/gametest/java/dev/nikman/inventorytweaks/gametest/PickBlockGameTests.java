package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.config.ModConfig;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static dev.nikman.inventorytweaks.gametest.GameTestSupport.*;

@SuppressWarnings("UnstableApiUsage")
final class PickBlockGameTests {
	private PickBlockGameTests() {
	}

	static void runAll(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		ensureSurvival(context, singleplayer);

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

			player.getInventory().setItem(9, shulkerOf(
					new ItemStack(Items.OAK_PLANKS, 32),
					new ItemStack(Items.STONE, 16)
			));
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

			player.getEnderChestInventory().setItem(0, shulkerOf(bundleOf(new ItemStack(Items.COBBLESTONE, 40))));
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
			player.getInventory().setSelectedSlot(0);
			player.getInventory().setItem(0, shulkerOf(new ItemStack(Items.OAK_PLANKS, 16)));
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
			List<ItemStack> sparse = new ArrayList<>(Collections.nCopies(11, ItemStack.EMPTY));
			sparse.set(5, new ItemStack(Items.OAK_PLANKS, 20));
			sparse.set(10, new ItemStack(Items.STONE, 10));
			player.getInventory().setSelectedSlot(0);
			player.connection.send(new ClientboundSetHeldSlotPacket(0));
			player.getInventory().setItem(0, shulkerOf(sparse));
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
			ItemStack innerBundle = bundleOf(new ItemStack(Items.OAK_PLANKS, 16), new ItemStack(Items.DIRT, 8));
			player.getInventory().setItem(9, bundleOf(new ItemStack(Items.STICK, 32), innerBundle));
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
			player.getInventory().setItem(9, shulkerOf(new ItemStack(Items.OAK_PLANKS, 16)));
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
}
