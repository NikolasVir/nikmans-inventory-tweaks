package dev.nikman.inventorytweaks.sort;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.NikmansInventoryTweaks;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner.Click;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner.SlotEntry;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ShulkerBoxSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class InventorySorter {
	public static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(
			Identifier.fromNamespaceAndPath(NikmansInventoryTweaks.MOD_ID, "general")
	);

	private static @Nullable KeyMapping sortKey;

	private InventorySorter() {
	}

	public interface ScreenAccess {
		@Nullable Slot inventorytweaks$getHoveredSlot();

		@Nullable Slot inventorytweaks$getSlotAt(double mouseX, double mouseY);

		void inventorytweaks$clickSlot(Slot slot, int buttonNum, ContainerInput containerInput);

		void inventorytweaks$cancelQuickCraft();
	}

	public static KeyMapping sortKey() {
		if (sortKey == null) {
			throw new IllegalStateException("InventorySorter.register() not called yet");
		}
		return sortKey;
	}

	public static void register() {
		sortKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nikmans-inventory-tweaks.sort",
				InputConstants.Type.MOUSE,
				InputConstants.MOUSE_BUTTON_MIDDLE,
				KEY_CATEGORY
		));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}
			ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> {
				if (screen.isInputCaptured() || sortKey == null || !sortKey.matches(event)) {
					return true;
				}
				return !sortHoveredInventory(containerScreen);
			});
			ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
				if (sortKey == null || !sortKey.matchesMouse(event)) {
					return true;
				}
				return !sortHoveredInventory(containerScreen);
			});
		});
	}

	public static boolean sortHoveredInventory(AbstractContainerScreen<?> screen) {
		if (!screen.getMenu().getCarried().isEmpty()) {
			return false;
		}
		if (screen instanceof CreativeModeInventoryScreen creative && !creative.isInventoryOpen()) {
			return false;
		}

		ScreenAccess access = (ScreenAccess) screen;
		Slot hovered = access.inventorytweaks$getHoveredSlot();
		if (hovered == null) {
			return false;
		}

		List<Slot> sortableSlots = collectSortableSlots(screen, hovered);
		if (sortableSlots.size() < 2) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		if (client.player != null) {
			for (Slot slot : sortableSlots) {
				if (slot.hasItem() && !slot.mayPickup(client.player)) {
					return false;
				}
			}
		}

		int scratchHotbar = findCompatibleHotbarScratch(client.player, sortableSlots.getFirst());
		List<@Nullable SlotEntry> entries = toSlotEntries(sortableSlots);
		List<Click> clicks = InventorySortPlanner.planClicks(entries, scratchHotbar);
		for (Click click : clicks) {
			Slot slot = sortableSlots.get(click.slotIndex());
			if (click.isSwap()) {
				access.inventorytweaks$clickSlot(slot, click.swapHotbar(), ContainerInput.SWAP);
			} else {
				access.inventorytweaks$clickSlot(slot, 0, ContainerInput.PICKUP);
			}
		}
		return true;
	}

	public static int findCompatibleHotbarScratch(@Nullable Player player, Slot sampleSlot) {
		if (player == null) {
			return -1;
		}
		Inventory inventory = player.getInventory();
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
			if (inventory.getItem(i).isEmpty()) {
				return i;
			}
		}
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
			ItemStack stack = inventory.getItem(i);
			if (sampleSlot.mayPlace(stack) && stack.getCount() <= sampleSlot.getMaxStackSize(stack)) {
				return i;
			}
		}
		return -1;
	}

	private static List<Slot> collectSortableSlots(AbstractContainerScreen<?> screen, Slot hovered) {
		Container targetContainer = hovered.container;
		List<Slot> result = new ArrayList<>();

		if (targetContainer instanceof Inventory) {
			int containerSlot = hovered.getContainerSlot();
			if (containerSlot < Inventory.SELECTION_SIZE || containerSlot >= Inventory.INVENTORY_SIZE) {
				return List.of();
			}
			for (Slot slot : screen.getMenu().slots) {
				if (slot.isActive()
						&& slot.container == targetContainer
						&& slot.getContainerSlot() >= Inventory.SELECTION_SIZE
						&& slot.getContainerSlot() < Inventory.INVENTORY_SIZE) {
					result.add(slot);
				}
			}
		} else {
			if (targetContainer instanceof CraftingContainer
					|| targetContainer instanceof ResultContainer
					|| !isStorageSlot(hovered)) {
				return List.of();
			}
			for (Slot slot : screen.getMenu().slots) {
				if (slot.isActive() && slot.container == targetContainer && isStorageSlot(slot)) {
					result.add(slot);
				}
			}
		}

		result.sort(Comparator.comparingInt(Slot::getContainerSlot));
		return result;
	}

	private static boolean isStorageSlot(Slot slot) {
		return slot.getClass() == Slot.class || slot instanceof ShulkerBoxSlot;
	}

	public static List<@Nullable SlotEntry> toSlotEntries(List<? extends Slot> slots) {
		List<ItemStack> mergeRepresentatives = new ArrayList<>();
		List<@Nullable SlotEntry> entries = new ArrayList<>(slots.size());

		for (Slot slot : slots) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				entries.add(null);
				continue;
			}
			int groupId = findOrAddMergeGroup(mergeRepresentatives, stack);
			String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
			String sortKey = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
			String mergeKey = itemId + "#" + groupId;
			String tieKey = String.format(Locale.ROOT, "%06d|%s", stack.getDamageValue(), stack.getComponentsPatch());
			int maxStack = Math.min(stack.getMaxStackSize(), slot.getMaxStackSize(stack));
			boolean noDirectSwap = stack.getItem() instanceof BundleItem;
			entries.add(new SlotEntry(sortKey, itemId, mergeKey, tieKey, stack.getCount(), maxStack, noDirectSwap));
		}

		return entries;
	}

	private static int findOrAddMergeGroup(List<ItemStack> representatives, ItemStack stack) {
		for (int i = 0; i < representatives.size(); i++) {
			if (ItemStack.isSameItemSameComponents(representatives.get(i), stack)) {
				return i;
			}
		}
		representatives.add(stack);
		return representatives.size() - 1;
	}
}
