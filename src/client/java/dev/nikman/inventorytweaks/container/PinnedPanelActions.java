package dev.nikman.inventorytweaks.container;

import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.ContainerLocator;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.TargetType;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.VirtualPanelSlot;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI.Panel;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner.Click;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner.SlotEntry;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.Direction;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Packet prediction, sorting, and quick item transfer actions operating on pinned container panels.
 */
final class PinnedPanelActions {
	private PinnedPanelActions() {
	}

	static void sendAndPredictClick(
			AbstractContainerScreen<?> screen,
			Player player,
			ContainerLocator locator,
			int panelSlotIndex,
			int buttonNum,
			ContainerInput containerInput
	) {
		ContainerPanelProtocol.applyClick(player, screen.getMenu(), locator, panelSlotIndex, buttonNum, containerInput);
		ClientNetworking.sendPinnedContainerClick(
				screen.getMenu().containerId, locator, panelSlotIndex, buttonNum, containerInput
		);
	}

	static void sendAndPredictQuickCraft(
			AbstractContainerScreen<?> screen,
			Player player,
			ContainerLocator locator,
			int quickCraftType,
			List<Integer> panelSlots
	) {
		ContainerPanelProtocol.applyQuickCraft(player, screen.getMenu(), locator, quickCraftType, panelSlots);
		ClientNetworking.sendPinnedContainerQuickCraft(
				screen.getMenu().containerId, locator, quickCraftType, panelSlots
		);
	}

	static void selectAndPredictBundleItem(
			AbstractContainerScreen<?> screen,
			Player player,
			ContainerLocator locator,
			int panelSlotIndex,
			int selectedItemIndex
	) {
		ContainerPanelProtocol.selectBundleItem(player, screen.getMenu(), locator, panelSlotIndex, selectedItemIndex);
		ClientNetworking.sendPinnedBundleSelect(
				screen.getMenu().containerId, locator, panelSlotIndex, selectedItemIndex
		);
	}

	static boolean sortPinnedPanel(AbstractContainerScreen<?> screen, Player player, Panel panel) {
		if (!screen.getMenu().getCarried().isEmpty()) {
			return false;
		}
		Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), true);
		if (container == null) {
			return false;
		}
		List<VirtualPanelSlot> slots = ContainerPanelProtocol.createPanelSlots(container, panel.locator(), !panel.isEnderChest());
		int scratchHotbar = InventorySorter.findCompatibleHotbarScratch(player, slots.getFirst());
		List<@Nullable SlotEntry> entries = InventorySorter.toSlotEntries(slots);

		for (Click click : InventorySortPlanner.planClicks(entries, scratchHotbar)) {
			if (click.isSwap()) {
				sendAndPredictClick(screen, player, panel.locator(), click.slotIndex(), click.swapHotbar(), ContainerInput.SWAP);
			} else {
				sendAndPredictClick(screen, player, panel.locator(), click.slotIndex(), 0, ContainerInput.PICKUP);
			}
		}
		return true;
	}

	static void transferSingleItems(
			AbstractContainerScreen<?> screen,
			Player player,
			Panel panel,
			int hoveredPanelSlot,
			@Nullable Slot hoveredPlayerSlot,
			ItemStack reference,
			Direction direction,
			int steps
	) {
		for (int step = 0; step < steps && screen.getMenu().getCarried().isEmpty(); step++) {
			Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), true);
			if (container == null) {
				break;
			}
			if (direction == Direction.PULL_INTO_PLAYER) {
				int panelSource = hoveredPanelSlot >= 0 ? hoveredPanelSlot : findSmallestMatchingPanelSlot(container, reference);
				if (panelSource < 0) {
					break;
				}
				ItemStack sourceStack = container.getItem(panelSource);
				if (sourceStack.isEmpty()) {
					break;
				}
				Slot playerTarget = (hoveredPlayerSlot != null && canStackInto(hoveredPlayerSlot, sourceStack))
						? hoveredPlayerSlot
						: findPlayerSlotFor(screen.getMenu(), sourceStack, true);
				if (playerTarget == null) {
					break;
				}
				moveOnePanelToPlayer(screen, player, panel, panelSource, playerTarget, sourceStack.getCount() == 1);
			} else {
				Slot playerSource = hoveredPlayerSlot != null ? hoveredPlayerSlot : findSmallestMatchingPlayerSlot(screen.getMenu(), reference);
				if (playerSource == null || !playerSource.hasItem() || isBackingSlotOf(panel, playerSource)) {
					break;
				}
				ItemStack sourceStack = playerSource.getItem();
				int panelTarget = findPanelSlotFor(container, !panel.isEnderChest(), sourceStack, hoveredPanelSlot);
				if (panelTarget < 0) {
					break;
				}
				moveOnePlayerToPanel(screen, player, panel, playerSource, panelTarget, sourceStack.getCount() == 1);
			}
		}
	}

	static void transferAllMatchingWithPanel(
			AbstractContainerScreen<?> screen,
			Player player,
			Panel panel,
			ItemStack reference,
			Direction direction
	) {
		if (direction == Direction.PULL_INTO_PLAYER) {
			for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT && screen.getMenu().getCarried().isEmpty(); i++) {
				Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), true);
				if (container == null) {
					break;
				}
				ItemStack stack = container.getItem(i);
				if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, reference)) {
					movePanelStackToPlayer(screen, player, panel, i, true);
				}
			}
		} else {
			for (Slot slot : screen.getMenu().slots) {
				if (!screen.getMenu().getCarried().isEmpty()) {
					break;
				}
				if (isEligiblePlayerTarget(slot, true)
						&& slot.hasItem()
						&& !isBackingSlotOf(panel, slot)
						&& ItemStack.isSameItemSameComponents(slot.getItem(), reference)) {
					movePlayerStackToPanel(screen, player, panel, slot);
				}
			}
		}
	}

	static void transferPinnedPanelToMainInventory(AbstractContainerScreen<?> screen, Player player, Panel panel) {
		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT && screen.getMenu().getCarried().isEmpty(); i++) {
			Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), true);
			if (container == null) {
				break;
			}
			if (!container.getItem(i).isEmpty()) {
				movePanelStackToPlayer(screen, player, panel, i, false);
			}
		}
	}

	static void transferPlayerSectionToPinnedPanel(
			AbstractContainerScreen<?> screen,
			Player player,
			Panel panel,
			boolean hotbarOnly
	) {
		for (Slot slot : screen.getMenu().slots) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				break;
			}
			if (slot.isActive() && slot.container instanceof Inventory && slot.hasItem()) {
				int cs = slot.getContainerSlot();
				boolean inSection = hotbarOnly
						? (cs >= 0 && cs < Inventory.SELECTION_SIZE)
						: (cs >= Inventory.SELECTION_SIZE && cs < Inventory.INVENTORY_SIZE);
				if (inSection && !isBackingSlotOf(panel, slot)) {
					movePlayerStackToPanel(screen, player, panel, slot);
				}
			}
		}
	}

	static void movePlayerStackToPanel(AbstractContainerScreen<?> screen, Player player, Panel panel, Slot playerSlot) {
		Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), true);
		if (container == null || !playerSlot.hasItem() || findPanelSlotFor(container, !panel.isEnderChest(), playerSlot.getItem(), -1) < 0) {
			return;
		}
		ScreenAccess access = (ScreenAccess) screen;
		access.inventorytweaks$clickSlot(playerSlot, 0, ContainerInput.PICKUP);
		for (int safety = 30; !screen.getMenu().getCarried().isEmpty() && safety > 0; safety--) {
			int before = screen.getMenu().getCarried().getCount();
			Container fresh = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), true);
			int targetIdx = fresh != null ? findPanelSlotFor(fresh, !panel.isEnderChest(), screen.getMenu().getCarried(), -1) : -1;
			if (targetIdx < 0) {
				break;
			}
			sendAndPredictClick(screen, player, panel.locator(), targetIdx, 0, ContainerInput.PICKUP);
			if (!screen.getMenu().getCarried().isEmpty() && screen.getMenu().getCarried().getCount() >= before) {
				break;
			}
		}
		if (!screen.getMenu().getCarried().isEmpty()) {
			access.inventorytweaks$clickSlot(playerSlot, 0, ContainerInput.PICKUP);
		}
	}

	static boolean isBackingSlotOf(Panel panel, Slot slot) {
		return panel.locator().type() == TargetType.MENU_SHULKER && slot.index == panel.locator().slotIndex();
	}

	static boolean isEligiblePlayerTarget(Slot slot, boolean includeHotbar) {
		if (!slot.isActive() || !(slot.container instanceof Inventory)) {
			return false;
		}
		int cs = slot.getContainerSlot();
		return cs >= (includeHotbar ? 0 : Inventory.SELECTION_SIZE) && cs < Inventory.INVENTORY_SIZE;
	}

	private static void moveOnePanelToPlayer(
			AbstractContainerScreen<?> screen,
			Player player,
			Panel panel,
			int panelSource,
			Slot playerTarget,
			boolean single
	) {
		sendAndPredictClick(screen, player, panel.locator(), panelSource, 0, ContainerInput.PICKUP);
		if (screen.getMenu().getCarried().isEmpty()) {
			return;
		}
		((ScreenAccess) screen).inventorytweaks$clickSlot(playerTarget, single ? 0 : 1, ContainerInput.PICKUP);
		if (!screen.getMenu().getCarried().isEmpty()) {
			sendAndPredictClick(screen, player, panel.locator(), panelSource, 0, ContainerInput.PICKUP);
		}
	}

	private static void moveOnePlayerToPanel(
			AbstractContainerScreen<?> screen,
			Player player,
			Panel panel,
			Slot playerSource,
			int panelTarget,
			boolean single
	) {
		ScreenAccess access = (ScreenAccess) screen;
		access.inventorytweaks$clickSlot(playerSource, 0, ContainerInput.PICKUP);
		if (screen.getMenu().getCarried().isEmpty()) {
			return;
		}
		sendAndPredictClick(screen, player, panel.locator(), panelTarget, single ? 0 : 1, ContainerInput.PICKUP);
		if (!screen.getMenu().getCarried().isEmpty()) {
			access.inventorytweaks$clickSlot(playerSource, 0, ContainerInput.PICKUP);
		}
	}

	private static void movePanelStackToPlayer(
			AbstractContainerScreen<?> screen,
			Player player,
			Panel panel,
			int panelSlotIdx,
			boolean includeHotbar
	) {
		Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), true);
		if (container == null) {
			return;
		}
		ItemStack stack = container.getItem(panelSlotIdx);
		if (stack.isEmpty() || findPlayerSlotFor(screen.getMenu(), stack, includeHotbar) == null) {
			return;
		}
		ScreenAccess access = (ScreenAccess) screen;
		sendAndPredictClick(screen, player, panel.locator(), panelSlotIdx, 0, ContainerInput.PICKUP);
		for (int safety = 40; !screen.getMenu().getCarried().isEmpty() && safety > 0; safety--) {
			int before = screen.getMenu().getCarried().getCount();
			Slot target = findPlayerSlotFor(screen.getMenu(), screen.getMenu().getCarried(), includeHotbar);
			if (target == null) {
				break;
			}
			access.inventorytweaks$clickSlot(target, 0, ContainerInput.PICKUP);
			if (!screen.getMenu().getCarried().isEmpty() && screen.getMenu().getCarried().getCount() >= before) {
				break;
			}
		}
		if (!screen.getMenu().getCarried().isEmpty()) {
			sendAndPredictClick(screen, player, panel.locator(), panelSlotIdx, 0, ContainerInput.PICKUP);
		}
	}

	private static boolean canStackInto(Slot slot, ItemStack moving) {
		return slot.hasItem()
				&& ItemStack.isSameItemSameComponents(slot.getItem(), moving)
				&& slot.getItem().getCount() < Math.min(moving.getMaxStackSize(), slot.getMaxStackSize(moving));
	}

	private static int findSmallestMatchingPanelSlot(Container container, ItemStack reference) {
		int bestIdx = -1;
		int bestCount = Integer.MAX_VALUE;
		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			ItemStack stack = container.getItem(i);
			if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, reference) && stack.getCount() < bestCount) {
				bestIdx = i;
				bestCount = stack.getCount();
			}
		}
		return bestIdx;
	}

	private static @Nullable Slot findPlayerSlotFor(AbstractContainerMenu menu, ItemStack moving, boolean includeHotbar) {
		if (moving.isStackable()) {
			for (Slot slot : menu.slots) {
				if (isEligiblePlayerTarget(slot, includeHotbar) && canStackInto(slot, moving)) {
					return slot;
				}
			}
		}
		for (Slot slot : menu.slots) {
			if (isEligiblePlayerTarget(slot, includeHotbar) && !slot.hasItem() && slot.mayPlace(moving)) {
				return slot;
			}
		}
		return null;
	}

	private static @Nullable Slot findSmallestMatchingPlayerSlot(AbstractContainerMenu menu, ItemStack reference) {
		Slot best = null;
		for (Slot slot : menu.slots) {
			if (isEligiblePlayerTarget(slot, true)
					&& slot.hasItem()
					&& ItemStack.isSameItemSameComponents(slot.getItem(), reference)
					&& (best == null || slot.getItem().getCount() < best.getItem().getCount())) {
				best = slot;
			}
		}
		return best;
	}

	private static int findPanelSlotFor(Container container, boolean isShulker, ItemStack moving, int preferredIdx) {
		if (isShulker && !moving.getItem().canFitInsideContainerItems()) {
			return -1;
		}
		if (preferredIdx >= 0 && preferredIdx < ContainerPanelLayout.SLOT_COUNT) {
			ItemStack pref = container.getItem(preferredIdx);
			if (pref.isEmpty()
					|| (moving.isStackable() && ItemStack.isSameItemSameComponents(pref, moving) && pref.getCount() < moving.getMaxStackSize())) {
				return preferredIdx;
			}
		}
		if (moving.isStackable()) {
			for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
				ItemStack existing = container.getItem(i);
				if (!existing.isEmpty()
						&& ItemStack.isSameItemSameComponents(existing, moving)
						&& existing.getCount() < moving.getMaxStackSize()) {
					return i;
				}
			}
		}
		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			if (container.getItem(i).isEmpty()) {
				return i;
			}
		}
		return -1;
	}
}
