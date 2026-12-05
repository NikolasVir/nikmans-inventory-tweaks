package dev.nikman.inventorytweaks.container;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class ContainerSearch {
	private static final int MAX_SAFETY_DEPTH = 64;

	private static final Adapter<ItemInstance> ITEM_ADAPTER = new Adapter<>() {
		@Override
		public @Nullable Kind kindOf(ItemInstance item) {
			if (item.is(Items.ENDER_CHEST)) {
				return Kind.ENDER_CHEST;
			}
			Item raw = item.typeHolder().value();
			if (raw instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock) {
				return Kind.SHULKER_BOX;
			}
			if (raw instanceof BundleItem) {
				return Kind.BUNDLE;
			}
			return null;
		}

		@Override
		public Iterable<? extends ItemInstance> childrenOf(ItemInstance item, Kind kind) {
			return switch (kind) {
				case SHULKER_BOX -> {
					ItemContainerContents contents = item.get(DataComponents.CONTAINER);
					yield contents != null ? contents.nonEmptyItems() : List.of();
				}
				case BUNDLE -> {
					BundleContents contents = item.get(DataComponents.BUNDLE_CONTENTS);
					yield contents != null ? contents.items() : List.of();
				}
				case ENDER_CHEST -> List.of();
			};
		}
	};

	private ContainerSearch() {
	}

	public enum Kind {
		BUNDLE,
		SHULKER_BOX,
		ENDER_CHEST;

		public boolean canContain(Kind child) {
			return this == ENDER_CHEST || child != SHULKER_BOX;
		}
	}

	public record Options(int maxDepth, boolean inventory, boolean bundles, boolean shulkerBoxes, boolean enderChest) {
		public static final Options ALL = new Options(0, true, true, true, true);

		public Options {
			if (maxDepth < 0) {
				maxDepth = 0;
			}
		}

		public boolean isEnabled(Kind kind) {
			return switch (kind) {
				case BUNDLE -> this.bundles;
				case SHULKER_BOX -> this.shulkerBoxes;
				case ENDER_CHEST -> this.enderChest;
			};
		}

		public boolean allowsDepth(int depth) {
			return this.maxDepth == 0 || depth <= this.maxDepth;
		}
	}

	public interface Adapter<T> {
		@Nullable Kind kindOf(T item);

		Iterable<? extends T> childrenOf(T item, Kind kind);
	}

	private record QueueEntry<T>(T container, Kind kind, int depth) {
	}

	public static void search(Player player, Options options, Predicate<ItemInstance> visitor) {
		List<ItemStack> inv = player.getInventory().getNonEquipmentItems();
		List<ItemInstance> roots = new ArrayList<>(inv.size() + 1);
		for (ItemStack stack : inv) {
			if (!stack.isEmpty()) {
				roots.add(stack);
			}
		}
		ItemStack offhand = player.getOffhandItem();
		if (!offhand.isEmpty()) {
			roots.add(offhand);
		}

		search(roots, () -> nonEmpty(player.getEnderChestInventory().getItems()), options, ITEM_ADAPTER, visitor);
	}

	public static boolean containsItem(Player player, Item item, Options options) {
		boolean[] found = {false};
		search(player, options, stack -> {
			if (stack.is(item)) {
				found[0] = true;
				return false;
			}
			return true;
		});
		return found[0];
	}

	/**
	 * Breadth-first search over {@code roots} (depth 0) and nested containers.
	 * {@code visitor} returns {@code true} to continue or {@code false} to stop early.
	 */
	public static <T> void search(
			Iterable<? extends T> roots,
			Supplier<? extends Iterable<? extends T>> enderChestSupplier,
			Options options,
			Adapter<T> adapter,
			Predicate<T> visitor
	) {
		Queue<QueueEntry<T>> queue = new ArrayDeque<>();
		Set<T> visited = Collections.newSetFromMap(new IdentityHashMap<>());
		boolean[] enderChestVisited = {false};

		for (T root : roots) {
			if (root == null) {
				continue;
			}
			if (options.inventory() && !visitor.test(root)) {
				return;
			}
			Kind kind = adapter.kindOf(root);
			if (kind != null && options.isEnabled(kind) && options.allowsDepth(1)) {
				enqueueIfUnvisited(queue, visited, enderChestVisited, root, kind, 1);
			}
		}

		while (!queue.isEmpty()) {
			QueueEntry<T> entry = queue.poll();
			Iterable<? extends T> children = entry.kind() == Kind.ENDER_CHEST
					? enderChestSupplier.get()
					: adapter.childrenOf(entry.container(), entry.kind());

			int nextDepth = entry.depth() + 1;
			boolean canDescend = nextDepth <= MAX_SAFETY_DEPTH && options.allowsDepth(nextDepth);

			for (T child : children) {
				if (child == null) {
					continue;
				}
				if (!visitor.test(child)) {
					return;
				}
				if (!canDescend) {
					continue;
				}
				Kind childKind = adapter.kindOf(child);
				if (childKind != null && options.isEnabled(childKind) && entry.kind().canContain(childKind)) {
					enqueueIfUnvisited(queue, visited, enderChestVisited, child, childKind, nextDepth);
				}
			}
		}
	}

	private static <T> void enqueueIfUnvisited(
			Queue<QueueEntry<T>> queue,
			Set<T> visited,
			boolean[] enderChestVisited,
			T item,
			Kind kind,
			int depth
	) {
		if (kind == Kind.ENDER_CHEST) {
			if (!enderChestVisited[0]) {
				enderChestVisited[0] = true;
				queue.add(new QueueEntry<>(item, kind, depth));
			}
		} else if (visited.add(item)) {
			queue.add(new QueueEntry<>(item, kind, depth));
		}
	}

	private static List<ItemInstance> nonEmpty(List<ItemStack> stacks) {
		List<ItemInstance> result = new ArrayList<>(stacks.size());
		for (ItemStack stack : stacks) {
			if (!stack.isEmpty()) {
				result.add(stack);
			}
		}
		return result;
	}
}
