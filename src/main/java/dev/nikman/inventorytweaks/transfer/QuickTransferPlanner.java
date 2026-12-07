package dev.nikman.inventorytweaks.transfer;

import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/**
 * Pure, Minecraft-independent target selection and click planning for Quick Item Transfer.
 */
public final class QuickTransferPlanner {
	private QuickTransferPlanner() {
	}

	public enum Direction {
		/** Moves items into the player inventory (default: scroll down). */
		PULL_INTO_PLAYER,
		/** Moves items away from the player inventory into the open container (default: scroll up). */
		PUSH_TO_CONTAINER
	}

	public record SourceSlot(int id, String itemKey, int count, int maxStack, boolean canReturn) {
	}

	public record TargetSlot(
			int id,
			int priorityGroup,
			@Nullable String itemKey,
			int count,
			int maxStack,
			boolean acceptsItem
	) {
		public boolean isEmpty() {
			return this.itemKey == null || this.count <= 0;
		}

		public int remainingCapacityFor(String movingKey) {
			if (!this.acceptsItem || this.maxStack <= 0) {
				return 0;
			}
			if (this.isEmpty()) {
				return this.maxStack;
			}
			if (movingKey.equals(this.itemKey) && this.count < this.maxStack) {
				return this.maxStack - this.count;
			}
			return 0;
		}
	}

	public record SingleMovePlan(
			int targetId,
			boolean leftClickTarget,
			boolean returnRemainderToSource,
			boolean useQuickMoveFallback
	) {
	}

	/**
	 * Maps a non-zero vertical wheel delta to a transfer direction.
	 * In Minecraft, positive wheel delta is scroll up (away from player), negative is scroll down (toward player).
	 */
	public static @Nullable Direction resolveScrollDirection(int wheelDelta, boolean invertScrollDirection) {
		if (wheelDelta == 0) {
			return null;
		}
		boolean scrollUp = wheelDelta > 0;
		boolean pushToContainer = invertScrollDirection ? !scrollUp : scrollUp;
		return pushToContainer ? Direction.PUSH_TO_CONTAINER : Direction.PULL_INTO_PLAYER;
	}

	/**
	 * Finds the best destination slot for {@code itemKey}.
	 * If {@code preferredSlotId} accepts the item and has room, it is chosen first.
	 * Otherwise, priority groups are evaluated in ascending order (e.g. fuel before material);
	 * within each group, existing partial stacks are preferred over empty slots.
	 */
	public static int findBestTargetSlot(
			List<TargetSlot> targets,
			String itemKey,
			@Nullable Integer preferredSlotId
	) {
		if (preferredSlotId != null) {
			for (TargetSlot target : targets) {
				if (target.id() == preferredSlotId && target.remainingCapacityFor(itemKey) > 0) {
					return target.id();
				}
			}
		}

		TreeSet<Integer> groups = new TreeSet<>();
		for (TargetSlot target : targets) {
			if (target.acceptsItem()) {
				groups.add(target.priorityGroup());
			}
		}

		for (int group : groups) {
			// Pass 1: merge into existing partial stack within this priority group.
			for (TargetSlot target : targets) {
				if (target.priorityGroup() == group
						&& !target.isEmpty()
						&& target.remainingCapacityFor(itemKey) > 0) {
					return target.id();
				}
			}
			// Pass 2: place into first empty slot within this priority group.
			for (TargetSlot target : targets) {
				if (target.priorityGroup() == group
						&& target.isEmpty()
						&& target.remainingCapacityFor(itemKey) > 0) {
					return target.id();
				}
			}
		}

		return -1;
	}

	/**
	 * Computes the total number of items of {@code itemKey} that can fit across all accepting target slots.
	 */
	public static int computeTotalCapacity(List<TargetSlot> targets, String itemKey) {
		int total = 0;
		for (TargetSlot target : targets) {
			int cap = target.remainingCapacityFor(itemKey);
			if (cap > 0) {
				total += Math.min(Integer.MAX_VALUE - total, cap);
			}
		}
		return total;
	}

	/**
	 * Plans a single-item transfer from {@code source} into {@code targets}.
	 * Uses left-click on target when moving the last item (safe for Bundles),
	 * right-click on target + left-click return when moving 1 from a stack > 1,
	 * or quick-move fallback for non-returnable output slots with count > 1 (when allowed).
	 */
	public static @Nullable SingleMovePlan planSingleItemTransfer(
			SourceSlot source,
			List<TargetSlot> targets,
			@Nullable Integer preferredTargetId,
			boolean allowQuickMoveFallback
	) {
		if (source.count() <= 0) {
			return null;
		}
		int targetId = findBestTargetSlot(targets, source.itemKey(), preferredTargetId);
		if (targetId < 0) {
			return null;
		}
		if (source.count() == 1) {
			return new SingleMovePlan(targetId, true, false, false);
		}
		if (source.canReturn()) {
			return new SingleMovePlan(targetId, false, true, false);
		}
		if (allowQuickMoveFallback) {
			return new SingleMovePlan(targetId, false, false, true);
		}
		return null;
	}

	/**
	 * Selects the best matching source slot when pulling/pushing 1 item toward a hovered slot on the opposite side.
	 * Prefers the smallest non-empty matching stack first so full stacks are left intact when a partial stack exists.
	 */
	public static int findBestMatchingSourceSlot(List<SourceSlot> sources, String itemKey) {
		return sources.stream()
				.filter(slot -> slot.count() > 0 && itemKey.equals(slot.itemKey()))
				.min(Comparator.comparingInt(SourceSlot::count).thenComparingInt(SourceSlot::id))
				.map(SourceSlot::id)
				.orElse(-1);
	}
}
