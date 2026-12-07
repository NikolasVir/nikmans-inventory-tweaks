package dev.nikman.inventorytweaks.gametest;

import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.refill.AutoRefill;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.Blocks;

import static dev.nikman.inventorytweaks.gametest.GameTestSupport.*;

@SuppressWarnings("UnstableApiUsage")
final class AutoRefillGameTests {
	private AutoRefillGameTests() {
	}

	static void runAll(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		ensureSurvival(context, singleplayer);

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

			player.getInventory().setItem(9, shulkerOf(bundleOf(new ItemStack(Items.OAK_PLANKS, 24))));
			AutoRefill.syncSnapshot(player);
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

			player.getInventory().setItem(9, shulkerOf(new ItemStack(Items.WOODEN_PICKAXE)));
			AutoRefill.syncSnapshot(player);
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
			player.getInventory().setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.SNOWBALL, 1));
			player.getInventory().setItem(9, new ItemStack(Items.ENDER_CHEST));
			player.getEnderChestInventory().setItem(0, new ItemStack(Items.SNOWBALL, 16));
			AutoRefill.syncSnapshot(player);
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
			AutoRefill.syncSnapshot(player);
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
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null
				&& client.player.getMainHandItem().is(Items.DIRT)
				&& client.player.getMainHandItem().getCount() == 1);
		context.waitTicks(2);

		openInventory(context);

		clickInventorySlot(context, 0, 0);
		context.waitTicks(3);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getMainHandItem().isEmpty()) {
				throw new AssertionError("Expected GUI click NOT to trigger Auto-Refill, got " + player.getMainHandItem());
			}
			assertSlot(player.containerMenu.getCarried(), Items.DIRT, 1, "carried Dirt on cursor");
			assertSlot(player.getInventory().getItem(10), Items.DIRT, 32, "reserve Dirt untouched after GUI click");
		});

		clickInventorySlot(context, 0, 0);
		context.waitTicks(2);
		closeScreen(context);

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
			player.getInventory().setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.OAK_PLANKS, 16));
			AutoRefill.syncSnapshot(player);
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
			player.getInventory().setItem(Inventory.SLOT_OFFHAND, bundleOf(new ItemStack(Items.OAK_PLANKS, 12)));
			AutoRefill.syncSnapshot(player);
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
			player.getInventory().setItem(9, shulkerOf(new ItemStack(Items.FLINT_AND_STEEL)));
			AutoRefill.syncSnapshot(player);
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
			player.getInventory().setItem(9, shulkerOf(bundleOf(new ItemStack(Items.OAK_PLANKS, 16))));
			AutoRefill.syncSnapshot(player);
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
}
