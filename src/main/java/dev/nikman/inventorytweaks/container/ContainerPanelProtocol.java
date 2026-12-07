package dev.nikman.inventorytweaks.container;

import dev.nikman.inventorytweaks.container.ContainerSearch.Kind;
import dev.nikman.inventorytweaks.container.ContainerSearch.Options;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Prediction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Shared client/server protocol and authoritative virtual-slot actions for pinned In-Inventory
 * Container UI panels (Shulker Boxes and Ender Chests, including nested Ender Chest -> Shulker Box).
 */
public final class ContainerPanelProtocol {
	private ContainerPanelProtocol() {
	}

	public enum TargetType {
		MENU_SHULKER,
		ENDER_CHEST,
		ENDER_CHEST_SHULKER;

		public static final StreamCodec<ByteBuf, TargetType> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(
				ordinal -> ordinal >= 0 && ordinal < values().length ? values()[ordinal] : MENU_SHULKER,
				Enum::ordinal
		);
	}

	public record ContainerLocator(TargetType type, int slotIndex) {
		public static final StreamCodec<ByteBuf, ContainerLocator> STREAM_CODEC = StreamCodec.composite(
				TargetType.STREAM_CODEC, ContainerLocator::type,
				ByteBufCodecs.VAR_INT, ContainerLocator::slotIndex,
				ContainerLocator::new
		);

		public static ContainerLocator menuShulker(int menuSlotIndex) {
			return new ContainerLocator(TargetType.MENU_SHULKER, menuSlotIndex);
		}

		public static ContainerLocator enderChest() {
			return new ContainerLocator(TargetType.ENDER_CHEST, -1);
		}

		public static ContainerLocator enderChestShulker(int enderChestSlotIndex) {
			return new ContainerLocator(TargetType.ENDER_CHEST_SHULKER, enderChestSlotIndex);
		}
	}

	/**
	 * Resolves a {@link ContainerLocator} to a live 27-slot {@link VirtualPanelContainer}, or {@code null}
	 * if the backing container is missing, invalid, or inaccessible.
	 */
	public static @Nullable VirtualPanelContainer resolve(
			Player player,
			AbstractContainerMenu menu,
			ContainerLocator locator,
			boolean requireModifiable
	) {
		return switch (locator.type()) {
			case MENU_SHULKER -> {
				int idx = locator.slotIndex();
				if (idx < 0 || idx >= menu.slots.size()) {
					yield null;
				}
				Slot backingSlot = menu.slots.get(idx);
				if (!backingSlot.isActive() || !backingSlot.hasItem()) {
					yield null;
				}
				if (requireModifiable && !backingSlot.allowModification(player)) {
					yield null;
				}
				ItemStack stack = backingSlot.getItem();
				if (ContainerInsert.containerKindForInsert(stack) != Kind.SHULKER_BOX) {
					yield null;
				}
				yield new ShulkerPanelContainer(stack, () -> {
					backingSlot.setChanged();
					menu.slotsChanged(backingSlot.container);
				});
			}
			case ENDER_CHEST -> {
				if (!hasAccessibleEnderChest(player, menu)) {
					yield null;
				}
				yield new EnderChestPanelContainer(player.getEnderChestInventory());
			}
			case ENDER_CHEST_SHULKER -> {
				int ecIdx = locator.slotIndex();
				PlayerEnderChestContainer ec = player.getEnderChestInventory();
				if (ecIdx < 0 || ecIdx >= ec.getContainerSize() || !hasAccessibleEnderChest(player, menu)) {
					yield null;
				}
				ItemStack stack = ec.getItem(ecIdx);
				if (ContainerInsert.containerKindForInsert(stack) != Kind.SHULKER_BOX) {
					yield null;
				}
				yield new ShulkerPanelContainer(stack, () -> {
					ec.setItem(ecIdx, stack);
					ec.setChanged();
				});
			}
		};
	}

	public static boolean hasAccessibleEnderChest(Player player, AbstractContainerMenu menu) {
		if (ContainerSearch.containsItem(player, Items.ENDER_CHEST, Options.ALL)) {
			return true;
		}
		for (Slot slot : menu.slots) {
			if (!slot.isActive() || !slot.hasItem()) {
				continue;
			}
			ItemStack stack = slot.getItem();
			if (stack.is(Items.ENDER_CHEST)) {
				return true;
			}
			Kind kind = ContainerInsert.containerKindForInsert(stack);
			if (kind == Kind.SHULKER_BOX || kind == Kind.BUNDLE) {
				boolean[] found = {false};
				ContainerSearch.search(
						List.of(stack),
						List::of,
						Options.ALL,
						new ContainerSearch.Adapter<>() {
							@Override
							public @Nullable Kind kindOf(ItemStack item) {
								return ContainerInsert.containerKindForInsert(item);
							}

							@Override
							public Iterable<? extends ItemStack> childrenOf(ItemStack item, Kind k) {
								if (k == Kind.SHULKER_BOX) {
									ItemContainerContents c = item.get(DataComponents.CONTAINER);
									return c != null ? c.itemCopies().toList() : List.of();
								}
								if (k == Kind.BUNDLE) {
									var c = item.get(DataComponents.BUNDLE_CONTENTS);
									return c != null ? c.itemCopies().toList() : List.of();
								}
								return List.of();
							}
						},
						item -> {
							if (item.is(Items.ENDER_CHEST)) {
								found[0] = true;
								return false;
							}
							return true;
						}
				);
				if (found[0]) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Applies a standard container slot interaction to slot {@code panelSlotIndex} (0..26) of the
	 * virtual container identified by {@code locator}. Used identically for client prediction and
	 * server authority.
	 */
	public static boolean applyClick(
			Player player,
			AbstractContainerMenu menu,
			ContainerLocator locator,
			int panelSlotIndex,
			int buttonNum,
			ContainerInput containerInput
	) {
		if (panelSlotIndex < 0 || panelSlotIndex >= ContainerPanelLayout.SLOT_COUNT) {
			return false;
		}
		VirtualPanelContainer container = resolve(player, menu, locator, true);
		if (container == null) {
			return false;
		}

		boolean isShulker = locator.type() != TargetType.ENDER_CHEST;
		List<VirtualPanelSlot> panelSlots = createPanelSlots(container, locator, isShulker);
		VirtualPanelSlot slot = panelSlots.get(panelSlotIndex);

		switch (containerInput) {
			case PICKUP -> handlePickup(player, menu, slot, buttonNum);
			case QUICK_MOVE -> handleQuickMove(player, slot);
			case SWAP -> handleSwap(player, slot, buttonNum);
			case THROW -> handleThrow(player, slot, buttonNum);
			case CLONE -> handleClone(player, menu, slot);
			case PICKUP_ALL -> handlePickupAll(player, menu, panelSlots, slot);
			default -> {
				return false;
			}
		}

		container.flush();
		return true;
	}

	/**
	 * Applies a drag-split (QUICK_CRAFT) distribution across a list of panel slot indices.
	 */
	public static boolean applyQuickCraft(
			Player player,
			AbstractContainerMenu menu,
			ContainerLocator locator,
			int quickCraftType,
			List<Integer> slotIndices
	) {
		if (slotIndices.isEmpty() || quickCraftType < 0 || quickCraftType > 2) {
			return false;
		}
		if (quickCraftType == 2 && !player.hasInfiniteMaterials()) {
			return false;
		}
		VirtualPanelContainer container = resolve(player, menu, locator, true);
		if (container == null) {
			return false;
		}

		ItemStack carried = menu.getCarried();
		if (carried.isEmpty()) {
			return false;
		}

		boolean isShulker = locator.type() != TargetType.ENDER_CHEST;
		List<VirtualPanelSlot> panelSlots = createPanelSlots(container, locator, isShulker);

		List<VirtualPanelSlot> validSlots = new ArrayList<>();
		for (int idx : slotIndices) {
			if (idx < 0 || idx >= panelSlots.size()) {
				continue;
			}
			VirtualPanelSlot slot = panelSlots.get(idx);
			if (!validSlots.contains(slot)
					&& AbstractContainerMenu.canItemQuickReplace(slot, carried, true)
					&& slot.mayPlace(carried)) {
				validSlots.add(slot);
			}
		}
		if (validSlots.isEmpty()) {
			return false;
		}

		if (validSlots.size() == 1) {
			handlePickup(player, menu, validSlots.getFirst(), quickCraftType == 1 ? 1 : 0);
			container.flush();
			return true;
		}

		if (quickCraftType != 2 && carried.getCount() < validSlots.size()) {
			return false;
		}

		ItemStack source = carried.copy();
		int remaining = carried.getCount();
		int perSlot = AbstractContainerMenu.getQuickCraftPlaceCount(validSlots.size(), quickCraftType, source);
		for (VirtualPanelSlot slot : validSlots) {
			int carry = slot.hasItem() ? slot.getItem().getCount() : 0;
			int maxSize = Math.min(source.getMaxStackSize(), slot.getMaxStackSize(source));
			int newCount = Math.min(perSlot + carry, maxSize);
			remaining -= newCount - carry;
			slot.setByPlayer(source.copyWithCount(newCount));
		}
		source.setCount(remaining);
		menu.setCarried(source.isEmpty() ? ItemStack.EMPTY : source);
		container.flush();
		return true;
	}

	/**
	 * Updates the selected item index of a Bundle sitting inside a pinned container panel.
	 */
	public static boolean selectBundleItem(
			Player player,
			AbstractContainerMenu menu,
			ContainerLocator locator,
			int panelSlotIndex,
			int selectedItemIndex
	) {
		if (panelSlotIndex < 0 || panelSlotIndex >= ContainerPanelLayout.SLOT_COUNT) {
			return false;
		}
		VirtualPanelContainer container = resolve(player, menu, locator, true);
		if (container == null) {
			return false;
		}
		ItemStack bundle = container.getItem(panelSlotIndex);
		if (bundle.isEmpty() || !(bundle.getItem() instanceof BundleItem)) {
			return false;
		}
		int shown = BundleItem.getNumberOfItemsToShow(bundle);
		if (selectedItemIndex >= shown || selectedItemIndex < -1) {
			return false;
		}
		BundleItem.toggleSelectedItem(bundle, selectedItemIndex);
		container.setItem(panelSlotIndex, bundle);
		container.flush();
		return true;
	}

	public static List<VirtualPanelSlot> createPanelSlots(
			VirtualPanelContainer container,
			ContainerLocator locator,
			boolean isShulker
	) {
		List<VirtualPanelSlot> slots = new ArrayList<>(ContainerPanelLayout.SLOT_COUNT);
		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			int x = ContainerPanelLayout.SLOT_ORIGIN_X + (i % ContainerPanelLayout.COLS) * ContainerPanelLayout.SLOT_SPACING;
			int y = ContainerPanelLayout.SLOT_ORIGIN_Y + (i / ContainerPanelLayout.COLS) * ContainerPanelLayout.SLOT_SPACING;
			slots.add(new VirtualPanelSlot(container, locator, i, x, y, isShulker));
		}
		return slots;
	}

	private static void handlePickup(Player player, AbstractContainerMenu menu, VirtualPanelSlot slot, int buttonNum) {
		if (buttonNum != 0 && buttonNum != 1) {
			return;
		}
		ClickAction clickAction = buttonNum == 0 ? ClickAction.PRIMARY : ClickAction.SECONDARY;
		ItemStack clicked = slot.getItem();
		ItemStack carried = menu.getCarried();
		SlotAccess carriedAccess = carriedAccess(menu);

		// Feature #6 quick container insert (right-click when both non-empty) + vanilla item click overrides (e.g. Bundle).
		if (clickAction == ClickAction.SECONDARY && !clicked.isEmpty() && !carried.isEmpty()) {
			if (ContainerInsert.tryRightClickInsert(player, slot, clicked, carried, carriedAccess, menu)) {
				slot.setChanged();
				return;
			}
		}
		FeatureFlagSet enabled = player.level().enabledFeatures();
		if (carried.isItemEnabled(enabled) && carried.overrideStackedOnOther(slot, clickAction, player)) {
			slot.setChanged();
			return;
		}
		if (clicked.isItemEnabled(enabled) && clicked.overrideOtherStackedOnMe(carried, slot, clickAction, player, carriedAccess)) {
			slot.setChanged();
			return;
		}

		if (clicked.isEmpty()) {
			if (!carried.isEmpty()) {
				int amount = clickAction == ClickAction.PRIMARY ? carried.getCount() : 1;
				menu.setCarried(slot.safeInsert(carried, amount));
			}
		} else if (slot.mayPickup(player)) {
			if (carried.isEmpty()) {
				int amount = clickAction == ClickAction.PRIMARY ? clicked.getCount() : (clicked.getCount() + 1) / 2;
				Optional<ItemStack> taken = slot.tryRemove(amount, Integer.MAX_VALUE, player);
				taken.ifPresent(items -> {
					menu.setCarried(items);
					slot.onTake(player, items);
				});
			} else if (slot.mayPlace(carried)) {
				if (ItemStack.isSameItemSameComponents(clicked, carried)) {
					int amount = clickAction == ClickAction.PRIMARY ? carried.getCount() : 1;
					menu.setCarried(slot.safeInsert(carried, amount));
				} else if (carried.getCount() <= slot.getMaxStackSize(carried)) {
					menu.setCarried(clicked);
					slot.setByPlayer(carried);
				}
			} else if (ItemStack.isSameItemSameComponents(clicked, carried)) {
				Optional<ItemStack> taken = slot.tryRemove(clicked.getCount(), carried.getMaxStackSize() - carried.getCount(), player);
				taken.ifPresent(items -> {
					carried.grow(items.getCount());
					slot.onTake(player, items);
				});
			}
		}
		slot.setChanged();
	}

	private static void handleQuickMove(Player player, VirtualPanelSlot slot) {
		if (!slot.hasItem() || !slot.mayPickup(player)) {
			return;
		}
		ItemStack stack = slot.getItem();
		Inventory inv = player.getInventory();
		int originalCount = stack.getCount();

		// Pass 1: merge into existing matching partial stacks in player inventory (hotbar 8..0, then main 35..9, matching vanilla ChestMenu).
		if (stack.isStackable()) {
			for (int i = Inventory.INVENTORY_SIZE - 1; i >= 0 && !stack.isEmpty(); i--) {
				ItemStack existing = inv.getItem(i);
				if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, stack)) {
					int room = existing.getMaxStackSize() - existing.getCount();
					if (room > 0) {
						int take = Math.min(room, stack.getCount());
						existing.grow(take);
						stack.shrink(take);
					}
				}
			}
		}

		// Pass 2: place into empty slots (hotbar 8..0, then main 35..9, matching vanilla reverse moveItemStackTo).
		for (int i = Inventory.SELECTION_SIZE - 1; i >= 0 && !stack.isEmpty(); i--) {
			if (inv.getItem(i).isEmpty()) {
				inv.setItem(i, stack.copy());
				stack.setCount(0);
			}
		}
		for (int i = Inventory.INVENTORY_SIZE - 1; i >= Inventory.SELECTION_SIZE && !stack.isEmpty(); i--) {
			if (inv.getItem(i).isEmpty()) {
				inv.setItem(i, stack.copy());
				stack.setCount(0);
			}
		}

		if (stack.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else if (stack.getCount() != originalCount) {
			slot.setChanged();
		}
	}

	private static void handleSwap(Player player, VirtualPanelSlot slot, int buttonNum) {
		if (!((buttonNum >= 0 && buttonNum < Inventory.SELECTION_SIZE) || buttonNum == Inventory.SLOT_OFFHAND)) {
			return;
		}
		Inventory inv = player.getInventory();
		ItemStack source = inv.getItem(buttonNum);
		ItemStack target = slot.getItem();
		if (source.isEmpty() && target.isEmpty()) {
			return;
		}
		if (source.isEmpty()) {
			if (slot.mayPickup(player)) {
				inv.setItem(buttonNum, target);
				slot.setByPlayer(ItemStack.EMPTY);
				slot.onTake(player, target);
			}
		} else if (target.isEmpty()) {
			if (slot.mayPlace(source)) {
				int max = slot.getMaxStackSize(source);
				if (source.getCount() > max) {
					slot.setByPlayer(source.split(max));
				} else {
					inv.setItem(buttonNum, ItemStack.EMPTY);
					slot.setByPlayer(source);
				}
			}
		} else if (slot.mayPickup(player) && slot.mayPlace(source)) {
			int max = slot.getMaxStackSize(source);
			if (source.getCount() > max) {
				slot.setByPlayer(source.split(max));
				slot.onTake(player, target);
				if (!inv.add(target)) {
					player.drop(target, true, Prediction.PREDICTED);
				}
			} else {
				inv.setItem(buttonNum, target);
				slot.setByPlayer(source);
				slot.onTake(player, target);
			}
		}
	}

	private static void handleThrow(Player player, VirtualPanelSlot slot, int buttonNum) {
		if (!slot.hasItem() || !slot.mayPickup(player)) {
			return;
		}
		int amount = buttonNum == 0 ? 1 : slot.getItem().getCount();
		ItemStack dropped = slot.safeTake(amount, amount, player);
		if (!dropped.isEmpty()) {
			player.drop(dropped, true, Prediction.PREDICTED);
		}
	}

	private static void handleClone(Player player, AbstractContainerMenu menu, VirtualPanelSlot slot) {
		if (player.hasInfiniteMaterials() && menu.getCarried().isEmpty() && slot.hasItem()) {
			menu.setCarried(slot.safeClone(player));
		}
	}

	private static void handlePickupAll(
			Player player,
			AbstractContainerMenu menu,
			List<VirtualPanelSlot> panelSlots,
			VirtualPanelSlot clickedSlot
	) {
		ItemStack carried = menu.getCarried();
		if (carried.isEmpty() || !carried.isStackable()) {
			return;
		}
		for (int pass = 0; pass < 2 && carried.getCount() < carried.getMaxStackSize(); pass++) {
			for (VirtualPanelSlot target : panelSlots) {
				if (carried.getCount() >= carried.getMaxStackSize()) {
					break;
				}
				if (target.hasItem()
						&& AbstractContainerMenu.canItemQuickReplace(target, carried, true)
						&& target.mayPickup(player)) {
					ItemStack item = target.getItem();
					if (pass != 0 || item.getCount() != item.getMaxStackSize()) {
						ItemStack taken = target.safeTake(item.getCount(), carried.getMaxStackSize() - carried.getCount(), player);
						carried.grow(taken.getCount());
					}
				}
			}
		}
		clickedSlot.setChanged();
	}

	private static SlotAccess carriedAccess(AbstractContainerMenu menu) {
		return new SlotAccess() {
			@Override
			public ItemStack get() {
				return menu.getCarried();
			}

			@Override
			public boolean set(ItemStack itemStack) {
				menu.setCarried(itemStack);
				return true;
			}
		};
	}

	public static final class VirtualPanelSlot extends Slot {
		private final ContainerLocator locator;
		private final int panelSlotIndex;
		private final boolean isShulker;

		public VirtualPanelSlot(
				VirtualPanelContainer container,
				ContainerLocator locator,
				int panelSlotIndex,
				int x,
				int y,
				boolean isShulker
		) {
			super(container, panelSlotIndex, x, y);
			this.locator = locator;
			this.panelSlotIndex = panelSlotIndex;
			this.isShulker = isShulker;
		}

		public ContainerLocator locator() {
			return this.locator;
		}

		public int panelSlotIndex() {
			return this.panelSlotIndex;
		}

		@Override
		public boolean mayPlace(ItemStack itemStack) {
			return !this.isShulker || itemStack.getItem().canFitInsideContainerItems();
		}
	}

	public interface VirtualPanelContainer extends Container {
		void flush();
	}

	private static final class EnderChestPanelContainer implements VirtualPanelContainer {
		private final PlayerEnderChestContainer delegate;

		EnderChestPanelContainer(PlayerEnderChestContainer delegate) {
			this.delegate = delegate;
		}

		@Override
		public void flush() {
			this.delegate.setChanged();
		}

		@Override
		public int getContainerSize() {
			return this.delegate.getContainerSize();
		}

		@Override
		public boolean isEmpty() {
			return this.delegate.isEmpty();
		}

		@Override
		public ItemStack getItem(int slot) {
			return this.delegate.getItem(slot);
		}

		@Override
		public ItemStack removeItem(int slot, int count) {
			return this.delegate.removeItem(slot, count);
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			return this.delegate.removeItemNoUpdate(slot);
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
			this.delegate.setItem(slot, stack);
		}

		@Override
		public void setChanged() {
			this.delegate.setChanged();
		}

		@Override
		public boolean stillValid(Player player) {
			return true;
		}

		@Override
		public void clearContent() {
			this.delegate.clearContent();
		}
	}

	private static final class ShulkerPanelContainer implements VirtualPanelContainer {
		private final ItemStack backingStack;
		private final Runnable onFlush;
		private final List<ItemStack> items;

		ShulkerPanelContainer(ItemStack backingStack, Runnable onFlush) {
			this.backingStack = backingStack;
			this.onFlush = onFlush;
			this.items = new ArrayList<>(ShulkerBoxBlockEntity.CONTAINER_SIZE);
			ItemContainerContents contents = backingStack.get(DataComponents.CONTAINER);
			if (contents != null) {
				this.items.addAll(contents.itemCopies().toList());
			}
			while (this.items.size() < ShulkerBoxBlockEntity.CONTAINER_SIZE) {
				this.items.add(ItemStack.EMPTY);
			}
		}

		@Override
		public void flush() {
			this.backingStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(this.items));
			this.onFlush.run();
		}

		@Override
		public int getContainerSize() {
			return this.items.size();
		}

		@Override
		public boolean isEmpty() {
			for (ItemStack item : this.items) {
				if (!item.isEmpty()) {
					return false;
				}
			}
			return true;
		}

		@Override
		public ItemStack getItem(int slot) {
			return slot >= 0 && slot < this.items.size() ? this.items.get(slot) : ItemStack.EMPTY;
		}

		@Override
		public ItemStack removeItem(int slot, int count) {
			if (slot < 0 || slot >= this.items.size() || count <= 0) {
				return ItemStack.EMPTY;
			}
			ItemStack existing = this.items.get(slot);
			if (existing.isEmpty()) {
				return ItemStack.EMPTY;
			}
			ItemStack taken = existing.split(count);
			if (existing.isEmpty()) {
				this.items.set(slot, ItemStack.EMPTY);
			}
			this.setChanged();
			return taken;
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			if (slot < 0 || slot >= this.items.size()) {
				return ItemStack.EMPTY;
			}
			ItemStack existing = this.items.get(slot);
			this.items.set(slot, ItemStack.EMPTY);
			return existing;
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
			if (slot < 0 || slot >= this.items.size()) {
				return;
			}
			this.items.set(slot, stack);
			this.setChanged();
		}

		@Override
		public void setChanged() {
			this.backingStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(this.items));
		}

		@Override
		public boolean stillValid(Player player) {
			return true;
		}

		@Override
		public void clearContent() {
			for (int i = 0; i < this.items.size(); i++) {
				this.items.set(i, ItemStack.EMPTY);
			}
			this.setChanged();
		}
	}
}
