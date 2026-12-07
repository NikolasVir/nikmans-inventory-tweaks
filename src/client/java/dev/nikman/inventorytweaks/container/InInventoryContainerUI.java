package dev.nikman.inventorytweaks.container;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.container.ContainerIndicatorOverlay.DragMode;
import dev.nikman.inventorytweaks.container.ContainerPanelLayout.Rect;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.ContainerLocator;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.TargetType;
import dev.nikman.inventorytweaks.container.ContainerSearch.Kind;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess;
import dev.nikman.inventorytweaks.transfer.QuickItemTransfer;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.Direction;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.ContainerPos;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ScrollWheelHandler;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Util;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.joml.Vector2i;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * In-Inventory Container UI for Shulker Boxes and Ender Chests:
 * - Floating chest-style hover preview alongside the vanilla tooltip (Shulker color tint / End Portal style).
 * - Client-only preview fallback when the mod is absent on the server.
 * - Configurable Alt keybind to pin/stack floating UIs for full vanilla + mod interactions (recursive nesting).
 */
public final class InInventoryContainerUI {
	private static final long DOUBLE_CLICK_MS = 250L;

	private static final Map<Screen, ScreenPanels> SESSIONS = new WeakHashMap<>();

	private static @Nullable KeyMapping pinContainerKey;

	private InInventoryContainerUI() {
	}

	public static KeyMapping pinContainerKey() {
		if (pinContainerKey == null) {
			throw new IllegalStateException("InInventoryContainerUI.register() not called yet");
		}
		return pinContainerKey;
	}

	public static void register() {
		pinContainerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nikmans-inventory-tweaks.pin_container",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_LALT,
				InventorySorter.KEY_CATEGORY
		));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}

			ScreenPanels state = new ScreenPanels();
			SESSIONS.put(screen, state);

			ScreenEvents.remove(screen).register(SESSIONS::remove);
			ScreenEvents.afterTick(screen).register(s -> validatePinnedStack(containerScreen, state));

			ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> onAllowKeyPress(containerScreen, state, event));
			ScreenKeyboardEvents.afterKeyRelease(screen).register((s, event) -> {
				if (matchesPinKey(event)) {
					state.pinKeyHeld = false;
				}
			});

			ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> onAllowMouseClick(containerScreen, state, event));
			ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) -> onAllowMouseDrag(containerScreen, state, event));
			ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> onAllowMouseRelease(containerScreen, state, event));
			ScreenMouseEvents.allowMouseScroll(screen).register((s, mouseX, mouseY, scrollX, scrollY) ->
					onAllowMouseScroll(containerScreen, state, mouseX, mouseY, scrollX, scrollY));
		});
	}

	// ---- Public inspection helpers (also used by AbstractContainerScreenMixin & tests) ----

	public static int getPinnedCount(AbstractContainerScreen<?> screen) {
		ScreenPanels state = SESSIONS.get(screen);
		return state != null ? state.pinnedStack.size() : 0;
	}

	public static @Nullable Rect getTopPinnedRect(AbstractContainerScreen<?> screen) {
		ScreenPanels state = SESSIONS.get(screen);
		return state != null && !state.pinnedStack.isEmpty() ? state.pinnedStack.getLast().rect() : null;
	}

	public static @Nullable Rect getPreviewRect(AbstractContainerScreen<?> screen) {
		ScreenPanels state = SESSIONS.get(screen);
		return state != null && state.hoverPreview != null ? state.hoverPreview.rect() : null;
	}

	public static boolean isOverPinnedPanel(AbstractContainerScreen<?> screen, double x, double y) {
		ScreenPanels state = SESSIONS.get(screen);
		if (state == null || state.pinnedStack.isEmpty()) {
			return false;
		}
		for (Panel panel : state.pinnedStack) {
			if (panel.rect().contains(x, y)) {
				return true;
			}
		}
		return false;
	}

	public static void renderPanels(AbstractContainerScreen<?> screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		ScreenPanels state = SESSIONS.get(screen);
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (state == null || player == null) {
			return;
		}

		validatePinnedStack(screen, state);
		updateHoverPreview(screen, state, player, mouseX, mouseY);
		ContainerPanelRenderer.renderAll(screen, state, graphics, client.font, player, mouseX, mouseY);
	}

	public static boolean extractTooltip(AbstractContainerScreen<?> screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		ScreenPanels state = SESSIONS.get(screen);
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (state == null || player == null) {
			return false;
		}
		return ContainerPanelRenderer.extractTooltip(
				screen, state, graphics, client, player, mouseX, mouseY, pinContainerKey, canPinOnScreen(screen)
		);
	}

	// ---- Preview & Pinning ----

	private static void updateHoverPreview(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			Player player,
			int mouseX,
			int mouseY
	) {
		if (!screen.getMenu().getCarried().isEmpty()) {
			state.hoverPreview = null;
			return;
		}
		HoveredTarget target = findHoveredPinnableContainer(screen, state, player, mouseX, mouseY);
		if (target == null || isAlreadyPinned(state, target.locator())) {
			state.hoverPreview = null;
			return;
		}
		Rect rect = placePanelRect(screen, state, target, mouseX, mouseY);
		state.hoverPreview = new Panel(target.locator(), rect, target.title(), target.tintColor(), target.isEnderChest());
	}

	static @Nullable HoveredTarget findHoveredPinnableContainer(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			Player player,
			double mouseX,
			double mouseY
	) {
		if (!state.pinnedStack.isEmpty()) {
			Panel top = state.pinnedStack.getLast();
			if (top.rect().contains(mouseX, mouseY)) {
				int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), mouseX, mouseY);
				if (slotIdx < 0) {
					return null;
				}
				Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator(), false);
				if (container == null) {
					return null;
				}
				ItemStack stack = container.getItem(slotIdx);
				Kind kind = panelKindOf(stack);
				if (kind == null) {
					return null;
				}
				ContainerLocator childLocator;
				if (kind == Kind.ENDER_CHEST) {
					childLocator = ContainerLocator.enderChest();
				} else if (top.locator().type() == TargetType.ENDER_CHEST) {
					childLocator = ContainerLocator.enderChestShulker(slotIdx);
				} else {
					return null;
				}
				return buildHoveredTarget(
						childLocator, stack, kind,
						ContainerPanelLayout.slotScreenX(top.rect(), slotIdx),
						ContainerPanelLayout.slotScreenY(top.rect(), slotIdx)
				);
			}
			if (isOverPinnedPanel(screen, mouseX, mouseY)) {
				return null;
			}
		}

		Slot baseSlot = ((ScreenAccess) screen).inventorytweaks$getSlotAt(mouseX, mouseY);
		if (baseSlot == null || !baseSlot.isActive() || !baseSlot.hasItem()) {
			return null;
		}
		ItemStack stack = baseSlot.getItem();
		Kind kind = panelKindOf(stack);
		if (kind == null) {
			return null;
		}
		ContainerLocator locator = kind == Kind.ENDER_CHEST
				? ContainerLocator.enderChest()
				: ContainerLocator.menuShulker(baseSlot.index);
		ContainerPos pos = (ContainerPos) screen;
		return buildHoveredTarget(locator, stack, kind, pos.inventorytweaks$getLeftPos() + baseSlot.x, pos.inventorytweaks$getTopPos() + baseSlot.y);
	}

	private static HoveredTarget buildHoveredTarget(ContainerLocator locator, ItemStack stack, Kind kind, int sx, int sy) {
		boolean isEnderChest = kind == Kind.ENDER_CHEST;
		int tint = isEnderChest ? ContainerPanelRenderer.ENDER_FRAME_TINT : shulkerTintOf(stack);
		return new HoveredTarget(locator, stack, stack.getHoverName(), tint, isEnderChest, sx, sy);
	}

	private static Rect placePanelRect(AbstractContainerScreen<?> screen, ScreenPanels state, HoveredTarget target, int mouseX, int mouseY) {
		List<Rect> existing = new ArrayList<>(state.pinnedStack.size());
		for (Panel panel : state.pinnedStack) {
			existing.add(panel.rect());
		}
		return ContainerPanelLayout.placePreview(
				target.slotScreenX(), target.slotScreenY(), mouseX, mouseY, screen.width, screen.height, existing
		);
	}

	private static @Nullable Kind panelKindOf(ItemStack stack) {
		Kind kind = ContainerInsert.containerKindForInsert(stack);
		return (kind == Kind.SHULKER_BOX || kind == Kind.ENDER_CHEST) ? kind : null;
	}

	private static int shulkerTintOf(ItemStack stack) {
		if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock shulkerBlock) {
			DyeColor color = shulkerBlock.getColor();
			return ContainerPanelLayout.shulkerTintColor(color != null ? color.getTextureDiffuseColor() : null);
		}
		return ContainerPanelLayout.shulkerTintColor(null);
	}

	private static boolean isAlreadyPinned(ScreenPanels state, ContainerLocator locator) {
		for (Panel panel : state.pinnedStack) {
			if (panel.locator().equals(locator)
					|| (locator.type() == TargetType.ENDER_CHEST && panel.locator().type() == TargetType.ENDER_CHEST)) {
				return true;
			}
		}
		return false;
	}

	private static boolean canPinOnScreen(AbstractContainerScreen<?> screen) {
		return ClientNetworking.isServerModPresent() && !(screen instanceof CreativeModeInventoryScreen);
	}

	private static boolean handlePinKeyTap(AbstractContainerScreen<?> screen, ScreenPanels state) {
		if (!canPinOnScreen(screen)) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return false;
		}

		double mx = client.mouseHandler.getScaledXPos(client.getWindow());
		double my = client.mouseHandler.getScaledYPos(client.getWindow());
		HoveredTarget target = findHoveredPinnableContainer(screen, state, player, mx, my);

		if (target != null
				&& !isAlreadyPinned(state, target.locator())
				&& ContainerPanelProtocol.resolve(player, screen.getMenu(), target.locator(), true) != null) {
			Rect rect = (state.hoverPreview != null && state.hoverPreview.locator().equals(target.locator()))
					? state.hoverPreview.rect()
					: placePanelRect(screen, state, target, (int) mx, (int) my);
			state.pinnedStack.add(new Panel(target.locator(), rect, target.title(), target.tintColor(), target.isEnderChest()));
			state.hoverPreview = null;
			return true;
		}

		if (!state.pinnedStack.isEmpty()) {
			popTopPanel(state);
			return true;
		}
		return false;
	}

	private static void popTopPanel(ScreenPanels state) {
		if (!state.pinnedStack.isEmpty()) {
			state.pinnedStack.removeLast();
		}
		state.clearInteractionState();
	}

	private static void validatePinnedStack(AbstractContainerScreen<?> screen, ScreenPanels state) {
		if (state.pinnedStack.isEmpty()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null || !canPinOnScreen(screen)) {
			state.pinnedStack.clear();
			state.clearInteractionState();
			return;
		}
		for (int i = 0; i < state.pinnedStack.size(); i++) {
			if (ContainerPanelProtocol.resolve(player, screen.getMenu(), state.pinnedStack.get(i).locator(), true) == null) {
				while (state.pinnedStack.size() > i) {
					state.pinnedStack.removeLast();
				}
				state.clearInteractionState();
				break;
			}
		}
	}

	// ---- Input Handling (Vanilla + Mod Features inside Pinned Panels) ----

	private static boolean onAllowKeyPress(AbstractContainerScreen<?> screen, ScreenPanels state, KeyEvent event) {
		if (screen.isInputCaptured()) {
			return true;
		}
		if (matchesPinKey(event)) {
			if (state.pinKeyHeld) {
				return false;
			}
			state.pinKeyHeld = true;
			return !handlePinKeyTap(screen, state);
		}
		if (state.pinnedStack.isEmpty()) {
			return true;
		}

		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		if (event.isEscape() || client.options.keyInventory.matches(event)) {
			state.pinnedStack.clear();
			state.clearInteractionState();
			return true;
		}

		double mx = client.mouseHandler.getScaledXPos(client.getWindow());
		double my = client.mouseHandler.getScaledYPos(client.getWindow());
		Panel top = state.pinnedStack.getLast();
		if (!top.rect().contains(mx, my)) {
			return true;
		}

		if (InventorySorter.sortKey().matches(event)) {
			return !PinnedPanelActions.sortPinnedPanel(screen, player, top);
		}

		int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), mx, my);
		if (slotIdx < 0) {
			return true;
		}

		if (screen.getMenu().getCarried().isEmpty()) {
			int swapSlot = findSwapSlot(client, key -> key.matches(event));
			if (swapSlot >= 0) {
				PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, swapSlot, ContainerInput.SWAP);
				return false;
			}
		}

		if (client.options.keyDrop.matches(event)) {
			boolean dropAll = event.hasControlDown() || client.hasControlDown();
			PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, dropAll ? 1 : 0, ContainerInput.THROW);
			return false;
		}
		if (client.options.keyPickItem.matches(event) && player.hasInfiniteMaterials()) {
			PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, 0, ContainerInput.CLONE);
			return false;
		}
		return true;
	}

	private static boolean onAllowMouseClick(AbstractContainerScreen<?> screen, ScreenPanels state, MouseButtonEvent event) {
		if (pinContainerKey != null && pinContainerKey.matchesMouse(event)) {
			return !handlePinKeyTap(screen, state);
		}
		if (state.pinnedStack.isEmpty()) {
			return true;
		}

		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		Panel top = state.pinnedStack.getLast();
		double mx = event.x();
		double my = event.y();

		if (!top.rect().contains(mx, my)) {
			if (!isOverPinnedPanel(screen, mx, my)) {
				Slot baseSlot = ((ScreenAccess) screen).inventorytweaks$getSlotAt(mx, my);
				if (baseSlot != null) {
					boolean isPlayerSlot = PinnedPanelActions.isEligiblePlayerTarget(baseSlot, true);
					if (QuickItemTransfer.isTransferAllClick(screen, event)
							&& screen.getMenu().getCarried().isEmpty()
							&& baseSlot.hasItem()
							&& isPlayerSlot) {
						PinnedPanelActions.transferPlayerSectionToPinnedPanel(
								screen, player, top, baseSlot.getContainerSlot() < Inventory.SELECTION_SIZE
						);
						return false;
					}
					if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
							&& (event.hasShiftDown() || client.hasShiftDown())
							&& screen.getMenu().getCarried().isEmpty()
							&& isPlayerSlot) {
						state.startShiftDrag(true, baseSlot.index);
						if (baseSlot.hasItem() && !PinnedPanelActions.isBackingSlotOf(top, baseSlot)) {
							PinnedPanelActions.movePlayerStackToPanel(screen, player, top, baseSlot);
						}
						return false;
					}
					return true;
				}
				if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
						&& (event.hasShiftDown() || client.hasShiftDown())
						&& screen.getMenu().getCarried().isEmpty()
						&& isNearPlayerSlots(screen, mx, my)) {
					state.startShiftDrag(true, -1);
					return false;
				}
				if (WorkstationStrip.isOverButton(screen, mx, my)) {
					return true;
				}
			}
			popTopPanel(state);
			return false;
		}

		if (InventorySorter.sortKey().matchesMouse(event) && PinnedPanelActions.sortPinnedPanel(screen, player, top)) {
			return false;
		}

		int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), mx, my);
		if (slotIdx < 0) {
			return false;
		}

		ItemStack carried = screen.getMenu().getCarried();
		Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator(), true);
		if (container == null) {
			validatePinnedStack(screen, state);
			return false;
		}
		ItemStack clickedStack = container.getItem(slotIdx);

		if (QuickItemTransfer.isTransferAllClick(screen, event) && carried.isEmpty() && !clickedStack.isEmpty()) {
			PinnedPanelActions.transferPinnedPanelToMainInventory(screen, player, top);
			return false;
		}

		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
				&& (event.hasShiftDown() || client.hasShiftDown())
				&& carried.isEmpty()) {
			state.startShiftDrag(false, slotIdx);
			if (!clickedStack.isEmpty()) {
				PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, 0, ContainerInput.QUICK_MOVE);
			}
			return false;
		}

		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && !carried.isEmpty() && !clickedStack.isEmpty()) {
			Kind clickedKind = ContainerInsert.containerKindForInsert(clickedStack);
			Kind carriedKind = ContainerInsert.containerKindForInsert(carried);
			if ((clickedKind != null || carriedKind != null) && !ContainerInsert.isSameEnderChestPair(clickedStack, carried)) {
				PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, 1, ContainerInput.PICKUP);
				state.rightDragVisited.clear();
				state.rightDragVisited.add(slotIdx);
				if (clickedKind != null && ContainerInsert.canContainerTypeAccept(clickedKind, carried)) {
					state.rightDragMode = screen.getMenu().getCarried().isEmpty()
							? DragMode.NONE
							: DragMode.PUSH_CARRIED_INTO_CONTAINERS;
				} else if (carriedKind != null) {
					state.rightDragMode = DragMode.PULL_INTO_CARRIED_CONTAINER;
				} else {
					state.rightDragMode = DragMode.NONE;
				}
				state.consumeNextRightRelease = true;
				return false;
			}
		}

		boolean cloning = client.options.keyPickItem.matchesMouse(event) && player.hasInfiniteMaterials();
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT
				&& event.button() != InputConstants.MOUSE_BUTTON_RIGHT
				&& !cloning) {
			if (carried.isEmpty()) {
				int swapSlot = findSwapSlot(client, key -> key.matchesMouse(event));
				if (swapSlot >= 0) {
					PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, swapSlot, ContainerInput.SWAP);
				}
			}
			return false;
		}

		long now = Util.getMillis();
		boolean isDoubleClick = (event.button() == InputConstants.MOUSE_BUTTON_LEFT)
				&& (slotIdx == state.lastClickSlot)
				&& (now - state.lastClickTimeMs <= DOUBLE_CLICK_MS);
		state.lastClickSlot = slotIdx;
		state.lastClickTimeMs = now;

		if (carried.isEmpty()) {
			if (cloning) {
				PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, 0, ContainerInput.CLONE);
			} else {
				int btn = event.button() == InputConstants.MOUSE_BUTTON_RIGHT ? 1 : 0;
				PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, btn, ContainerInput.PICKUP);
			}
			state.skipNextRelease = true;
		} else if (isDoubleClick && clickedStack.isEmpty()) {
			PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, 0, ContainerInput.PICKUP_ALL);
			state.lastClickSlot = -1;
			state.lastClickTimeMs = 0L;
			state.skipNextRelease = true;
		} else {
			state.quickCrafting = true;
			state.quickCraftButton = event.button();
			state.quickCraftInitialSlot = slotIdx;
			state.quickCraftSlots.clear();
			state.quickCraftType = event.button() == InputConstants.MOUSE_BUTTON_RIGHT ? 1 : (cloning ? 2 : 0);
			if (canQuickReplacePanelSlot(container, !top.isEnderChest(), slotIdx, carried)) {
				state.quickCraftSlots.add(slotIdx);
			}
		}
		return false;
	}

	private static boolean onAllowMouseDrag(AbstractContainerScreen<?> screen, ScreenPanels state, MouseButtonEvent event) {
		if (state.pinnedStack.isEmpty()) {
			return true;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}
		Panel top = state.pinnedStack.getLast();

		if (state.shiftDragActive && event.button() == InputConstants.MOUSE_BUTTON_LEFT && client.hasShiftDown()) {
			if (state.shiftDragFromPlayer) {
				if (!isOverPinnedPanel(screen, event.x(), event.y())) {
					Slot baseSlot = ((ScreenAccess) screen).inventorytweaks$getSlotAt(event.x(), event.y());
					if (baseSlot != null
							&& PinnedPanelActions.isEligiblePlayerTarget(baseSlot, true)
							&& state.shiftDragVisited.add(baseSlot.index)
							&& baseSlot.hasItem()
							&& !PinnedPanelActions.isBackingSlotOf(top, baseSlot)) {
						PinnedPanelActions.movePlayerStackToPanel(screen, player, top, baseSlot);
					}
				}
			} else if (top.rect().contains(event.x(), event.y())) {
				int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), event.x(), event.y());
				if (slotIdx >= 0 && state.shiftDragVisited.add(slotIdx)) {
					PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, 0, ContainerInput.QUICK_MOVE);
				}
			}
			return false;
		}

		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && top.rect().contains(event.x(), event.y())) {
			ItemStack carried = screen.getMenu().getCarried();
			int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), event.x(), event.y());
			Container container = slotIdx >= 0 && !carried.isEmpty()
					? ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator(), true)
					: null;
			ItemStack hoveredStack = container != null ? container.getItem(slotIdx) : ItemStack.EMPTY;
			Kind carriedKind = ContainerInsert.containerKindForInsert(carried);

			if (state.rightDragMode == DragMode.NONE
					&& carriedKind != null
					&& carried.getCount() == 1
					&& !hoveredStack.isEmpty()
					&& ContainerIndicatorOverlay.canPullIntoContainer(carriedKind, carried, hoveredStack)) {
				state.quickCrafting = false;
				state.quickCraftSlots.clear();
				state.rightDragMode = DragMode.PULL_INTO_CARRIED_CONTAINER;
				state.consumeNextRightRelease = true;
				state.rightDragVisited.clear();
			}

			if (state.rightDragMode != DragMode.NONE) {
				if (!hoveredStack.isEmpty() && state.rightDragVisited.add(slotIdx)) {
					boolean shouldClick = state.rightDragMode == DragMode.PULL_INTO_CARRIED_CONTAINER
							? (carriedKind != null && ContainerIndicatorOverlay.canPullIntoContainer(carriedKind, carried, hoveredStack))
							: canPushCarriedIntoSlot(hoveredStack, carried);
					if (shouldClick) {
						PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), slotIdx, 1, ContainerInput.PICKUP);
					}
				}
				return false;
			}
		} else if (state.rightDragMode != DragMode.NONE && event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
			return false;
		}

		if (state.quickCrafting && event.button() == state.quickCraftButton) {
			if (top.rect().contains(event.x(), event.y())) {
				int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), event.x(), event.y());
				ItemStack carried = screen.getMenu().getCarried();
				if (slotIdx >= 0 && !carried.isEmpty()
						&& (carried.getCount() > state.quickCraftSlots.size() || state.quickCraftType == 2)) {
					Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator(), true);
					if (container != null && canQuickReplacePanelSlot(container, !top.isEnderChest(), slotIdx, carried)) {
						state.quickCraftSlots.add(slotIdx);
					}
				}
			}
			return false;
		}

		return !top.rect().contains(event.x(), event.y());
	}

	private static boolean onAllowMouseRelease(AbstractContainerScreen<?> screen, ScreenPanels state, MouseButtonEvent event) {
		if (state.pinnedStack.isEmpty()) {
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && state.shiftDragActive) {
			state.shiftDragActive = false;
			state.shiftDragVisited.clear();
			return false;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT
				&& (state.rightDragMode != DragMode.NONE || state.consumeNextRightRelease)) {
			state.rightDragMode = DragMode.NONE;
			state.consumeNextRightRelease = false;
			state.rightDragVisited.clear();
			return false;
		}
		if (state.skipNextRelease) {
			state.skipNextRelease = false;
			return false;
		}
		if (state.quickCrafting) {
			Minecraft client = Minecraft.getInstance();
			Player player = client != null ? client.player : null;
			Panel top = state.pinnedStack.getLast();
			if (player != null && event.button() == state.quickCraftButton) {
				int btn = state.quickCraftType == 1 ? 1 : 0;
				List<Integer> slots = new ArrayList<>(state.quickCraftSlots);
				if (slots.size() > 1) {
					PinnedPanelActions.sendAndPredictQuickCraft(screen, player, top.locator(), state.quickCraftType, slots);
				} else {
					int targetSlot = slots.size() == 1 ? slots.getFirst() : state.quickCraftInitialSlot;
					if (targetSlot >= 0) {
						PinnedPanelActions.sendAndPredictClick(screen, player, top.locator(), targetSlot, btn, ContainerInput.PICKUP);
					}
				}
			}
			state.quickCrafting = false;
			state.quickCraftInitialSlot = -1;
			state.quickCraftSlots.clear();
			return false;
		}
		return !isOverPinnedPanel(screen, event.x(), event.y());
	}

	private static boolean onAllowMouseScroll(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			double mouseX,
			double mouseY,
			double scrollX,
			double scrollY
	) {
		if ((scrollX == 0.0 && scrollY == 0.0) || state.pinnedStack.isEmpty() || !screen.getMenu().getCarried().isEmpty()) {
			return true;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		Panel top = state.pinnedStack.getLast();
		boolean shiftDown = client.hasShiftDown();

		if (top.rect().contains(mouseX, mouseY)) {
			int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), mouseX, mouseY);
			Container container = slotIdx >= 0 ? ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator(), true) : null;
			ItemStack hoveredStack = container != null ? container.getItem(slotIdx) : ItemStack.EMPTY;
			if (hoveredStack.isEmpty()) {
				return false;
			}

			Vector2i wheelXY = state.scrollWheelHandler.onMouseScroll(scrollX, scrollY);
			if (!shiftDown && hoveredStack.is(ItemTags.BUNDLES)) {
				int shown = BundleItem.getNumberOfItemsToShow(hoveredStack);
				if (shown > 0) {
					int bundleWheel = wheelXY.y == 0 ? -wheelXY.x : wheelXY.y;
					if (bundleWheel != 0) {
						int current = BundleItem.getSelectedItemIndex(hoveredStack);
						int next = ScrollWheelHandler.getNextScrollWheelSelection(bundleWheel, current, shown);
						if (next != current) {
							PinnedPanelActions.selectAndPredictBundleItem(screen, player, top.locator(), slotIdx, next);
						}
					}
					return false;
				}
			}

			dispatchScrollTransfer(screen, player, top, slotIdx, null, hoveredStack, wheelXY.y, shiftDown);
			return false;
		}

		if (scrollY == 0.0 || isOverPinnedPanel(screen, mouseX, mouseY)) {
			return true;
		}

		Slot baseSlot = ((ScreenAccess) screen).inventorytweaks$getSlotAt(mouseX, mouseY);
		if (baseSlot != null
				&& baseSlot.hasItem()
				&& PinnedPanelActions.isEligiblePlayerTarget(baseSlot, true)
				&& !PinnedPanelActions.isBackingSlotOf(top, baseSlot)) {
			ItemStack hoveredStack = baseSlot.getItem();
			if (!shiftDown && hoveredStack.is(ItemTags.BUNDLES) && BundleItem.getNumberOfItemsToShow(hoveredStack) > 0) {
				return true;
			}
			int wheel = state.scrollWheelHandler.onMouseScroll(scrollX, scrollY).y;
			dispatchScrollTransfer(screen, player, top, -1, baseSlot, hoveredStack, wheel, shiftDown);
			return false;
		}

		return true;
	}

	private static void dispatchScrollTransfer(
			AbstractContainerScreen<?> screen,
			Player player,
			Panel top,
			int hoveredPanelSlot,
			@Nullable Slot hoveredPlayerSlot,
			ItemStack hoveredStack,
			int wheel,
			boolean shiftDown
	) {
		Direction direction = QuickTransferPlanner.resolveScrollDirection(wheel, ModConfig.get().invertScrollDirection);
		if (direction == null) {
			return;
		}
		if (shiftDown) {
			PinnedPanelActions.transferAllMatchingWithPanel(screen, player, top, hoveredStack.copy(), direction);
		} else {
			PinnedPanelActions.transferSingleItems(
					screen, player, top, hoveredPanelSlot, hoveredPlayerSlot, hoveredStack.copy(), direction, Math.abs(wheel)
			);
		}
	}

	// ---- Helpers ----

	private static boolean canQuickReplacePanelSlot(Container container, boolean isShulker, int slotIdx, ItemStack carried) {
		if (isShulker && !carried.getItem().canFitInsideContainerItems()) {
			return false;
		}
		ItemStack existing = container.getItem(slotIdx);
		return existing.isEmpty()
				|| (ItemStack.isSameItemSameComponents(existing, carried) && existing.getCount() <= carried.getMaxStackSize());
	}

	private static boolean canPushCarriedIntoSlot(ItemStack hoveredStack, ItemStack carried) {
		Kind hoveredKind = ContainerInsert.containerKindForInsert(hoveredStack);
		return hoveredKind != null
				&& !ContainerInsert.isSameEnderChestPair(hoveredStack, carried)
				&& ContainerInsert.canContainerTypeAccept(hoveredKind, carried);
	}

	private static int findSwapSlot(Minecraft client, Predicate<KeyMapping> matcher) {
		if (matcher.test(client.options.keySwapOffhand)) {
			return Inventory.SLOT_OFFHAND;
		}
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
			if (matcher.test(client.options.keyHotbarSlots[i])) {
				return i;
			}
		}
		return -1;
	}

	private static boolean isNearPlayerSlots(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
		ContainerPos pos = (ContainerPos) screen;
		int left = pos.inventorytweaks$getLeftPos();
		int top = pos.inventorytweaks$getTopPos();
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		for (Slot slot : screen.getMenu().slots) {
			if (PinnedPanelActions.isEligiblePlayerTarget(slot, true)) {
				int sx = left + slot.x;
				int sy = top + slot.y;
				minX = Math.min(minX, sx);
				minY = Math.min(minY, sy);
				maxX = Math.max(maxX, sx + 16);
				maxY = Math.max(maxY, sy + 16);
			}
		}
		return minX <= maxX
				&& mouseX >= minX - 4 && mouseX <= maxX + 4
				&& mouseY >= minY - 4 && mouseY <= maxY + 4;
	}

	private static boolean matchesPinKey(KeyEvent event) {
		if (pinContainerKey == null || pinContainerKey.isUnbound()) {
			return false;
		}
		return pinContainerKey.matches(event)
				|| (pinContainerKey.isDefault() && event.key() == InputConstants.KEY_RALT);
	}

	// ---- Data models (package-private for ContainerPanelRenderer & PinnedPanelActions) ----

	record HoveredTarget(
			ContainerLocator locator,
			ItemStack stack,
			Component title,
			int tintColor,
			boolean isEnderChest,
			int slotScreenX,
			int slotScreenY
	) {
	}

	record Panel(
			ContainerLocator locator,
			Rect rect,
			Component title,
			int tintColor,
			boolean isEnderChest
	) {
	}

	static final class ScreenPanels {
		final List<Panel> pinnedStack = new ArrayList<>();
		@Nullable Panel hoverPreview;
		boolean pinKeyHeld;

		final ScrollWheelHandler scrollWheelHandler = new ScrollWheelHandler();
		boolean quickCrafting;
		int quickCraftButton;
		int quickCraftType;
		int quickCraftInitialSlot = -1;
		final Set<Integer> quickCraftSlots = new LinkedHashSet<>();
		boolean skipNextRelease;

		int lastClickSlot = -1;
		long lastClickTimeMs;

		boolean shiftDragActive;
		boolean shiftDragFromPlayer;
		final Set<Integer> shiftDragVisited = new HashSet<>();

		DragMode rightDragMode = DragMode.NONE;
		boolean consumeNextRightRelease;
		final Set<Integer> rightDragVisited = new HashSet<>();

		void startShiftDrag(boolean fromPlayer, int initialIndex) {
			this.shiftDragActive = true;
			this.shiftDragFromPlayer = fromPlayer;
			this.shiftDragVisited.clear();
			if (initialIndex >= 0) {
				this.shiftDragVisited.add(initialIndex);
			}
		}

		void clearInteractionState() {
			this.quickCrafting = false;
			this.quickCraftInitialSlot = -1;
			this.quickCraftSlots.clear();
			this.skipNextRelease = false;
			this.shiftDragActive = false;
			this.shiftDragVisited.clear();
			this.rightDragMode = DragMode.NONE;
			this.consumeNextRightRelease = false;
			this.rightDragVisited.clear();
		}
	}
}
