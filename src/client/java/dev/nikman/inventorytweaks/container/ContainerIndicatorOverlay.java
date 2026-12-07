package dev.nikman.inventorytweaks.container;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.container.ContainerInsert.Indicator;
import dev.nikman.inventorytweaks.container.ContainerSearch.Kind;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Renders the bottom-right container indicator square (Green/White/Red) on container slots
 * when carrying an item on the cursor, configures the client-side quick-insert guard,
 * and supports right-click drag sweeping (sliding) for quick container insertion.
 */
public final class ContainerIndicatorOverlay {
	private static final int BORDER_COLOR = 0xCC000000;
	private static final int GREEN_COLOR = 0xFF55FF55;
	private static final int WHITE_COLOR = 0xFFFFFFFF;
	private static final int RED_COLOR = 0xFFFF5555;

	private ContainerIndicatorOverlay() {
	}

	enum DragMode {
		NONE,
		PULL_INTO_CARRIED_CONTAINER,
		PUSH_CARRIED_INTO_CONTAINERS
	}

	private static final class DragSession {
		DragMode mode = DragMode.NONE;
		boolean consumeNextRelease;
		final Set<Integer> visitedSlots = new HashSet<>();

		void start(DragMode dragMode, int initialSlotIndex) {
			this.mode = dragMode;
			this.consumeNextRelease = true;
			this.visitedSlots.clear();
			if (initialSlotIndex >= 0) {
				this.visitedSlots.add(initialSlotIndex);
			}
		}

		void reset() {
			this.mode = DragMode.NONE;
			this.consumeNextRelease = false;
			this.visitedSlots.clear();
		}
	}

	public static void register() {
		ContainerInsert.setClientClickGuard((player, clickedKind, carriedKind) -> {
			if (!ClientNetworking.isServerModPresent()) {
				return false;
			}
			Minecraft client = Minecraft.getInstance();
			if (client != null && client.gui.screen() instanceof CreativeModeInventoryScreen) {
				// Creative inventory tab syncs inventory slots client-side only, not Ender Chest contents.
				return clickedKind != Kind.ENDER_CHEST && carriedKind != Kind.ENDER_CHEST;
			}
			return true;
		});

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}

			DragSession session = new DragSession();

			ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
					onAllowMouseClick(containerScreen, session, event));

			ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) ->
					onAllowMouseDrag(containerScreen, session, event));

			ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> {
				if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT
						&& (session.mode != DragMode.NONE || session.consumeNextRelease)) {
					session.reset();
					((ScreenAccess) containerScreen).inventorytweaks$cancelQuickCraft();
					return false;
				}
				return true;
			});
		});
	}

	private static boolean onAllowMouseClick(
			AbstractContainerScreen<?> screen,
			DragSession session,
			MouseButtonEvent event
	) {
		if (event.button() != InputConstants.MOUSE_BUTTON_RIGHT || !ClientNetworking.isServerModPresent()) {
			return true;
		}
		ItemStack carried = screen.getMenu().getCarried();
		if (carried.isEmpty()) {
			return true;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		ScreenAccess access = (ScreenAccess) screen;
		Slot clicked = access.inventorytweaks$getSlotAt(event.x(), event.y());
		if (clicked == null || !clicked.hasItem() || !clicked.allowModification(player)) {
			return true;
		}

		ItemStack clickedStack = clicked.getItem();
		Kind clickedKind = ContainerInsert.containerKindForInsert(clickedStack);
		Kind carriedKind = ContainerInsert.containerKindForInsert(carried);
		if (clickedKind == null && carriedKind == null) {
			return true;
		}
		if (isBlockedForScreen(screen, clickedKind, carriedKind, clickedStack, carried)) {
			return true;
		}

		// Execute right-click quick-insert immediately on press so dragging across slots sweeps cleanly.
		access.inventorytweaks$clickSlot(clicked, 1, ContainerInput.PICKUP);

		if (clickedKind != null && ContainerInsert.canContainerTypeAccept(clickedKind, carried)) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				session.start(DragMode.PUSH_CARRIED_INTO_CONTAINERS, clicked.index);
			} else {
				session.reset();
				session.consumeNextRelease = true;
			}
		} else if (carriedKind != null) {
			session.start(DragMode.PULL_INTO_CARRIED_CONTAINER, clicked.index);
		} else {
			session.reset();
			session.consumeNextRelease = true;
		}
		return false;
	}

	private static boolean onAllowMouseDrag(
			AbstractContainerScreen<?> screen,
			DragSession session,
			MouseButtonEvent event
	) {
		if (event.button() != InputConstants.MOUSE_BUTTON_RIGHT || !ClientNetworking.isServerModPresent()) {
			return true;
		}
		ItemStack carried = screen.getMenu().getCarried();
		if (carried.isEmpty()) {
			return true;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		ScreenAccess access = (ScreenAccess) screen;
		Slot hovered = access.inventorytweaks$getSlotAt(event.x(), event.y());

		if (session.mode == DragMode.NONE) {
			// Also allow starting a right-click drag from an empty slot/background with a single container on cursor.
			Kind carriedKind = ContainerInsert.containerKindForInsert(carried);
			if (carriedKind == null
					|| carried.getCount() != 1
					|| hovered == null
					|| !hovered.hasItem()
					|| !hovered.allowModification(player)
					|| !canPullOnDrag(screen, carriedKind, carried, hovered.getItem())) {
				return true;
			}
			access.inventorytweaks$cancelQuickCraft();
			session.start(DragMode.PULL_INTO_CARRIED_CONTAINER, -1);
		}

		if (hovered != null && hovered.hasItem() && hovered.allowModification(player) && session.visitedSlots.add(hovered.index)) {
			ItemStack hoveredStack = hovered.getItem();
			if (session.mode == DragMode.PULL_INTO_CARRIED_CONTAINER) {
				Kind carriedKind = ContainerInsert.containerKindForInsert(carried);
				if (carriedKind != null && canPullOnDrag(screen, carriedKind, carried, hoveredStack)) {
					access.inventorytweaks$clickSlot(hovered, 1, ContainerInput.PICKUP);
				}
			} else if (session.mode == DragMode.PUSH_CARRIED_INTO_CONTAINERS) {
				Kind hoveredKind = ContainerInsert.containerKindForInsert(hoveredStack);
				Kind carriedKind = ContainerInsert.containerKindForInsert(carried);
				if (hoveredKind != null
						&& !isBlockedForScreen(screen, hoveredKind, carriedKind, hoveredStack, carried)
						&& ContainerInsert.canContainerTypeAccept(hoveredKind, carried)) {
					access.inventorytweaks$clickSlot(hovered, 1, ContainerInput.PICKUP);
				}
			}
		}

		return false;
	}

	private static boolean canPullOnDrag(
			AbstractContainerScreen<?> screen,
			Kind carriedKind,
			ItemStack carried,
			ItemStack hoveredStack
	) {
		Kind hoveredKind = ContainerInsert.containerKindForInsert(hoveredStack);
		if (isBlockedForScreen(screen, hoveredKind, carriedKind, hoveredStack, carried)) {
			return false;
		}
		return canPullIntoContainer(carriedKind, carried, hoveredStack);
	}

	static boolean canPullIntoContainer(Kind carriedKind, ItemStack carried, ItemStack hoveredStack) {
		if (ContainerInsert.isSameEnderChestPair(hoveredStack, carried)) {
			return false;
		}
		Kind hoveredKind = ContainerInsert.containerKindForInsert(hoveredStack);
		// Never accidentally dump the cursor container into another container mid-sweep (e.g. sliding Shulker over Ender Chest).
		if (hoveredKind != null && ContainerInsert.canContainerTypeAccept(hoveredKind, carried)) {
			return false;
		}
		return ContainerInsert.canContainerTypeAccept(carriedKind, hoveredStack);
	}

	private static boolean isBlockedForScreen(
			AbstractContainerScreen<?> screen,
			@Nullable Kind clickedKind,
			@Nullable Kind carriedKind,
			ItemStack clickedStack,
			ItemStack carriedStack
	) {
		if (ContainerInsert.isSameEnderChestPair(clickedStack, carriedStack)) {
			return true;
		}
		return screen instanceof CreativeModeInventoryScreen
				&& (clickedKind == Kind.ENDER_CHEST || carriedKind == Kind.ENDER_CHEST);
	}

	public static void renderSlotIndicator(
			AbstractContainerScreen<?> screen,
			GuiGraphicsExtractor graphics,
			Slot slot
	) {
		Indicator indicator = getDisplayedIndicator(screen, slot);
		if (indicator == null) {
			return;
		}
		drawIndicatorSquare(graphics, slot.x, slot.y, indicator);
	}

	public static void drawIndicatorSquare(
			GuiGraphicsExtractor graphics,
			int slotX,
			int slotY,
			Indicator indicator
	) {
		int fillColor = switch (indicator) {
			case GREEN -> GREEN_COLOR;
			case WHITE -> WHITE_COLOR;
			case RED -> RED_COLOR;
		};
		int x0 = slotX + 11;
		int y0 = slotY + 11;
		graphics.fill(x0, y0, x0 + 5, y0 + 5, BORDER_COLOR);
		graphics.fill(x0 + 1, y0 + 1, x0 + 4, y0 + 4, fillColor);
	}

	public static @Nullable Indicator getDisplayedIndicator(AbstractContainerScreen<?> screen, Slot slot) {
		if (!ClientNetworking.isServerModPresent() || !slot.isActive() || slot.isFake() || !slot.hasItem()) {
			return null;
		}
		ItemStack carried = screen.getMenu().getCarried();
		if (carried.isEmpty()) {
			return null;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null || !slot.allowModification(player)) {
			return null;
		}
		ItemStack slotStack = slot.getItem();
		Kind kind = ContainerInsert.containerKindForInsert(slotStack);
		if (kind == null) {
			return null;
		}
		if (ContainerInsert.isSameEnderChestPair(slotStack, carried)) {
			return null;
		}
		if (screen instanceof CreativeModeInventoryScreen && kind == Kind.ENDER_CHEST) {
			return null;
		}
		return ContainerInsert.evaluateIndicator(player, slotStack, carried);
	}
}
