package dev.nikman.inventorytweaks.sort;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class InventorySortPlanner {
	private static final Comparator<SlotEntry> ENTRY_ORDER = Comparator
			.comparing(SlotEntry::sortKey)
			.thenComparing(SlotEntry::itemId)
			.thenComparing(SlotEntry::tieKey)
			.thenComparing(Comparator.comparingInt(SlotEntry::count).reversed())
			.thenComparing(SlotEntry::mergeKey);

	private InventorySortPlanner() {
	}

	public record Click(int slotIndex, int swapHotbar) {
		public static Click left(int slotIndex) {
			return new Click(slotIndex, -1);
		}

		public static Click swap(int slotIndex, int hotbarSlot) {
			return new Click(slotIndex, hotbarSlot);
		}

		public boolean isSwap() {
			return this.swapHotbar >= 0;
		}
	}

	public record SlotEntry(
			String sortKey,
			String itemId,
			String mergeKey,
			String tieKey,
			int count,
			int maxStackSize,
			boolean noDirectSwap
	) {
		public boolean canMergeWith(SlotEntry other) {
			return this.maxStackSize > 1 && this.mergeKey.equals(other.mergeKey);
		}

		public SlotEntry withCount(int newCount) {
			return new SlotEntry(this.sortKey, this.itemId, this.mergeKey, this.tieKey, newCount, this.maxStackSize, this.noDirectSwap);
		}

		public boolean sameStack(SlotEntry other) {
			return this.count == other.count
					&& this.maxStackSize == other.maxStackSize
					&& this.noDirectSwap == other.noDirectSwap
					&& this.mergeKey.equals(other.mergeKey)
					&& this.tieKey.equals(other.tieKey);
		}
	}

	/**
	 * Plans clicks (slot indices in {@code 0..slots.size()-1}) that merge stackable items
	 * and sort non-empty stacks alphabetically (A-Z) with larger stacks first.
	 * Avoids direct left-click swaps involving items with {@code noDirectSwap} (such as Bundles)
	 * by routing through an empty slot or a restoring hotbar swap ({@code scratchHotbarSlot >= 0}).
	 */
	public static List<Click> planClicks(List<@Nullable SlotEntry> initialSlots, int scratchHotbarSlot) {
		int size = initialSlots.size();
		if (size < 2) {
			return List.of();
		}

		SlotEntry[] state = initialSlots.toArray(new SlotEntry[0]);
		List<Click> clicks = new ArrayList<>();

		// Phase 1: Merge all partial stacks of identical stackable items.
		for (int i = 0; i < size; i++) {
			SlotEntry target = state[i];
			if (target == null || target.count() >= target.maxStackSize()) {
				continue;
			}
			for (int j = i + 1; j < size; j++) {
				SlotEntry donor = state[j];
				if (donor == null || donor.count() >= donor.maxStackSize() || !target.canMergeWith(donor)) {
					continue;
				}
				int total = target.count() + donor.count();
				if (total <= target.maxStackSize()) {
					clicks.add(Click.left(j));
					clicks.add(Click.left(i));
					state[i] = target.withCount(total);
					state[j] = null;
					target = state[i];
					if (target.count() >= target.maxStackSize()) {
						break;
					}
				} else {
					int remainder = total - target.maxStackSize();
					clicks.add(Click.left(j));
					clicks.add(Click.left(i));
					clicks.add(Click.left(j));
					state[i] = target.withCount(target.maxStackSize());
					state[j] = donor.withCount(remainder);
					break;
				}
			}
		}

		// Compute sorted target order (A-Z, larger stacks first).
		List<SlotEntry> sorted = new ArrayList<>(size);
		for (SlotEntry entry : state) {
			if (entry != null) {
				sorted.add(entry);
			}
		}
		sorted.sort(ENTRY_ORDER);

		// Phase 2: Move/swap stacks into target indices 0..sorted.size()-1.
		for (int i = 0; i < sorted.size(); i++) {
			SlotEntry wanted = sorted.get(i);
			if (state[i] != null && state[i].sameStack(wanted)) {
				continue;
			}
			int src = findMatchingSlot(state, i + 1, wanted);
			if (src == -1) {
				continue;
			}
			if (state[i] == null) {
				clicks.add(Click.left(src));
				clicks.add(Click.left(i));
				state[i] = state[src];
				state[src] = null;
			} else if (state[i].noDirectSwap() || state[src].noDirectSwap()) {
				int empty = findEmptySlot(state);
				if (empty != -1) {
					// Route through an empty slot so a Bundle is never left-clicked onto another item.
					clicks.add(Click.left(i));
					clicks.add(Click.left(empty));
					clicks.add(Click.left(src));
					clicks.add(Click.left(i));
					clicks.add(Click.left(empty));
					clicks.add(Click.left(src));
					SlotEntry displaced = state[i];
					state[i] = state[src];
					state[src] = displaced;
				} else if (scratchHotbarSlot >= 0) {
					// Container is 100% full: 3-way hotbar SWAP restores hotbar slot immediately without triggering Bundle insert.
					clicks.add(Click.swap(i, scratchHotbarSlot));
					clicks.add(Click.swap(src, scratchHotbarSlot));
					clicks.add(Click.swap(i, scratchHotbarSlot));
					SlotEntry displaced = state[i];
					state[i] = state[src];
					state[src] = displaced;
				}
			} else {
				clicks.add(Click.left(src));
				clicks.add(Click.left(i));
				clicks.add(Click.left(src));
				SlotEntry displaced = state[i];
				state[i] = state[src];
				state[src] = displaced;
			}
		}

		return clicks;
	}

	private static int findMatchingSlot(SlotEntry[] state, int startIndex, SlotEntry wanted) {
		for (int j = startIndex; j < state.length; j++) {
			if (state[j] != null && state[j].sameStack(wanted)) {
				return j;
			}
		}
		return -1;
	}

	private static int findEmptySlot(SlotEntry[] state) {
		for (int j = state.length - 1; j >= 0; j--) {
			if (state[j] == null) {
				return j;
			}
		}
		return -1;
	}

	/**
	 * Simulates vanilla Minecraft click semantics (including throwing on unsafe Bundle left-click swaps).
	 */
	static @Nullable SlotEntry simulateClicks(
			List<@Nullable SlotEntry> slots,
			List<@Nullable SlotEntry> hotbar,
			List<Click> clicks
	) {
		SlotEntry cursor = null;
		for (Click click : clicks) {
			if (click.isSwap()) {
				if (cursor != null) {
					throw new AssertionError("Cannot SWAP while cursor is non-empty");
				}
				SlotEntry fromSlot = slots.get(click.slotIndex());
				SlotEntry fromHotbar = hotbar.get(click.swapHotbar());
				slots.set(click.slotIndex(), fromHotbar);
				hotbar.set(click.swapHotbar(), fromSlot);
				continue;
			}
			int index = click.slotIndex();
			SlotEntry slot = slots.get(index);
			if (cursor == null) {
				if (slot != null) {
					cursor = slot;
					slots.set(index, null);
				}
			} else if (slot == null) {
				slots.set(index, cursor);
				cursor = null;
			} else if (cursor.noDirectSwap() || slot.noDirectSwap()) {
				throw new AssertionError("Unsafe left-click between " + cursor.itemId() + " and " + slot.itemId() + " would insert into Bundle");
			} else if (cursor.canMergeWith(slot) && slot.count() < slot.maxStackSize()) {
				int space = slot.maxStackSize() - slot.count();
				int moved = Math.min(space, cursor.count());
				slots.set(index, slot.withCount(slot.count() + moved));
				int remaining = cursor.count() - moved;
				cursor = remaining > 0 ? cursor.withCount(remaining) : null;
			} else {
				slots.set(index, cursor);
				cursor = slot;
			}
		}
		return cursor;
	}
}
