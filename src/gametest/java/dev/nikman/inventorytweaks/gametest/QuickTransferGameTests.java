package dev.nikman.inventorytweaks.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.refill.AutoRefill;
import dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess;
import dev.nikman.inventorytweaks.transfer.QuickItemTransfer;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.Blocks;

import static dev.nikman.inventorytweaks.gametest.GameTestSupport.*;

@SuppressWarnings("UnstableApiUsage")
final class QuickTransferGameTests {
	private QuickTransferGameTests() {
	}

	static void runAll(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		ensureSurvival(context, singleplayer);

		// 1. Chest: mouse wheel single-item pull/push, pull-back/push-back, and invertScrollDirection config.
		SimpleContainer chest = new SimpleContainer(27);
		chest.setItem(0, new ItemStack(Items.OAK_PLANKS, 10));
		openThreeRowChest(context, singleplayer, chest, "Quick Transfer Chest", player ->
				player.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 10)));

		hoverSlot(context, containerSlot(0));
		context.getInput().scroll(-1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().getCount() == 9);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(chest.getItem(0), Items.OAK_PLANKS, 9, "chest after scroll down 1");
			assertSlot(player.getInventory().getItem(10), Items.OAK_PLANKS, 1, "player received 1 Oak Plank");
		});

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

		hoverSlot(context, playerSlot(9));
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).getCount() == 9);
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			assertSlot(chest.getItem(1), Items.COBBLESTONE, 1, "chest received 1 Cobblestone on scroll up");
		});

		context.getInput().scroll(-1.0);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).getCount() == 10);
		context.waitTicks(2);

		context.runOnClient(client -> {
			ModConfig.get().invertScrollDirection = true;
			ModConfig.save();
		});
		hoverSlot(context, containerSlot(0));
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().getCount() == 9);
		context.waitTicks(2);
		context.runOnClient(client -> {
			ModConfig.get().invertScrollDirection = false;
			ModConfig.save();
		});

		closeScreen(context);

		// 2. Chest: Shift + Scroll moves all stacks of the same item type (leaves other types untouched).
		SimpleContainer matchChest = new SimpleContainer(27);
		matchChest.setItem(0, new ItemStack(Items.OAK_PLANKS, 10));
		matchChest.setItem(1, new ItemStack(Items.DIRT, 5));
		matchChest.setItem(4, new ItemStack(Items.OAK_PLANKS, 20));
		matchChest.setItem(12, new ItemStack(Items.OAK_PLANKS, 30));
		openThreeRowChest(context, singleplayer, matchChest, "Shift Scroll Chest", player -> {});

		hoverSlot(context, containerSlot(0));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> {
			context.getInput().scroll(-1.0);
			context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).getCount() == 60);
			context.waitTicks(2);
		});

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.OAK_PLANKS, 60, "player merged all 60 Oak Planks");
			assertSlot(matchChest.getItem(1), Items.DIRT, 5, "unrelated Dirt untouched in chest");
			if (!matchChest.getItem(0).isEmpty() || !matchChest.getItem(4).isEmpty() || !matchChest.getItem(12).isEmpty()) {
				throw new AssertionError("Expected all Oak Planks stacks to be pulled from chest");
			}
		});

		hoverSlot(context, playerSlot(9));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> {
			context.getInput().scroll(1.0);
			context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).isEmpty());
			context.waitTicks(2);
		});

		singleplayer.getServer().runOnServer(server -> {
			assertSlot(matchChest.getItem(0), Items.OAK_PLANKS, 60, "chest received all 60 Oak Planks back");
		});

		closeScreen(context);

		// 3. Chest: Shift + Left-Click Drag sweeps multiple different item types and locks side direction.
		SimpleContainer dragChest = new SimpleContainer(27);
		dragChest.setItem(0, new ItemStack(Items.APPLE, 4));
		dragChest.setItem(1, new ItemStack(Items.STONE, 12));
		dragChest.setItem(2, new ItemStack(Items.TORCH, 8));
		dragChest.setItem(3, new ItemStack(Items.DIAMOND, 2));
		openThreeRowChest(context, singleplayer, dragChest, "Drag Sweep Chest", player ->
				player.getInventory().setItem(9, new ItemStack(Items.STICK, 5)));

		hoverSlot(context, containerSlot(0));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () ->
				withHeldMouse(context, InputConstants.MOUSE_BUTTON_LEFT, () -> {
					hoverSlot(context, containerSlot(1));
					hoverSlot(context, containerSlot(2));
					hoverSlot(context, containerSlot(3));
					hoverSlot(context, playerSlot(9));
				}));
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

		closeScreen(context);

		// 4. Chest: Space + Left-Click transfers whole inventory (+ empty/hotbar/overflow guards).
		SimpleContainer spaceChest = new SimpleContainer(27);
		spaceChest.setItem(0, new ItemStack(Items.STONE, 10));
		openThreeRowChest(context, singleplayer, spaceChest, "Space Transfer Chest", player -> {
			player.getInventory().setItem(0, new ItemStack(Items.TORCH, 7));
			player.getInventory().setItem(9, new ItemStack(Items.APPLE, 3));
			player.getInventory().setItem(10, new ItemStack(Items.DIRT, 5));
		});

		hoverSlot(context, playerSlot(9));
		context.getInput().pressKey(QuickItemTransfer.transferAllKey());
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.APPLE, 3, "Space alone without click must not transfer");
		});

		spaceClickSlot(context, playerSlot(11));
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.APPLE, 3, "Space + click on empty slot must not transfer");
		});

		spaceClickSlot(context, playerSlot(10));
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).isEmpty() && client.player.getInventory().getItem(10).isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(0), Items.TORCH, 7, "hotbar Torch untouched after Space + click push");
			assertSlot(spaceChest.getItem(0), Items.STONE, 10, "chest Stone");
			assertSlot(spaceChest.getItem(1), Items.APPLE, 3, "chest Apple");
			assertSlot(spaceChest.getItem(2), Items.DIRT, 5, "chest Dirt");
		});

		spaceClickSlot(context, containerSlot(2));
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

		spaceClickSlot(context, playerSlot(0));
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(0).isEmpty());
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			if (!player.getInventory().getItem(0).isEmpty()) {
				throw new AssertionError("Expected hotbar Torch to move to chest on explicit Space + click");
			}
			assertSlot(spaceChest.getItem(0), Items.TORCH, 7, "chest received hotbar Torch");
			assertSlot(player.getInventory().getItem(9), Items.STONE, 10, "main inv untouched when Space + clicking hotbar");
		});

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			for (int i = 9; i < 34; i++) {
				player.getInventory().setItem(i, new ItemStack(Items.STICK, 1));
			}
			for (int i = 0; i < 5; i++) {
				spaceChest.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
			}
			AutoRefill.syncSnapshot(player);
		});
		context.waitTicks(3);

		spaceClickSlot(context, containerSlot(0));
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
			AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new FurnaceMenu(id, inv, furnace, new SimpleContainerData(4)),
					Component.literal("Test Furnace")
			));
		});
		context.waitForScreen(FurnaceScreen.class);
		context.waitTicks(2);

		hoverSlot(context, playerSlot(9));
		context.getInput().scroll(1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.EGG, 16, "Egg rejected by Furnace");
			if (!furnace.getItem(0).isEmpty() || !furnace.getItem(1).isEmpty()) {
				throw new AssertionError("Expected Furnace to remain empty after pushing Egg");
			}
		});

		hoverSlot(context, playerSlot(10));
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(1).getItem().getCount() == 1);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(furnace.getItem(1), Items.OAK_LOG, 1, "Furnace fuel received Oak Log first");
			if (!furnace.getItem(0).isEmpty()) {
				throw new AssertionError("Expected Furnace material slot to remain empty while fuel has space");
			}
		});

		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> {
			context.getInput().scroll(1.0);
			context.waitFor(client -> client.player != null
					&& client.player.containerMenu.getSlot(1).getItem().getCount() == 64
					&& client.player.containerMenu.getSlot(0).getItem().getCount() == 32);
			context.waitTicks(2);
		});
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(furnace.getItem(1), Items.OAK_LOG, 64, "Furnace fuel filled to 64 Oak Logs");
			assertSlot(furnace.getItem(0), Items.OAK_LOG, 32, "Furnace material received overflow 32 Oak Logs");
		});

		singleplayer.getServer().runOnServer(server -> furnace.setItem(0, ItemStack.EMPTY));
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().isEmpty());
		hoverSlot(context, playerSlot(12));
		context.getInput().scroll(1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(12), Items.COAL, 8, "Coal stays in player inv when fuel full");
			if (!furnace.getItem(0).isEmpty()) {
				throw new AssertionError("Coal must NOT spill into Furnace material slot");
			}
		});

		hoverSlot(context, playerSlot(13));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> {
			context.getInput().scroll(1.0);
			context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().is(Items.RAW_IRON));
			context.waitTicks(2);
		});
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(furnace.getItem(0), Items.RAW_IRON, 10, "Raw Iron inserted into Furnace material slot");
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

		// Smoker check
		SimpleContainer smoker = new SimpleContainer(3);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.RAW_IRON, 5));
			player.getInventory().setItem(10, new ItemStack(Items.BEEF, 6));
			player.getInventory().setItem(11, new ItemStack(Items.OAK_LOG, 64));
			player.getInventory().setItem(12, new ItemStack(Items.OAK_LOG, 10));
			AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new SmokerMenu(id, inv, smoker, new SimpleContainerData(4)),
					Component.literal("Test Smoker")
			));
		});
		context.waitForScreen(SmokerScreen.class);
		context.waitTicks(2);

		spaceClickSlot(context, playerSlot(9));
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

		// 6. Special-slot container: Brewing Stand.
		SimpleContainer brewing = new SimpleContainer(5);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.EGG, 4));
			player.getInventory().setItem(10, new ItemStack(Items.BLAZE_POWDER, 64));
			player.getInventory().setItem(11, new ItemStack(Items.BLAZE_POWDER, 10));
			player.getInventory().setItem(12, PotionContents.createItemStack(Items.POTION, Potions.WATER));
			AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new BrewingStandMenu(id, inv, brewing, new SimpleContainerData(4)),
					Component.literal("Test Brewing Stand")
			));
		});
		context.waitForScreen(BrewingStandScreen.class);
		context.waitTicks(2);

		spaceClickSlot(context, playerSlot(9));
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

		// 7. Bundle & Shulker Box edge cases.
		SimpleContainer bundleChest = new SimpleContainer(27);
		bundleChest.setItem(0, bundleOf(new ItemStack(Items.APPLE, 4), new ItemStack(Items.STONE, 8)));
		openThreeRowChest(context, singleplayer, bundleChest, "Bundle Chest", player -> {});

		hoverSlot(context, containerSlot(0));
		context.getInput().scroll(-1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			assertSlot(bundleChest.getItem(0), Items.BUNDLE, 1, "non-empty Bundle stays in chest on plain scroll");
		});

		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> {
			context.getInput().scroll(-1.0);
			context.waitFor(client -> client.player != null && client.player.getInventory().getItem(9).is(Items.BUNDLE));
			context.waitTicks(2);
		});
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

		SimpleContainer shulkerInv = new SimpleContainer(27);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.SHULKER_BOX));
			player.getInventory().setItem(10, new ItemStack(Items.DIAMOND, 3));
			AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new ShulkerBoxMenu(id, inv, shulkerInv),
					Component.literal("Shulker Guard")
			));
		});
		context.waitForScreen(ShulkerBoxScreen.class);
		context.waitTicks(2);

		spaceClickSlot(context, playerSlot(9));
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
			AutoRefill.syncSnapshot(player);
			PortableWorkstation.CRAFTING_TABLE.open(player);
		});
		context.waitForScreen(CraftingScreen.class);
		context.waitTicks(2);

		hoverSlot(context, playerSlot(9));
		context.getInput().scroll(1.0);
		context.waitTicks(2);
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getInventory().getItem(9), Items.OAK_PLANKS, 16, "Crafting Table must NOT quick-transfer");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);

		BlockPos[] anvilPos = new BlockPos[1];
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			anvilPos[0] = player.blockPosition().offset(0, 0, 1);
			player.level().setBlockAndUpdate(anvilPos[0], Blocks.ANVIL.defaultBlockState());
			player.getInventory().clearContent();
			player.getInventory().setItem(9, new ItemStack(Items.DIAMOND_SWORD));
			player.getInventory().setItem(10, new ItemStack(Items.IRON_INGOT, 4));
			AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> new AnvilMenu(id, inv, ContainerLevelAccess.create(player.level(), anvilPos[0])),
					Component.literal("Test Anvil")
			));
		});
		context.waitForScreen(AnvilScreen.class);
		context.waitTicks(2);

		hoverSlot(context, playerSlot(9));
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.containerMenu.getSlot(0).getItem().is(Items.DIAMOND_SWORD));
		context.waitTicks(2);

		spaceClickSlot(context, playerSlot(10));
		context.waitTicks(2);
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			if (!screen.getMenu().getCarried().isEmpty()) {
				for (Slot slot : screen.getMenu().slots) {
					if (slot.container instanceof Inventory && slot.getContainerSlot() == 10) {
						((ScreenAccess) screen).inventorytweaks$clickSlot(slot, 0, ContainerInput.PICKUP);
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

		// 9. Survival InventoryScreen (no pinned panel): hotbar <-> main inventory + armor equip + 2x2 crafting grid guard.
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.APPLE, 4));
			player.getInventory().setItem(1, new ItemStack(Items.STONE, 8));
			player.getInventory().setItem(2, new ItemStack(Items.COBBLESTONE, 10));
			player.getInventory().setItem(3, new ItemStack(Items.TORCH, 6));
			player.getInventory().setItem(4, new ItemStack(Items.GOLD_INGOT, 5));
			player.getInventory().setItem(5, new ItemStack(Items.DIAMOND_HELMET));
			AutoRefill.syncSnapshot(player);
		});
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(5).is(Items.DIAMOND_HELMET));

		openInventory(context);

		hoverSlot(context, playerSlot(5));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () -> context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT));
		context.waitFor(client -> client.player != null && client.player.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET));
		context.waitTicks(2);

		hoverSlot(context, playerSlot(0));
		withHeldKey(context, InputConstants.KEY_LSHIFT, () ->
				withHeldMouse(context, InputConstants.MOUSE_BUTTON_LEFT, () -> hoverSlot(context, playerSlot(1))));
		context.waitTicks(3);

		hoverSlot(context, playerSlot(2));
		context.getInput().scroll(1.0);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(2).getCount() == 9);
		context.waitTicks(2);
		context.getInput().scroll(-1.0);
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(2).getCount() == 10);
		context.waitTicks(2);

		spaceClickSlot(context, playerSlot(3));
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(4).isEmpty());
		context.waitTicks(2);

		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			ScreenAccess access = (ScreenAccess) screen;
			Slot inv9 = null;
			for (Slot s : screen.getMenu().slots) {
				if (s.container instanceof Inventory && s.getContainerSlot() == 9) {
					inv9 = s;
					break;
				}
			}
			access.inventorytweaks$clickSlot(inv9, 0, ContainerInput.PICKUP);
			access.inventorytweaks$clickSlot(screen.getMenu().getSlot(1), 1, ContainerInput.PICKUP);
			access.inventorytweaks$clickSlot(inv9, 0, ContainerInput.PICKUP);
		});
		context.waitTicks(2);

		spaceClickSlot(context, playerSlot(10));
		context.waitFor(client -> client.player != null && client.player.getInventory().getItem(10).isEmpty());
		context.waitTicks(2);

		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			assertSlot(player.getItemBySlot(EquipmentSlot.HEAD), Items.DIAMOND_HELMET, 1, "Diamond Helmet equipped via Shift+Click");
			assertSlot(player.inventoryMenu.getSlot(1).getItem(), Items.APPLE, 1, "2x2 crafting grid untouched by Space+Click");
			assertSlot(player.getInventory().getItem(0), Items.APPLE, 3, "main inv Apple moved to hotbar");
			assertSlot(player.getInventory().getItem(1), Items.STONE, 8, "main inv Stone moved to hotbar");
			assertSlot(player.getInventory().getItem(2), Items.COBBLESTONE, 10, "main inv Cobblestone moved to hotbar");
			assertSlot(player.getInventory().getItem(3), Items.TORCH, 6, "main inv Torch moved to hotbar");
			assertSlot(player.getInventory().getItem(4), Items.GOLD_INGOT, 5, "main inv Gold Ingot moved to hotbar");
		});

		context.setScreen(() -> null);
		context.waitForScreen(null);
		singleplayer.getServer().runOnServer(server -> getSinglePlayer(server).setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY));
	}
}
