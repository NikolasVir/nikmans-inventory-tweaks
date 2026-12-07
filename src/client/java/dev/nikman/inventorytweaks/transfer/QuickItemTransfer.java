package dev.nikman.inventorytweaks.transfer;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.mixin.client.AbstractFurnaceMenuAccessor;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.Direction;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.SingleMovePlan;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.SourceSlot;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.TargetSlot;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ScrollWheelHandler;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.AbstractMountInventoryMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CrafterMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.FurnaceResultSlot;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2i;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class QuickItemTransfer {
	private static final String MATCH_KEY = "M";
	private static final String OTHER_KEY = "O";
	private static final long DOUBLE_CLICK_WINDOW_MS = 250L;

	private static @Nullable KeyMapping transferAllKey;

	private QuickItemTransfer() {
	}

	public static KeyMapping transferAllKey() {
		if (transferAllKey == null) {
			throw new IllegalStateException("QuickItemTransfer.register() not called yet");
		}
		return transferAllKey;
	}

	public static void register() {
		transferAllKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nikmans-inventory-tweaks.transfer_all",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_SPACE,
				InventorySorter.KEY_CATEGORY
		));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen) || !isEligibleScreen(containerScreen)) {
				return;
			}

			ScreenSession session = new ScreenSession();

			ScreenMouseEvents.allowMouseScroll(screen).register((s, mouseX, mouseY, scrollX, scrollY) ->
					onAllowMouseScroll(containerScreen, session, mouseX, mouseY, scrollX, scrollY));

			ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
					onAllowMouseClick(containerScreen, session, event));

			ScreenMouseEvents.allowMouseDrag(screen).register((s, event, horizontalAmount, verticalAmount) ->
					onAllowMouseDrag(containerScreen, session, event));

			ScreenMouseEvents.beforeMouseRelease(screen).register((s, event) -> {
				if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
					session.endShiftDrag();
				}
			});
		});
	}

	private static boolean onAllowMouseScroll(
			AbstractContainerScreen<?> screen,
			ScreenSession session,
			double mouseX,
			double mouseY,
			double scrollX,
			double scrollY
	) {
		if (scrollY == 0.0 || !screen.getMenu().getCarried().isEmpty()) {
			return true;
		}
		ScreenAccess access = (ScreenAccess) screen;
		Slot hovered = access.inventorytweaks$getSlotAt(mouseX, mouseY);
		if (hovered == null) {
			hovered = access.inventorytweaks$getHoveredSlot();
		}
		if (hovered == null || !hovered.hasItem() || !isTransferableSlot(screen.getMenu(), hovered)) {
			return true;
		}

		Minecraft client = Minecraft.getInstance();
		boolean shiftDown = client.hasShiftDown();

		// Preserve vanilla Bundle item scroll selection when hovering a non-empty Bundle without Shift.
		if (!shiftDown
				&& hovered.getItem().is(ItemTags.BUNDLES)
				&& BundleItem.getNumberOfItemsToShow(hovered.getItem()) > 0) {
			return true;
		}

		Vector2i wheelXY = session.scrollWheelHandler.onMouseScroll(scrollX, scrollY);
		int wheel = wheelXY.y;
		if (wheel == 0) {
			return false;
		}

		Direction direction = QuickTransferPlanner.resolveScrollDirection(wheel, ModConfig.get().invertScrollDirection);
		if (direction == null) {
			return true;
		}

		if (shiftDown) {
			transferAllMatching(screen, hovered, direction);
		} else {
			transferSingleItems(screen, hovered, direction, Math.abs(wheel));
		}
		return false;
	}

	private static boolean onAllowMouseClick(
			AbstractContainerScreen<?> screen,
			ScreenSession session,
			net.minecraft.client.input.MouseButtonEvent event
	) {
		ScreenAccess access = (ScreenAccess) screen;
		Slot clicked = access.inventorytweaks$getSlotAt(event.x(), event.y());

		boolean mouseTransferAll = transferAllKey != null && transferAllKey.matchesMouse(event);
		boolean modifierTransferAll = !screen.isInputCaptured()
				&& event.button() == InputConstants.MOUSE_BUTTON_LEFT
				&& isTransferAllModifierDown();
		if ((mouseTransferAll || modifierTransferAll)
				&& screen.getMenu().getCarried().isEmpty()
				&& clicked != null
				&& clicked.hasItem()
				&& isTransferableSlot(screen.getMenu(), clicked)) {
			transferInventoryOfSlot(screen, clicked);
			return false;
		}

		Minecraft client = Minecraft.getInstance();
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT
				|| !(event.hasShiftDown() || client.hasShiftDown())
				|| !screen.getMenu().getCarried().isEmpty()) {
			return true;
		}

		if (clicked == null || !isTransferableSlot(screen.getMenu(), clicked)) {
			return true;
		}

		boolean clickedSourceSide = isSourcePrimarySide(screen.getMenu(), clicked);
		long now = Util.getMillis();

		if (!clicked.hasItem()) {
			// Preserve vanilla Shift + Double-Click: second click on the emptied slot moves all matching items.
			if (clicked.index == session.lastShiftClickSlot
					&& now - session.lastShiftClickTimeMs <= DOUBLE_CLICK_WINDOW_MS
					&& !session.lastShiftMovedItem.isEmpty()) {
				Direction dir = session.lastShiftFromPlayer ? Direction.PUSH_TO_CONTAINER : Direction.PULL_INTO_PLAYER;
				transferAllMatchingByStack(screen, session.lastShiftMovedItem, dir, null);
				session.clearLastShiftClick();
				return false;
			}
			session.startShiftDrag(clickedSourceSide);
			return false;
		}

		if (!isValidSourceSlot(clicked, client.player)) {
			session.startShiftDrag(clickedSourceSide);
			return false;
		}

		ItemStack movedCopy = clicked.getItem().copy();
		session.startShiftDrag(clickedSourceSide);
		session.shiftDragVisitedSlots.add(clicked.index);
		if (screen.getMenu() instanceof InventoryMenu) {
			access.inventorytweaks$clickSlot(clicked, 0, ContainerInput.QUICK_MOVE);
		} else {
			moveWholeStack(screen, clicked, clickedSourceSide, true, null);
		}
		session.recordShiftClick(clicked.index, now, movedCopy, clickedSourceSide);
		return false;
	}

	private static boolean onAllowMouseDrag(
			AbstractContainerScreen<?> screen,
			ScreenSession session,
			net.minecraft.client.input.MouseButtonEvent event
	) {
		Minecraft client = Minecraft.getInstance();
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT
				|| !client.hasShiftDown()
				|| !screen.getMenu().getCarried().isEmpty()) {
			return true;
		}

		ScreenAccess access = (ScreenAccess) screen;
		Slot hovered = access.inventorytweaks$getSlotAt(event.x(), event.y());
		if (hovered == null || !isTransferableSlot(screen.getMenu(), hovered)) {
			return true;
		}

		if (!session.shiftDragActive) {
			// Avoid hijacking a widget scrollbar drag (e.g. Merchant/Loom/Stonecutter/RecipeBook).
			if (screen.isDragging() && screen.getFocused() != null) {
				return true;
			}
			session.startShiftDrag(null);
		}

		boolean slotIsPrimary = isSourcePrimarySide(screen.getMenu(), hovered);
		if (session.shiftDragFromPlayer != null && session.shiftDragFromPlayer != slotIsPrimary) {
			return false;
		}

		if (hovered.hasItem()
				&& isValidSourceSlot(hovered, client.player)
				&& session.shiftDragVisitedSlots.add(hovered.index)) {
			if (session.shiftDragFromPlayer == null) {
				session.shiftDragFromPlayer = slotIsPrimary;
			}
			if (screen.getMenu() instanceof InventoryMenu) {
				access.inventorytweaks$clickSlot(hovered, 0, ContainerInput.QUICK_MOVE);
			} else {
				moveWholeStack(screen, hovered, slotIsPrimary, true, null);
			}
		}
		return false;
	}

	/**
	 * Moves the entire section containing {@code clicked} into the receiving section:
	 * - Main inventory (9..35) -> container (hotbar untouched)
	 * - Container -> main inventory (9..35) (hotbar untouched)
	 * - Explicitly clicking hotbar (0..8) -> container (or main inventory on Survival InventoryScreen)
	 */
	public static boolean transferInventoryOfSlot(AbstractContainerScreen<?> screen, Slot clicked) {
		AbstractContainerMenu menu = screen.getMenu();
		if (!isEligibleScreen(screen) || !menu.getCarried().isEmpty() || !clicked.hasItem() || !isTransferableSlot(menu, clicked)) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client.player;
		if (player == null) {
			return false;
		}

		if (menu instanceof InventoryMenu) {
			boolean fromHotbar = isHotbarSlot(clicked);
			List<Slot> sourceSlots = collectInventorySectionSlots(menu, fromHotbar);
			for (Slot source : sourceSlots) {
				if (!menu.getCarried().isEmpty()) {
					break;
				}
				if (source.hasItem() && isValidSourceSlot(source, player)) {
					moveWholeStack(screen, source, fromHotbar, true, null);
				}
			}
			return true;
		}

		boolean fromPlayer = isPlayerSlot(clicked);
		if (fromPlayer && isHotbarSlot(clicked)) {
			List<Slot> hotbarSlots = collectInventorySectionSlots(menu, true);
			for (Slot source : hotbarSlots) {
				if (!menu.getCarried().isEmpty()) {
					break;
				}
				if (source.hasItem() && isValidSourceSlot(source, player)) {
					moveWholeStack(screen, source, true, false, null);
				}
			}
			return true;
		}

		List<Slot> sourceSlots = collectSideSlots(menu, fromPlayer, false);
		for (Slot source : sourceSlots) {
			if (!menu.getCarried().isEmpty()) {
				break;
			}
			if (source.hasItem() && isValidSourceSlot(source, player)) {
				moveWholeStack(screen, source, fromPlayer, false, null);
			}
		}
		return true;
	}

	private static boolean isTransferAllModifierDown() {
		if (transferAllKey == null || transferAllKey.isUnbound()) {
			return false;
		}
		InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(transferAllKey);
		return bound.getType() == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(bound.getValue());
	}

	private static void transferSingleItems(
			AbstractContainerScreen<?> screen,
			Slot hovered,
			Direction direction,
			int count
	) {
		Minecraft client = Minecraft.getInstance();
		Player player = client.player;
		if (player == null) {
			return;
		}
		boolean hoveredIsPrimary = isSourcePrimarySide(screen.getMenu(), hovered);
		boolean toUpper = direction == Direction.PUSH_TO_CONTAINER;
		boolean sourceIsHovered = (hoveredIsPrimary && toUpper) || (!hoveredIsPrimary && !toUpper);

		ItemStack reference = hovered.getItem().copy();
		for (int step = 0; step < count; step++) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				break;
			}
			Slot source;
			@Nullable Integer preferredTargetId;
			if (sourceIsHovered) {
				source = hovered;
				preferredTargetId = null;
			} else {
				source = findMatchingSourceSlot(screen.getMenu(), toUpper, reference, player);
				preferredTargetId = hovered.index;
			}
			if (source == null || !source.hasItem() || !isValidSourceSlot(source, player)) {
				break;
			}
			if (!moveSingleItem(screen, source, toUpper, true, preferredTargetId)) {
				break;
			}
		}
	}

	private static void transferAllMatching(
			AbstractContainerScreen<?> screen,
			Slot hovered,
			Direction direction
	) {
		if (!hovered.hasItem()) {
			return;
		}
		ItemStack reference = hovered.getItem().copy();
		boolean hoveredIsPrimary = isSourcePrimarySide(screen.getMenu(), hovered);
		boolean toUpper = direction == Direction.PUSH_TO_CONTAINER;
		@Nullable Integer preferredTargetId = ((hoveredIsPrimary && !toUpper) || (!hoveredIsPrimary && toUpper))
				? hovered.index
				: null;
		transferAllMatchingByStack(screen, reference, direction, preferredTargetId);
	}

	private static void transferAllMatchingByStack(
			AbstractContainerScreen<?> screen,
			ItemStack reference,
			Direction direction,
			@Nullable Integer preferredTargetId
	) {
		Minecraft client = Minecraft.getInstance();
		Player player = client.player;
		if (player == null || reference.isEmpty()) {
			return;
		}
		boolean toContainer = direction == Direction.PUSH_TO_CONTAINER;
		List<Slot> sourceSlots = collectSideSlots(screen.getMenu(), toContainer, true);
		for (Slot source : sourceSlots) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				break;
			}
			if (source.hasItem()
					&& isValidSourceSlot(source, player)
					&& ItemStack.isSameItemSameComponents(source.getItem(), reference)) {
				moveWholeStack(screen, source, toContainer, true, preferredTargetId);
			}
		}
	}

	private static boolean moveSingleItem(
			AbstractContainerScreen<?> screen,
			Slot source,
			boolean toContainer,
			boolean includeHotbarInTargets,
			@Nullable Integer preferredTargetId
	) {
		AbstractContainerMenu menu = screen.getMenu();
		if (!menu.getCarried().isEmpty() || !source.hasItem()) {
			return false;
		}

		ItemStack stack = source.getItem();
		List<Slot> targetSlots = collectSideSlots(menu, !toContainer, includeHotbarInTargets);
		List<TargetSlot> snapshots = snapshotTargets(menu, targetSlots, stack);

		boolean canReturn = source.mayPlace(stack);
		SourceSlot sourceSnap = new SourceSlot(
				source.index,
				MATCH_KEY,
				stack.getCount(),
				Math.min(stack.getMaxStackSize(), source.getMaxStackSize(stack)),
				canReturn
		);
		boolean allowQuickMoveFallback = !toContainer && includeHotbarInTargets && source instanceof FurnaceResultSlot;
		SingleMovePlan plan = QuickTransferPlanner.planSingleItemTransfer(
				sourceSnap, snapshots, preferredTargetId, allowQuickMoveFallback
		);
		if (plan == null) {
			return false;
		}

		ScreenAccess access = (ScreenAccess) screen;
		if (plan.useQuickMoveFallback()) {
			access.inventorytweaks$clickSlot(source, 0, ContainerInput.QUICK_MOVE);
			return true;
		}

		Slot target = menu.getSlot(plan.targetId());
		// 1. Pick up source stack onto cursor.
		access.inventorytweaks$clickSlot(source, 0, ContainerInput.PICKUP);
		if (menu.getCarried().isEmpty()) {
			return false;
		}

		// 2. Place 1 item into target (left-click when count == 1 so Bundles never extract instead of placing).
		int targetButton = plan.leftClickTarget() ? 0 : 1;
		access.inventorytweaks$clickSlot(target, targetButton, ContainerInput.PICKUP);

		// 3. Return any remaining items to source slot.
		if (!menu.getCarried().isEmpty() && canReturn) {
			access.inventorytweaks$clickSlot(source, 0, ContainerInput.PICKUP);
		}
		return true;
	}

	private static boolean moveWholeStack(
			AbstractContainerScreen<?> screen,
			Slot source,
			boolean toContainer,
			boolean includeHotbarInTargets,
			@Nullable Integer preferredTargetId
	) {
		AbstractContainerMenu menu = screen.getMenu();
		if (!menu.getCarried().isEmpty() || !source.hasItem()) {
			return false;
		}

		ItemStack stack = source.getItem();
		List<Slot> targetSlots = collectSideSlots(menu, !toContainer, includeHotbarInTargets);
		List<TargetSlot> initialTargets = snapshotTargets(menu, targetSlots, stack);
		int initialTargetId = QuickTransferPlanner.findBestTargetSlot(initialTargets, MATCH_KEY, preferredTargetId);
		if (initialTargetId < 0) {
			return false;
		}

		ScreenAccess access = (ScreenAccess) screen;
		boolean canReturn = source.mayPlace(stack);
		if (!canReturn) {
			int totalCap = QuickTransferPlanner.computeTotalCapacity(initialTargets, MATCH_KEY);
			if (totalCap < stack.getCount()) {
				// Non-returnable output slot (e.g. FurnaceResultSlot) doesn't fully fit in target slots.
				if (!toContainer && includeHotbarInTargets && source instanceof FurnaceResultSlot) {
					access.inventorytweaks$clickSlot(source, 0, ContainerInput.QUICK_MOVE);
					return true;
				}
				return false;
			}
		}

		int originalCount = stack.getCount();
		access.inventorytweaks$clickSlot(source, 0, ContainerInput.PICKUP);
		if (menu.getCarried().isEmpty()) {
			return false;
		}

		int safety = targetSlots.size() + 2;
		while (!menu.getCarried().isEmpty() && safety-- > 0) {
			ItemStack carried = menu.getCarried();
			int beforeCount = carried.getCount();
			List<TargetSlot> currentTargets = snapshotTargets(menu, targetSlots, carried);
			int nextTargetId = QuickTransferPlanner.findBestTargetSlot(currentTargets, MATCH_KEY, preferredTargetId);
			if (nextTargetId < 0) {
				break;
			}
			access.inventorytweaks$clickSlot(menu.getSlot(nextTargetId), 0, ContainerInput.PICKUP);
			if (!menu.getCarried().isEmpty() && menu.getCarried().getCount() >= beforeCount) {
				break;
			}
		}

		boolean movedAny = menu.getCarried().isEmpty() || menu.getCarried().getCount() < originalCount;
		if (!menu.getCarried().isEmpty() && canReturn) {
			access.inventorytweaks$clickSlot(source, 0, ContainerInput.PICKUP);
		}
		return movedAny;
	}

	private static @Nullable Slot findMatchingSourceSlot(
			AbstractContainerMenu menu,
			boolean fromPlayer,
			ItemStack reference,
			Player player
	) {
		List<Slot> candidates = collectSideSlots(menu, fromPlayer, true);
		List<SourceSlot> snapshots = new ArrayList<>();
		for (Slot slot : candidates) {
			if (slot.hasItem()
					&& isValidSourceSlot(slot, player)
					&& ItemStack.isSameItemSameComponents(slot.getItem(), reference)) {
				ItemStack stack = slot.getItem();
				snapshots.add(new SourceSlot(
						slot.index,
						MATCH_KEY,
						stack.getCount(),
						Math.min(stack.getMaxStackSize(), slot.getMaxStackSize(stack)),
						slot.mayPlace(stack)
				));
			}
		}
		int bestId = QuickTransferPlanner.findBestMatchingSourceSlot(snapshots, MATCH_KEY);
		return bestId >= 0 ? menu.getSlot(bestId) : null;
	}

	private static List<TargetSlot> snapshotTargets(
			AbstractContainerMenu menu,
			List<Slot> targetSlots,
			ItemStack movingStack
	) {
		List<TargetSlot> snapshots = new ArrayList<>(targetSlots.size());
		for (Slot slot : targetSlots) {
			boolean accepts = canInsertInto(menu, slot, movingStack);
			ItemStack existing = slot.getItem();
			String key;
			if (existing.isEmpty()) {
				key = null;
			} else if (ItemStack.isSameItemSameComponents(existing, movingStack)) {
				key = MATCH_KEY;
			} else {
				key = OTHER_KEY;
			}
			int maxStack = Math.min(movingStack.getMaxStackSize(), slot.getMaxStackSize(movingStack));
			snapshots.add(new TargetSlot(
					slot.index,
					priorityGroupOf(menu, slot),
					key,
					existing.getCount(),
					maxStack,
					accepts
			));
		}
		return snapshots;
	}

	private static List<Slot> collectSideSlots(AbstractContainerMenu menu, boolean primarySide, boolean includeHotbar) {
		if (menu instanceof InventoryMenu) {
			// On Survival InventoryScreen: primarySide (lower) = hotbar (0..8), upper side = main inventory (9..35).
			return collectInventorySectionSlots(menu, primarySide);
		}
		List<Slot> result = new ArrayList<>();
		for (Slot slot : menu.slots) {
			if (!slot.isActive()) {
				continue;
			}
			boolean slotIsPlayer = isPlayerSlot(slot);
			if (slotIsPlayer != primarySide) {
				continue;
			}
			if (primarySide) {
				int containerSlot = slot.getContainerSlot();
				if (containerSlot < 0 || containerSlot >= Inventory.INVENTORY_SIZE) {
					continue;
				}
				if (!includeHotbar && containerSlot < Inventory.SELECTION_SIZE) {
					continue;
				}
			}
			result.add(slot);
		}
		return result;
	}

	private static List<Slot> collectInventorySectionSlots(AbstractContainerMenu menu, boolean hotbar) {
		List<Slot> result = new ArrayList<>();
		for (Slot slot : menu.slots) {
			if (!slot.isActive() || !(slot.container instanceof Inventory)) {
				continue;
			}
			int cs = slot.getContainerSlot();
			if (hotbar ? (cs >= 0 && cs < Inventory.SELECTION_SIZE) : (cs >= Inventory.SELECTION_SIZE && cs < Inventory.INVENTORY_SIZE)) {
				result.add(slot);
			}
		}
		return result;
	}

	private static boolean isEligibleScreen(AbstractContainerScreen<?> screen) {
		if (screen instanceof CreativeModeInventoryScreen) {
			return false;
		}
		AbstractContainerMenu menu = screen.getMenu();
		if (menu instanceof InventoryMenu) {
			return true;
		}
		if (menu instanceof AbstractCraftingMenu || menu instanceof CrafterMenu) {
			return false;
		}
		boolean hasPlayer = false;
		boolean hasContainer = false;
		for (Slot slot : menu.slots) {
			if (!slot.isActive()) {
				continue;
			}
			if (isPlayerSlot(slot)) {
				hasPlayer = true;
			} else {
				hasContainer = true;
			}
			if (hasPlayer && hasContainer) {
				return true;
			}
		}
		return false;
	}

	private static boolean isTransferableSlot(AbstractContainerMenu menu, Slot slot) {
		if (!slot.isActive()) {
			return false;
		}
		if (menu instanceof InventoryMenu) {
			// On Survival InventoryScreen, transfer only between main inventory (9..35) and hotbar (0..8); skip crafting grid/armor/offhand.
			return slot.container instanceof Inventory
					&& slot.getContainerSlot() >= 0
					&& slot.getContainerSlot() < Inventory.INVENTORY_SIZE;
		}
		if (isPlayerSlot(slot)) {
			int cs = slot.getContainerSlot();
			return cs >= 0 && cs < Inventory.INVENTORY_SIZE;
		}
		return true;
	}

	private static boolean isSourcePrimarySide(AbstractContainerMenu menu, Slot slot) {
		if (menu instanceof InventoryMenu) {
			return isHotbarSlot(slot);
		}
		return isPlayerSlot(slot);
	}

	private static boolean isPlayerSlot(Slot slot) {
		return slot.container instanceof Inventory;
	}

	private static boolean isHotbarSlot(Slot slot) {
		return isPlayerSlot(slot)
				&& slot.getContainerSlot() >= 0
				&& slot.getContainerSlot() < Inventory.SELECTION_SIZE;
	}

	private static boolean isValidSourceSlot(Slot slot, @Nullable Player player) {
		if (!slot.isActive() || !slot.hasItem()) {
			return false;
		}
		if (player != null && !slot.mayPickup(player)) {
			return false;
		}
		return slot.mayPlace(slot.getItem()) || slot instanceof FurnaceResultSlot;
	}

	private static boolean canInsertInto(AbstractContainerMenu menu, Slot slot, ItemStack stack) {
		if (!slot.isActive() || !slot.mayPlace(stack)) {
			return false;
		}
		if (menu instanceof AbstractFurnaceMenu furnace && slot.index == AbstractFurnaceMenu.INGREDIENT_SLOT) {
			return ((AbstractFurnaceMenuAccessor) furnace).inventorytweaks$canSmelt(stack);
		}
		return true;
	}

	private static int priorityGroupOf(AbstractContainerMenu menu, Slot slot) {
		if (menu instanceof AbstractFurnaceMenu) {
			if (slot.index == AbstractFurnaceMenu.FUEL_SLOT) {
				return 0;
			}
			if (slot.index == AbstractFurnaceMenu.INGREDIENT_SLOT) {
				return 1;
			}
			return 2;
		}
		if (menu instanceof BrewingStandMenu) {
			if (slot.index == 4) {
				return 0;
			}
			if (slot.index == 3) {
				return 1;
			}
			return 2;
		}
		if (menu instanceof EnchantmentMenu) {
			if (slot.index == 1) {
				return 0;
			}
			return 1;
		}
		if (menu instanceof AbstractMountInventoryMenu) {
			if (slot.index < 2) {
				return 0;
			}
			return 1;
		}
		return 0;
	}

	private static final class ScreenSession {
		final ScrollWheelHandler scrollWheelHandler = new ScrollWheelHandler();
		boolean shiftDragActive;
		@Nullable Boolean shiftDragFromPlayer;
		final Set<Integer> shiftDragVisitedSlots = new HashSet<>();

		int lastShiftClickSlot = -1;
		long lastShiftClickTimeMs;
		ItemStack lastShiftMovedItem = ItemStack.EMPTY;
		boolean lastShiftFromPlayer;

		void startShiftDrag(@Nullable Boolean fromPlayer) {
			this.shiftDragActive = true;
			this.shiftDragFromPlayer = fromPlayer;
			this.shiftDragVisitedSlots.clear();
		}

		void endShiftDrag() {
			this.shiftDragActive = false;
			this.shiftDragFromPlayer = null;
			this.shiftDragVisitedSlots.clear();
		}

		void recordShiftClick(int slotIndex, long timeMs, ItemStack movedItem, boolean fromPlayer) {
			this.lastShiftClickSlot = slotIndex;
			this.lastShiftClickTimeMs = timeMs;
			this.lastShiftMovedItem = movedItem;
			this.lastShiftFromPlayer = fromPlayer;
		}

		void clearLastShiftClick() {
			this.lastShiftClickSlot = -1;
			this.lastShiftClickTimeMs = 0L;
			this.lastShiftMovedItem = ItemStack.EMPTY;
		}
	}
}
