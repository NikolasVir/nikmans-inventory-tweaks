package dev.nikman.inventorytweaks.container;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.apache.commons.lang3.math.Fraction;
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
			return ContainerSearch.kindOf(item);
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

		@Override
		public List<IndexedItem<ItemInstance>> indexedChildrenOf(ItemInstance item, Kind kind) {
			return switch (kind) {
				case SHULKER_BOX -> {
					ItemContainerContents contents = item.get(DataComponents.CONTAINER);
					yield contents != null ? collectIndexed(contents.itemCopies().toList()) : List.of();
				}
				case BUNDLE -> {
					BundleContents contents = item.get(DataComponents.BUNDLE_CONTENTS);
					yield contents != null ? indexIterable(contents.items()) : List.of();
				}
				case ENDER_CHEST -> List.of();
			};
		}
	};

	public static @Nullable Kind kindOf(ItemInstance item) {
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

	static List<IndexedItem<ItemStack>> indexedStackChildrenOf(ItemInstance item, Kind kind) {
		return switch (kind) {
			case SHULKER_BOX -> {
				ItemContainerContents contents = item.get(DataComponents.CONTAINER);
				yield contents != null ? collectIndexedStacks(contents.itemCopies().toList()) : List.of();
			}
			case BUNDLE -> {
				BundleContents contents = item.get(DataComponents.BUNDLE_CONTENTS);
				yield contents != null ? collectIndexedStacks(contents.itemCopies().toList()) : List.of();
			}
			case ENDER_CHEST -> List.of();
		};
	}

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

		public static final StreamCodec<ByteBuf, Options> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, Options::maxDepth,
				ByteBufCodecs.BOOL, Options::inventory,
				ByteBufCodecs.BOOL, Options::bundles,
				ByteBufCodecs.BOOL, Options::shulkerBoxes,
				ByteBufCodecs.BOOL, Options::enderChest,
				Options::new
		);

		public Options {
			if (maxDepth < 0) {
				maxDepth = 0;
			}
		}

		public Options nestedOnly() {
			return new Options(this.maxDepth, false, this.bundles, this.shulkerBoxes, this.enderChest);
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

	public record IndexedItem<T>(int index, T item) {
	}

	public record Step(Kind parentKind, int index) {
	}

	public record FoundPath(boolean fromEnderChest, int rootSlot, List<Step> steps) {
	}

	public interface Adapter<T> {
		@Nullable Kind kindOf(T item);

		Iterable<? extends T> childrenOf(T item, Kind kind);

		default List<IndexedItem<T>> indexedChildrenOf(T item, Kind kind) {
			List<IndexedItem<T>> result = new ArrayList<>();
			int i = 0;
			for (T child : childrenOf(item, kind)) {
				if (child != null) {
					result.add(new IndexedItem<>(i, child));
				}
				i++;
			}
			return result;
		}
	}

	private record QueueEntry<T>(T container, Kind kind, int depth, boolean fromEnderChest, int rootSlot, List<Step> steps) {
	}

	public static void search(Player player, Options options, Predicate<ItemInstance> visitor) {
		searchPaths(
				collectIndexedRoots(player),
				() -> collectIndexed(player.getEnderChestInventory().getItems()),
				options,
				ITEM_ADAPTER,
				(item, path) -> visitor.test(item)
		);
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

	public static boolean containsItemInStack(ItemStack root, Item item) {
		if (root.isEmpty()) {
			return false;
		}
		boolean[] found = {false};
		search(List.of(root), List::of, Options.ALL, ITEM_ADAPTER, stack -> {
			if (stack.is(item)) {
				found[0] = true;
				return false;
			}
			return true;
		});
		return found[0];
	}

	/**
	 * Searches the player's inventory and nested containers breadth-first and atomically extracts
	 * the first matching stack that passes {@code pathFilter}. If {@code replacement} is non-null
	 * and non-empty, swaps it into the vacated slot/bundle (skipping containers that cannot legally
	 * accept the replacement).
	 */
	public static ItemStack extractFirst(
			Player player,
			Options options,
			Predicate<ItemInstance> matcher,
			Predicate<FoundPath> pathFilter,
			@Nullable ItemStack replacement
	) {
		ItemStack cleanReplacement = replacement != null && !replacement.isEmpty() ? replacement : null;
		List<IndexedItem<ItemInstance>> roots = collectIndexedRoots(player);
		ItemStack[] extracted = {ItemStack.EMPTY};

		searchPaths(
				roots,
				() -> collectIndexed(player.getEnderChestInventory().getItems()),
				options,
				ITEM_ADAPTER,
				(item, path) -> {
					if (!matcher.test(item) || !pathFilter.test(path)) {
						return true;
					}
					ItemStack result = applyExtraction(player, path, cleanReplacement);
					if (!result.isEmpty()) {
						extracted[0] = result;
						return false;
					}
					return true;
				}
		);

		return extracted[0];
	}

	public static <T> void search(
			Iterable<? extends T> roots,
			Supplier<? extends Iterable<? extends T>> enderChestSupplier,
			Options options,
			Adapter<T> adapter,
			Predicate<T> visitor
	) {
		searchPaths(
				indexIterable(roots),
				() -> indexIterable(enderChestSupplier.get()),
				options,
				adapter,
				(item, path) -> visitor.test(item)
		);
	}

	@FunctionalInterface
	public interface PathVisitor<T> {
		boolean visit(T item, FoundPath path);
	}

	public static <T> void searchPaths(
			List<IndexedItem<T>> roots,
			Supplier<List<IndexedItem<T>>> enderChestSupplier,
			Options options,
			Adapter<T> adapter,
			PathVisitor<T> visitor
	) {
		Queue<QueueEntry<T>> queue = new ArrayDeque<>();
		Set<T> visited = Collections.newSetFromMap(new IdentityHashMap<>());
		boolean[] enderChestVisited = {false};

		for (IndexedItem<T> root : roots) {
			T item = root.item();
			if (item == null) {
				continue;
			}
			if (options.inventory() && !visitor.visit(item, new FoundPath(false, root.index(), List.of()))) {
				return;
			}
			Kind kind = adapter.kindOf(item);
			if (kind != null && options.isEnabled(kind) && options.allowsDepth(1)) {
				enqueueIfUnvisited(queue, visited, enderChestVisited, item, kind, 1, false, root.index(), List.of());
			}
		}

		while (!queue.isEmpty()) {
			QueueEntry<T> entry = queue.poll();
			List<IndexedItem<T>> children = entry.kind() == Kind.ENDER_CHEST
					? enderChestSupplier.get()
					: adapter.indexedChildrenOf(entry.container(), entry.kind());

			int nextDepth = entry.depth() + 1;
			boolean canDescend = nextDepth <= MAX_SAFETY_DEPTH && options.allowsDepth(nextDepth);

			for (IndexedItem<T> childEntry : children) {
				T child = childEntry.item();
				if (child == null) {
					continue;
				}

				boolean childFromEnderChest;
				int childRootSlot;
				List<Step> childSteps;
				if (entry.kind() == Kind.ENDER_CHEST) {
					childFromEnderChest = true;
					childRootSlot = childEntry.index();
					childSteps = List.of();
				} else {
					childFromEnderChest = entry.fromEnderChest();
					childRootSlot = entry.rootSlot();
					childSteps = appendStep(entry.steps(), new Step(entry.kind(), childEntry.index()));
				}

				if (!visitor.visit(child, new FoundPath(childFromEnderChest, childRootSlot, childSteps))) {
					return;
				}
				if (!canDescend) {
					continue;
				}
				Kind childKind = adapter.kindOf(child);
				if (childKind != null && options.isEnabled(childKind) && entry.kind().canContain(childKind)) {
					enqueueIfUnvisited(
							queue,
							visited,
							enderChestVisited,
							child,
							childKind,
							nextDepth,
							childFromEnderChest,
							childRootSlot,
							childSteps
					);
				}
			}
		}
	}

	private static ItemStack applyExtraction(Player player, FoundPath path, @Nullable ItemStack replacement) {
		Container rootContainer = path.fromEnderChest() ? player.getEnderChestInventory() : player.getInventory();
		int rootSlot = path.rootSlot();
		ItemStack rootStack = rootContainer.getItem(rootSlot);
		if (rootStack.isEmpty()) {
			return ItemStack.EMPTY;
		}

		if (path.steps().isEmpty()) {
			// Direct slot in player inventory or Ender Chest.
			ItemStack extracted = rootStack.copy();
			rootContainer.setItem(rootSlot, replacement != null ? replacement.copy() : ItemStack.EMPTY);
			return extracted;
		}

		if (rootStack.getCount() != 1) {
			return ItemStack.EMPTY;
		}

		ItemStack rootCopy = rootStack.copy();
		ItemStack extracted = extractFromStack(rootCopy, path.steps(), 0, replacement);
		if (extracted.isEmpty()) {
			return ItemStack.EMPTY;
		}

		rootContainer.setItem(rootSlot, rootCopy);
		return extracted;
	}

	private static ItemStack extractFromStack(ItemStack containerStack, List<Step> steps, int stepIndex, @Nullable ItemStack replacement) {
		Step step = steps.get(stepIndex);
		boolean isLeaf = stepIndex == steps.size() - 1;

		if (step.parentKind() == Kind.SHULKER_BOX) {
			ItemContainerContents contents = containerStack.get(DataComponents.CONTAINER);
			if (contents == null) {
				return ItemStack.EMPTY;
			}
			List<ItemStack> slots = new ArrayList<>(contents.itemCopies().toList());
			if (step.index() < 0 || step.index() >= slots.size()) {
				return ItemStack.EMPTY;
			}
			ItemStack child = slots.get(step.index());
			if (child.isEmpty()) {
				return ItemStack.EMPTY;
			}

			ItemStack extracted;
			if (isLeaf) {
				if (replacement != null && !replacement.getItem().canFitInsideContainerItems()) {
					return ItemStack.EMPTY;
				}
				extracted = child.copy();
				slots.set(step.index(), replacement != null ? replacement.copy() : ItemStack.EMPTY);
			} else {
				if (child.getCount() != 1) {
					return ItemStack.EMPTY;
				}
				ItemStack childCopy = child.copy();
				extracted = extractFromStack(childCopy, steps, stepIndex + 1, replacement);
				if (extracted.isEmpty()) {
					return ItemStack.EMPTY;
				}
				slots.set(step.index(), childCopy);
			}

			containerStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(slots));
			return extracted;
		}

		if (step.parentKind() == Kind.BUNDLE) {
			BundleContents contents = containerStack.get(DataComponents.BUNDLE_CONTENTS);
			if (contents == null) {
				return ItemStack.EMPTY;
			}
			List<ItemStack> items = new ArrayList<>(contents.itemCopies().toList());
			if (step.index() < 0 || step.index() >= items.size()) {
				return ItemStack.EMPTY;
			}
			ItemStack child = items.get(step.index());
			if (child.isEmpty()) {
				return ItemStack.EMPTY;
			}

			ItemStack extracted;
			if (isLeaf) {
				extracted = items.remove(step.index()).copy();
				if (replacement != null) {
					if (!BundleContents.canItemBeInBundle(replacement)) {
						return ItemStack.EMPTY;
					}
					items.add(0, replacement.copy());
				}
			} else {
				if (child.getCount() != 1) {
					return ItemStack.EMPTY;
				}
				ItemStack childCopy = child.copy();
				extracted = extractFromStack(childCopy, steps, stepIndex + 1, replacement);
				if (extracted.isEmpty()) {
					return ItemStack.EMPTY;
				}
				items.set(step.index(), childCopy);
			}

			BundleContents updated = buildBundleContents(items);
			if (updated == null) {
				return ItemStack.EMPTY;
			}
			containerStack.set(DataComponents.BUNDLE_CONTENTS, updated);
			return extracted;
		}

		return ItemStack.EMPTY;
	}

	private static @Nullable BundleContents buildBundleContents(List<ItemStack> items) {
		List<ItemStack> merged = new ArrayList<>(items.size());
		for (ItemStack item : items) {
			if (item.isEmpty()) {
				continue;
			}
			if (!BundleContents.canItemBeInBundle(item)) {
				return null;
			}
			ItemStack remaining = item.copy();
			if (remaining.isStackable()) {
				for (ItemStack existing : merged) {
					if (ItemStack.isSameItemSameComponents(existing, remaining) && existing.getCount() < existing.getMaxStackSize()) {
						int transfer = Math.min(remaining.getCount(), existing.getMaxStackSize() - existing.getCount());
						existing.grow(transfer);
						remaining.shrink(transfer);
						if (remaining.isEmpty()) {
							break;
						}
					}
				}
			}
			if (!remaining.isEmpty()) {
				merged.add(remaining);
			}
		}
		return buildValidatedBundleContents(merged);
	}

	static @Nullable BundleContents buildValidatedBundleContents(List<ItemStack> items) {
		List<ItemStackTemplate> templates = new ArrayList<>(items.size());
		for (ItemStack item : items) {
			if (item.isEmpty()) {
				continue;
			}
			if (!BundleContents.canItemBeInBundle(item)) {
				return null;
			}
			templates.add(ItemStackTemplate.fromNonEmptyStack(item));
		}
		BundleContents contents = templates.isEmpty() ? BundleContents.EMPTY : new BundleContents(templates);
		var weight = contents.weight();
		if (weight.isError() || weight.getOrThrow().compareTo(Fraction.ONE) > 0) {
			return null;
		}
		return contents;
	}

	static List<Step> appendStep(List<Step> existing, Step next) {
		List<Step> copy = new ArrayList<>(existing.size() + 1);
		copy.addAll(existing);
		copy.add(next);
		return copy;
	}

	private static <T> void enqueueIfUnvisited(
			Queue<QueueEntry<T>> queue,
			Set<T> visited,
			boolean[] enderChestVisited,
			T item,
			Kind kind,
			int depth,
			boolean fromEnderChest,
			int rootSlot,
			List<Step> steps
	) {
		if (kind == Kind.ENDER_CHEST) {
			if (!enderChestVisited[0]) {
				enderChestVisited[0] = true;
				queue.add(new QueueEntry<>(item, kind, depth, fromEnderChest, rootSlot, steps));
			}
		} else if (visited.add(item)) {
			queue.add(new QueueEntry<>(item, kind, depth, fromEnderChest, rootSlot, steps));
		}
	}

	private static List<IndexedItem<ItemInstance>> collectIndexedRoots(Player player) {
		List<ItemStack> inv = player.getInventory().getNonEquipmentItems();
		List<IndexedItem<ItemInstance>> roots = new ArrayList<>(inv.size() + 1);
		for (int i = 0; i < inv.size(); i++) {
			ItemStack stack = inv.get(i);
			if (!stack.isEmpty()) {
				roots.add(new IndexedItem<>(i, stack));
			}
		}
		ItemStack offhand = player.getOffhandItem();
		if (!offhand.isEmpty()) {
			roots.add(new IndexedItem<>(Inventory.SLOT_OFFHAND, offhand));
		}
		return roots;
	}

	static List<IndexedItem<ItemStack>> collectIndexedStacks(List<ItemStack> stacks) {
		List<IndexedItem<ItemStack>> result = new ArrayList<>(stacks.size());
		for (int i = 0; i < stacks.size(); i++) {
			ItemStack stack = stacks.get(i);
			if (!stack.isEmpty()) {
				result.add(new IndexedItem<>(i, stack));
			}
		}
		return result;
	}

	private static List<IndexedItem<ItemInstance>> collectIndexed(List<ItemStack> stacks) {
		List<IndexedItem<ItemInstance>> result = new ArrayList<>(stacks.size());
		for (int i = 0; i < stacks.size(); i++) {
			ItemStack stack = stacks.get(i);
			if (!stack.isEmpty()) {
				result.add(new IndexedItem<>(i, stack));
			}
		}
		return result;
	}

	private static <T> List<IndexedItem<T>> indexIterable(Iterable<? extends T> items) {
		List<IndexedItem<T>> result = new ArrayList<>();
		int i = 0;
		for (T item : items) {
			if (item != null) {
				result.add(new IndexedItem<>(i, item));
			}
			i++;
		}
		return result;
	}
}
