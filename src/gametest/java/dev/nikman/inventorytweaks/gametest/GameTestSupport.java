package dev.nikman.inventorytweaks.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.container.ContainerIndicatorOverlay;
import dev.nikman.inventorytweaks.container.ContainerInsert.Indicator;
import dev.nikman.inventorytweaks.container.ContainerPanelLayout;
import dev.nikman.inventorytweaks.container.ContainerPanelLayout.Rect;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI;
import dev.nikman.inventorytweaks.refill.AutoRefill;
import dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess;
import dev.nikman.inventorytweaks.transfer.QuickItemTransfer;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.BackButton;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.ContainerPos;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.WorkstationButton;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

@SuppressWarnings("UnstableApiUsage")
final class GameTestSupport {
	private GameTestSupport() {
	}

	static Predicate<Slot> playerSlot(int containerSlot) {
		return slot -> slot.container instanceof Inventory && slot.getContainerSlot() == containerSlot;
	}

	static Predicate<Slot> containerSlot(int containerSlot) {
		return slot -> !(slot.container instanceof Inventory) && slot.getContainerSlot() == containerSlot;
	}

	static ItemStack shulkerOf(ItemStack... items) {
		return shulkerOf(null, Arrays.asList(items));
	}

	static ItemStack shulkerOf(List<ItemStack> items) {
		return shulkerOf(null, items);
	}

	static ItemStack shulkerOf(@Nullable DyeColor color, ItemStack... items) {
		return shulkerOf(color, Arrays.asList(items));
	}

	static ItemStack shulkerOf(@Nullable DyeColor color, List<ItemStack> items) {
		ItemStack shulker = new ItemStack(color != null ? Items.DYED_SHULKER_BOX.pick(color) : Items.SHULKER_BOX);
		shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
		return shulker;
	}

	static ItemStack bundleOf(ItemStack... items) {
		ItemStack bundle = new ItemStack(Items.BUNDLE);
		List<ItemStackTemplate> templates = Arrays.stream(items)
				.map(ItemStackTemplate::fromNonEmptyStack)
				.toList();
		bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(templates));
		return bundle;
	}

	static void ensureSurvival(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		singleplayer.getServer().runCommand("gamemode survival @a");
		context.waitFor(client -> client.player != null && !client.player.hasInfiniteMaterials());
	}

	static void openInventory(ClientGameTestContext context) {
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(2);
	}

	static void closeScreen(ClientGameTestContext context) {
		context.setScreen(() -> null);
		context.waitForScreen(null);
	}

	static void closeContainerScreen(ClientGameTestContext context) {
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(null);
		context.waitTicks(2);
	}

	static void openThreeRowChest(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer,
			SimpleContainer chest,
			String title,
			Consumer<ServerPlayer> setup
	) {
		singleplayer.getServer().runOnServer(server -> {
			ServerPlayer player = getSinglePlayer(server);
			player.getInventory().clearContent();
			setup.accept(player);
			AutoRefill.syncSnapshot(player);
			player.openMenu(new SimpleMenuProvider(
					(id, inv, p) -> ChestMenu.threeRows(id, inv, chest),
					Component.literal(title)
			));
		});
		context.waitForScreen(ContainerScreen.class);
		context.waitTicks(2);
	}

	static void withHeldKey(ClientGameTestContext context, int keyCode, Runnable action) {
		context.getInput().holdKey(keyCode);
		try {
			context.waitTick();
			action.run();
		} finally {
			context.getInput().releaseKey(keyCode);
		}
	}

	static void withHeldMouse(ClientGameTestContext context, int button, Runnable action) {
		context.getInput().holdMouse(button);
		try {
			context.waitTicks(2);
			action.run();
		} finally {
			context.getInput().releaseMouse(button);
		}
	}

	static void hoverSlot(ClientGameTestContext context, Predicate<Slot> matcher) {
		double[] coords = context.computeOnClient(client -> {
			if (!(client.gui.screen() instanceof AbstractContainerScreen<?> screen)) {
				throw new AssertionError("Expected AbstractContainerScreen");
			}
			ContainerPos pos = (ContainerPos) screen;
			for (Slot slot : screen.getMenu().slots) {
				if (slot.isActive() && matcher.test(slot)) {
					double scale = client.getWindow().getGuiScale();
					return new double[]{
							(pos.inventorytweaks$getLeftPos() + slot.x + 8) * scale,
							(pos.inventorytweaks$getTopPos() + slot.y + 8) * scale
					};
				}
			}
			throw new AssertionError("Matching slot not found");
		});
		context.getInput().setCursorPos(coords[0], coords[1]);
		context.waitTicks(2);
	}

	static void hoverTopPinnedSlot(ClientGameTestContext context, int panelSlotIndex) {
		double[] coords = context.computeOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			Rect rect = InInventoryContainerUI.getTopPinnedRect(screen);
			if (rect == null) {
				throw new AssertionError("No pinned container panel open");
			}
			double scale = client.getWindow().getGuiScale();
			return new double[]{
					(ContainerPanelLayout.slotScreenX(rect, panelSlotIndex) + 8) * scale,
					(ContainerPanelLayout.slotScreenY(rect, panelSlotIndex) + 8) * scale
			};
		});
		context.getInput().setCursorPos(coords[0], coords[1]);
		context.waitTicks(2);
	}

	static void clickInventorySlot(ClientGameTestContext context, int containerSlot, int buttonNum) {
		clickMatchingSlot(context, playerSlot(containerSlot), buttonNum, "Inventory slot " + containerSlot);
	}

	static void clickMatchingSlot(ClientGameTestContext context, Predicate<Slot> matcher, int buttonNum, String label) {
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.isActive() && matcher.test(slot)) {
					((ScreenAccess) screen).inventorytweaks$clickSlot(slot, buttonNum, ContainerInput.PICKUP);
					return;
				}
			}
			throw new AssertionError("Slot not found: " + label);
		});
	}

	static void spaceClickSlot(ClientGameTestContext context, Predicate<Slot> matcher) {
		hoverSlot(context, matcher);
		context.getInput().holdKey(QuickItemTransfer.transferAllKey());
		try {
			context.waitTick();
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		} finally {
			context.getInput().releaseKey(QuickItemTransfer.transferAllKey());
		}
	}

	static void assertSlotIndicator(ClientGameTestContext context, int containerSlot, @Nullable Indicator expected) {
		assertMatchingSlotIndicator(context, playerSlot(containerSlot), expected, "slot " + containerSlot);
	}

	static void assertMatchingSlotIndicator(
			ClientGameTestContext context,
			Predicate<Slot> matcher,
			@Nullable Indicator expected,
			String label
	) {
		context.runOnClient(client -> {
			AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) client.gui.screen();
			for (Slot slot : screen.getMenu().slots) {
				if (slot.isActive() && matcher.test(slot)) {
					Indicator actual = ContainerIndicatorOverlay.getDisplayedIndicator(screen, slot);
					if (actual != expected) {
						throw new AssertionError("Expected " + label + " indicator " + expected + " but got " + actual);
					}
					return;
				}
			}
			throw new AssertionError("Slot not found: " + label);
		});
	}

	static void assertSlot(ItemStack stack, Item expectedItem, int expectedCount, String label) {
		if (!stack.is(expectedItem) || stack.getCount() != expectedCount) {
			throw new AssertionError("Expected " + label + " to be " + expectedItem + " x" + expectedCount + " but got " + stack);
		}
	}

	static void assertVisibleWorkstations(ClientGameTestContext context, Set<PortableWorkstation> expected) {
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

	static void clickWorkstationButton(ClientGameTestContext context, PortableWorkstation workstation) {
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

	static void clickBackButton(ClientGameTestContext context) {
		context.runOnClient(client -> {
			BackButton button = findBackButton(client.gui.screen());
			if (button == null || !button.visible) {
				throw new AssertionError("Expected visible BackButton on workstation screen");
			}
			button.onPress(null);
		});
	}

	static @Nullable BackButton findBackButton(@Nullable Screen screen) {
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

	static ServerPlayer getSinglePlayer(MinecraftServer server) {
		return server.getPlayerList().getPlayers().getFirst();
	}

	static void resetConfig() {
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
