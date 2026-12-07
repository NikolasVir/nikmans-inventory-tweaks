package dev.nikman.inventorytweaks.container;

import dev.nikman.inventorytweaks.container.ContainerSearch.IndexedItem;
import dev.nikman.inventorytweaks.container.ContainerSearch.Kind;
import dev.nikman.inventorytweaks.container.ContainerSearch.Step;
import dev.nikman.inventorytweaks.network.ModNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.apache.commons.lang3.math.Fraction;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Recursive inspection (Green/White/Red indicators) and upward-bubbling quick-insertion
 * for Ender Chests, Shulker Boxes, and Bundles.
 */
public final class ContainerInsert {
	private static final int MAX_SAFETY_DEPTH = 64;
	private static final Fraction BUNDLE_IN_BUNDLE_WEIGHT = Fraction.getFraction(1, 16);
	private static final Fraction BEEHIVE_WEIGHT = Fraction.ONE;

	@FunctionalInterface
	public interface ClientClickGuard {
		boolean canQuickInsert(Player player, @Nullable Kind clickedKind, @Nullable Kind carriedKind);
	}

	private static ClientClickGuard clientClickGuard = (player, clickedKind, carriedKind) -> true;

	private ContainerInsert() {
	}

	public static void setClientClickGuard(ClientClickGuard guard) {
		clientClickGuard = guard;
	}

	public enum Indicator {
		GREEN,
		WHITE,
		RED
	}

	public record NodePath(
			Kind kind,
			boolean fromEnderChest,
			int enderChestSlot,
			List<Step> steps
	) {
	}

	public record Plan(Indicator indicator, List<NodePath> insertChain) {
	}

	public interface Adapter<T> {
		@Nullable Kind kindOf(T item);

		boolean directlyContainsMatch(T container, Kind kind, T itemToAdd);

		int directCapacity(T container, Kind kind, T itemToAdd, @Nullable Fraction maxBundleWeightDelta);

		@Nullable Fraction remainingBundleWeight(T container, Kind kind);

		List<IndexedItem<T>> indexedChildrenOf(T container, Kind kind);
	}

	private record QueueNode<T>(
			T container,
			Kind kind,
			int depth,
			boolean fromEnderChest,
			int enderChestSlot,
			List<Step> steps,
			@Nullable QueueNode<T> parent,
			@Nullable Fraction maxBundleWeightDelta
	) {
		NodePath toNodePath() {
			return new NodePath(this.kind, this.fromEnderChest, this.enderChestSlot, this.steps);
		}
	}

	public static @Nullable Kind containerKindForInsert(ItemStack stack) {
		if (stack.isEmpty()) {
			return null;
		}
		Kind kind = ContainerSearch.kindOf(stack);
		if (kind == null || (kind != Kind.ENDER_CHEST && stack.getCount() != 1)) {
			return null;
		}
		return kind;
	}

	public static boolean isSameEnderChestPair(ItemStack a, ItemStack b) {
		return a.is(Items.ENDER_CHEST) && b.is(Items.ENDER_CHEST) && ItemStack.isSameItemSameComponents(a, b);
	}

	public static boolean canContainerTypeAccept(Kind kind, ItemStack itemToAdd) {
		if (itemToAdd.isEmpty()) {
			return false;
		}
		return switch (kind) {
			case ENDER_CHEST -> true;
			case SHULKER_BOX -> itemToAdd.getItem().canFitInsideContainerItems();
			case BUNDLE -> BundleContents.canItemBeInBundle(itemToAdd);
		};
	}

	/**
	 * Evaluates a root container recursively using BFS to determine the indicator color and
	 * upward-bubbling insertion chain from the matched container up to the root.
	 */
	public static <T> Plan evaluate(
			T root,
			Supplier<List<IndexedItem<T>>> enderChestChildren,
			T itemToAdd,
			Adapter<T> adapter
	) {
		Kind rootKind = adapter.kindOf(root);
		if (rootKind == null) {
			return new Plan(Indicator.RED, List.of());
		}

		Queue<QueueNode<T>> queue = new ArrayDeque<>();
		Set<T> visited = Collections.newSetFromMap(new IdentityHashMap<>());
		boolean[] enderChestVisited = {false};

		Fraction rootWeightDelta = rootKind == Kind.BUNDLE
				? adapter.remainingBundleWeight(root, rootKind)
				: null;
		QueueNode<T> rootNode = new QueueNode<>(root, rootKind, 0, false, -1, List.of(), null, rootWeightDelta);
		if (rootKind == Kind.ENDER_CHEST) {
			enderChestVisited[0] = true;
		} else {
			visited.add(root);
		}
		queue.add(rootNode);

		QueueNode<T> firstBubbleMatch = null;

		while (!queue.isEmpty()) {
			QueueNode<T> current = queue.poll();

			if (adapter.directlyContainsMatch(current.container(), current.kind(), itemToAdd)) {
				int directCap = adapter.directCapacity(
						current.container(), current.kind(), itemToAdd, current.maxBundleWeightDelta()
				);
				if (directCap > 0) {
					return new Plan(Indicator.GREEN, buildChainUpToRoot(current));
				}
				if (firstBubbleMatch == null && hasAncestorCapacity(current.parent(), itemToAdd, adapter)) {
					firstBubbleMatch = current;
				}
			}

			int nextDepth = current.depth() + 1;
			if (nextDepth > MAX_SAFETY_DEPTH) {
				continue;
			}

			List<IndexedItem<T>> children = current.kind() == Kind.ENDER_CHEST
					? enderChestChildren.get()
					: adapter.indexedChildrenOf(current.container(), current.kind());

			for (IndexedItem<T> childEntry : children) {
				T child = childEntry.item();
				if (child == null) {
					continue;
				}
				Kind childKind = adapter.kindOf(child);
				if (childKind == null || !current.kind().canContain(childKind)) {
					continue;
				}
				if (childKind == Kind.ENDER_CHEST) {
					if (enderChestVisited[0]) {
						continue;
					}
					enderChestVisited[0] = true;
				} else if (!visited.add(child)) {
					continue;
				}

				boolean childFromEnderChest;
				int childEnderChestSlot;
				List<Step> childSteps;
				if (current.kind() == Kind.ENDER_CHEST) {
					childFromEnderChest = true;
					childEnderChestSlot = childEntry.index();
					childSteps = List.of();
				} else {
					childFromEnderChest = current.fromEnderChest();
					childEnderChestSlot = current.enderChestSlot();
					childSteps = ContainerSearch.appendStep(current.steps(), new Step(current.kind(), childEntry.index()));
				}

				Fraction childWeightDelta = null;
				if (childKind == Kind.BUNDLE) {
					Fraction ownRemaining = adapter.remainingBundleWeight(child, childKind);
					childWeightDelta = minFraction(current.maxBundleWeightDelta(), ownRemaining);
				}

				queue.add(new QueueNode<>(
						child,
						childKind,
						nextDepth,
						childFromEnderChest,
						childEnderChestSlot,
						childSteps,
						current,
						childWeightDelta
				));
			}
		}

		if (firstBubbleMatch != null) {
			return new Plan(Indicator.GREEN, buildChainUpToRoot(firstBubbleMatch));
		}

		int rootDirectCap = adapter.directCapacity(root, rootKind, itemToAdd, rootWeightDelta);
		if (rootDirectCap > 0) {
			return new Plan(Indicator.WHITE, List.of(rootNode.toNodePath()));
		}

		return new Plan(Indicator.RED, List.of());
	}

	public static Indicator evaluateIndicator(Player player, ItemStack containerStack, ItemStack heldItem) {
		Kind rootKind = containerKindForInsert(containerStack);
		if (heldItem.isEmpty() || rootKind == null || !canContainerTypeAccept(rootKind, heldItem)) {
			return Indicator.RED;
		}
		Plan plan = evaluate(
				containerStack,
				() -> ContainerSearch.collectIndexedStacks(player.getEnderChestInventory().getItems()),
				heldItem,
				new PlayerItemAdapter(player)
		);
		return plan.indicator();
	}

	/**
	 * Attempts bidirectional right-click quick-insert between {@code clicked} and {@code carried}.
	 * Returns {@code true} if the click was handled (either inserted or failed with fail sound).
	 */
	public static boolean tryRightClickInsert(
			Player player,
			Slot slot,
			ItemStack clicked,
			ItemStack carried,
			SlotAccess carriedAccess,
			AbstractContainerMenu menu
	) {
		if (clicked.isEmpty() || carried.isEmpty()) {
			return false;
		}
		Kind clickedKind = containerKindForInsert(clicked);
		Kind carriedKind = containerKindForInsert(carried);
		if (clickedKind == null && carriedKind == null) {
			return false;
		}
		// Allow normal vanilla stacking when clicking an Ender Chest onto another Ender Chest.
		if (isSameEnderChestPair(clicked, carried)) {
			return false;
		}
		if (player.level().isClientSide() && !clientClickGuard.canQuickInsert(player, clickedKind, carriedKind)) {
			return false;
		}
		if (!slot.allowModification(player)) {
			return false;
		}

		// Direction 1: insert cursor item into clicked container.
		if (clickedKind != null && canContainerTypeAccept(clickedKind, carried)) {
			int inserted = tryInsert(player, clicked, carried);
			if (inserted > 0) {
				if (carried.isEmpty()) {
					carriedAccess.set(ItemStack.EMPTY);
				}
				slot.setChanged();
				menu.slotsChanged(slot.container);
				playInsertSound(player);
			} else {
				playInsertFailSound(player);
			}
			return true;
		}

		// Direction 2: pull clicked item into cursor container.
		if (carriedKind != null && canContainerTypeAccept(carriedKind, clicked)) {
			ItemStack toInsert = clicked.copy();
			int inserted = tryInsert(player, carried, toInsert);
			if (inserted > 0) {
				slot.safeTake(inserted, inserted, player);
				slot.setChanged();
				menu.slotsChanged(slot.container);
				playInsertSound(player);
			} else {
				playInsertFailSound(player);
			}
			return true;
		}

		// Both sides are containers that cannot legally nest (e.g. Shulker Box onto Shulker Box).
		playInsertFailSound(player);
		return true;
	}

	/**
	 * Recursively inserts as many items from {@code itemsToInsert} as fit into {@code containerStack}
	 * (and/or the player's Ender Chest), shrinking {@code itemsToInsert} by the inserted amount.
	 */
	public static int tryInsert(Player player, ItemStack containerStack, ItemStack itemsToInsert) {
		Kind rootKind = containerKindForInsert(containerStack);
		if (itemsToInsert.isEmpty() || rootKind == null || !canContainerTypeAccept(rootKind, itemsToInsert)) {
			return 0;
		}
		Plan plan = evaluate(
				containerStack,
				() -> ContainerSearch.collectIndexedStacks(player.getEnderChestInventory().getItems()),
				itemsToInsert,
				new PlayerItemAdapter(player)
		);
		if (plan.indicator() == Indicator.RED || plan.insertChain().isEmpty()) {
			return 0;
		}

		int totalInserted = 0;
		for (NodePath target : plan.insertChain()) {
			if (itemsToInsert.isEmpty()) {
				break;
			}
			totalInserted += applyInsertAtNode(player, containerStack, target, itemsToInsert);
		}
		return totalInserted;
	}

	private static int applyInsertAtNode(
			Player player,
			ItemStack rootStack,
			NodePath target,
			ItemStack itemsToInsert
	) {
		if (target.kind() == Kind.ENDER_CHEST) {
			return insertIntoInventoryContainer(player.getEnderChestInventory(), itemsToInsert);
		}

		if (target.fromEnderChest()) {
			PlayerEnderChestContainer ec = player.getEnderChestInventory();
			ItemStack anchor = ec.getItem(target.enderChestSlot());
			if (anchor.isEmpty() || anchor.getCount() != 1) {
				return 0;
			}
			ItemStack anchorCopy = anchor.copy();
			int inserted = applyInsertAlongSteps(anchorCopy, target.steps(), 0, itemsToInsert, null);
			if (inserted > 0) {
				ec.setItem(target.enderChestSlot(), anchorCopy);
			}
			return inserted;
		}

		if (rootStack.getCount() != 1) {
			return 0;
		}
		return applyInsertAlongSteps(rootStack, target.steps(), 0, itemsToInsert, null);
	}

	private static int applyInsertAlongSteps(
			ItemStack currentStack,
			List<Step> steps,
			int stepIndex,
			ItemStack itemsToInsert,
			@Nullable Fraction parentMaxBundleWeightDelta
	) {
		if (stepIndex >= steps.size()) {
			Kind leafKind = containerKindForInsert(currentStack);
			if (leafKind == Kind.SHULKER_BOX) {
				return insertIntoShulkerBox(currentStack, itemsToInsert);
			}
			if (leafKind == Kind.BUNDLE) {
				return insertIntoBundle(currentStack, itemsToInsert, parentMaxBundleWeightDelta);
			}
			return 0;
		}

		Step step = steps.get(stepIndex);
		if (step.parentKind() == Kind.SHULKER_BOX) {
			ItemContainerContents contents = currentStack.get(DataComponents.CONTAINER);
			if (contents == null) {
				return 0;
			}
			List<ItemStack> slots = copyShulkerSlots(contents);
			if (step.index() < 0 || step.index() >= slots.size()) {
				return 0;
			}
			ItemStack child = slots.get(step.index());
			if (child.isEmpty() || child.getCount() != 1) {
				return 0;
			}
			ItemStack childCopy = child.copy();
			int inserted = applyInsertAlongSteps(childCopy, steps, stepIndex + 1, itemsToInsert, null);
			if (inserted > 0) {
				slots.set(step.index(), childCopy);
				currentStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(slots));
			}
			return inserted;
		}

		if (step.parentKind() == Kind.BUNDLE) {
			BundleContents contents = currentStack.get(DataComponents.BUNDLE_CONTENTS);
			if (contents == null) {
				return 0;
			}
			Fraction ownRemaining = remainingWeightOf(contents);
			if (ownRemaining == null || ownRemaining.compareTo(Fraction.ZERO) <= 0) {
				return 0;
			}
			Fraction childBudget = minFraction(parentMaxBundleWeightDelta, ownRemaining);
			List<ItemStack> items = new ArrayList<>(contents.itemCopies().toList());
			if (step.index() < 0 || step.index() >= items.size()) {
				return 0;
			}
			ItemStack child = items.get(step.index());
			if (child.isEmpty() || child.getCount() != 1) {
				return 0;
			}
			ItemStack childCopy = child.copy();
			ItemStack workingInsert = itemsToInsert.copy();
			int inserted = applyInsertAlongSteps(childCopy, steps, stepIndex + 1, workingInsert, childBudget);
			if (inserted <= 0) {
				return 0;
			}
			items.set(step.index(), childCopy);
			BundleContents updated = ContainerSearch.buildValidatedBundleContents(items);
			if (updated == null) {
				return 0;
			}
			itemsToInsert.shrink(inserted);
			currentStack.set(DataComponents.BUNDLE_CONTENTS, updated);
			return inserted;
		}

		return 0;
	}

	private static int insertIntoInventoryContainer(Container container, ItemStack itemsToInsert) {
		int size = container.getContainerSize();
		int inserted = 0;

		// Pass 1: merge into existing matching partial stacks.
		if (itemsToInsert.isStackable()) {
			for (int i = 0; i < size && !itemsToInsert.isEmpty(); i++) {
				ItemStack existing = container.getItem(i);
				if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, itemsToInsert)) {
					int limit = Math.min(existing.getMaxStackSize(), container.getMaxStackSize(existing));
					int room = limit - existing.getCount();
					if (room > 0) {
						int take = Math.min(room, itemsToInsert.getCount());
						ItemStack updated = existing.copyWithCount(existing.getCount() + take);
						container.setItem(i, updated);
						itemsToInsert.shrink(take);
						inserted += take;
					}
				}
			}
		}

		// Pass 2: fill empty slots.
		for (int i = 0; i < size && !itemsToInsert.isEmpty(); i++) {
			if (container.getItem(i).isEmpty()) {
				int limit = Math.min(itemsToInsert.getMaxStackSize(), container.getMaxStackSize(itemsToInsert));
				int take = Math.min(limit, itemsToInsert.getCount());
				if (take > 0) {
					container.setItem(i, itemsToInsert.split(take));
					inserted += take;
				}
			}
		}

		if (inserted > 0) {
			container.setChanged();
		}
		return inserted;
	}

	private static int insertIntoShulkerBox(ItemStack shulkerStack, ItemStack itemsToInsert) {
		if (!itemsToInsert.getItem().canFitInsideContainerItems()) {
			return 0;
		}
		SimpleContainer temp = new SimpleContainer(copyShulkerSlots(shulkerStack.get(DataComponents.CONTAINER)).toArray(ItemStack[]::new));
		int inserted = insertIntoInventoryContainer(temp, itemsToInsert);
		if (inserted > 0) {
			shulkerStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(temp.items));
		}
		return inserted;
	}

	private static int insertIntoBundle(
			ItemStack bundleStack,
			ItemStack itemsToInsert,
			@Nullable Fraction parentMaxBundleWeightDelta
	) {
		if (!BundleContents.canItemBeInBundle(itemsToInsert)) {
			return 0;
		}
		BundleContents initial = bundleStack.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
		Fraction ownRemaining = remainingWeightOf(initial);
		if (ownRemaining == null || ownRemaining.compareTo(Fraction.ZERO) <= 0) {
			return 0;
		}
		Fraction effectiveBudget = minFraction(parentMaxBundleWeightDelta, ownRemaining);
		int maxToAdd = computeBundleInsertCapacity(itemsToInsert, effectiveBudget);
		if (maxToAdd <= 0) {
			return 0;
		}
		int desired = Math.min(itemsToInsert.getCount(), maxToAdd);
		ItemStack slice = itemsToInsert.copyWithCount(desired);
		BundleContents.Mutable mutable = initial.asMutable();
		int added = mutable.tryInsert(slice);
		if (added > 0) {
			bundleStack.set(DataComponents.BUNDLE_CONTENTS, mutable.toImmutable());
			itemsToInsert.shrink(added);
		}
		return added;
	}

	static List<ItemStack> copyShulkerSlots(@Nullable ItemContainerContents contents) {
		List<ItemStack> slots = new ArrayList<>(ShulkerBoxBlockEntity.CONTAINER_SIZE);
		if (contents != null) {
			slots.addAll(contents.itemCopies().toList());
		}
		while (slots.size() < ShulkerBoxBlockEntity.CONTAINER_SIZE) {
			slots.add(ItemStack.EMPTY);
		}
		return slots;
	}

	private static @Nullable Fraction remainingWeightOf(BundleContents contents) {
		var weightResult = contents.weight();
		if (weightResult.isError()) {
			return null;
		}
		Fraction remaining = Fraction.ONE.subtract(weightResult.getOrThrow());
		return remaining.compareTo(Fraction.ZERO) > 0 ? remaining : Fraction.ZERO;
	}

	private static @Nullable Fraction itemBundleWeight(ItemStack item) {
		BundleContents nested = item.get(DataComponents.BUNDLE_CONTENTS);
		if (nested != null) {
			var weightResult = nested.weight();
			if (weightResult.isError()) {
				return null;
			}
			return weightResult.getOrThrow().add(BUNDLE_IN_BUNDLE_WEIGHT);
		}
		var bees = item.get(DataComponents.BEES);
		if (bees != null && !bees.bees().isEmpty()) {
			return BEEHIVE_WEIGHT;
		}
		int maxStack = item.getMaxStackSize();
		if (maxStack <= 0) {
			return null;
		}
		return Fraction.getFraction(1, maxStack);
	}

	private static int computeBundleInsertCapacity(ItemStack itemToAdd, @Nullable Fraction budget) {
		if (budget == null || budget.compareTo(Fraction.ZERO) <= 0 || !BundleContents.canItemBeInBundle(itemToAdd)) {
			return 0;
		}
		Fraction perItem = itemBundleWeight(itemToAdd);
		if (perItem == null || perItem.compareTo(Fraction.ZERO) <= 0) {
			return 0;
		}
		return Math.max(budget.divideBy(perItem).intValue(), 0);
	}

	private static <T> boolean hasAncestorCapacity(@Nullable QueueNode<T> ancestor, T itemToAdd, Adapter<T> adapter) {
		QueueNode<T> cursor = ancestor;
		while (cursor != null) {
			if (adapter.directCapacity(cursor.container(), cursor.kind(), itemToAdd, cursor.maxBundleWeightDelta()) > 0) {
				return true;
			}
			cursor = cursor.parent();
		}
		return false;
	}

	private static <T> List<NodePath> buildChainUpToRoot(QueueNode<T> leaf) {
		List<NodePath> chain = new ArrayList<>();
		QueueNode<T> cursor = leaf;
		while (cursor != null) {
			chain.add(cursor.toNodePath());
			cursor = cursor.parent();
		}
		return chain;
	}

	private static @Nullable Fraction minFraction(@Nullable Fraction a, @Nullable Fraction b) {
		if (a == null) {
			return b;
		}
		if (b == null) {
			return a;
		}
		return a.compareTo(b) <= 0 ? a : b;
	}

	private static void playInsertSound(Player player) {
		float pitch = 0.8F + player.level().getRandom().nextFloat() * 0.4F;
		playForPlayer(player, SoundEvents.BUNDLE_INSERT, 0.8F, pitch);
	}

	private static void playInsertFailSound(Player player) {
		playForPlayer(player, SoundEvents.BUNDLE_INSERT_FAIL, 1.0F, 1.0F);
	}

	private static void playForPlayer(Player player, SoundEvent sound, float volume, float pitch) {
		player.playSound(sound, volume, pitch);
		if (player instanceof ServerPlayer serverPlayer
				&& !ServerPlayNetworking.canSend(serverPlayer, ModNetworking.SyncEnderChestPayload.TYPE)) {
			// Vanilla client without the mod does not run client-side prediction, so send sound directly.
			serverPlayer.connection.send(new ClientboundSoundPacket(
					BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
					serverPlayer.getSoundSource(),
					serverPlayer.getX(),
					serverPlayer.getY(),
					serverPlayer.getZ(),
					volume,
					pitch,
					serverPlayer.level().getRandom().nextLong()
			));
		}
	}

	private record PlayerItemAdapter(Player player) implements Adapter<ItemStack> {
		@Override
		public @Nullable Kind kindOf(ItemStack item) {
			return containerKindForInsert(item);
		}

		@Override
		public boolean directlyContainsMatch(ItemStack container, Kind kind, ItemStack itemToAdd) {
			List<ItemStack> stacks = switch (kind) {
				case ENDER_CHEST -> this.player.getEnderChestInventory().getItems();
				case SHULKER_BOX -> {
					ItemContainerContents c = container.get(DataComponents.CONTAINER);
					yield c != null ? c.itemCopies().toList() : List.of();
				}
				case BUNDLE -> {
					BundleContents c = container.get(DataComponents.BUNDLE_CONTENTS);
					yield c != null ? c.itemCopies().toList() : List.of();
				}
			};
			for (ItemStack existing : stacks) {
				if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, itemToAdd)) {
					return true;
				}
			}
			return false;
		}

		@Override
		public int directCapacity(ItemStack container, Kind kind, ItemStack itemToAdd, @Nullable Fraction maxBundleWeightDelta) {
			if (!canContainerTypeAccept(kind, itemToAdd)) {
				return 0;
			}
			return switch (kind) {
				case ENDER_CHEST -> {
					PlayerEnderChestContainer ec = this.player.getEnderChestInventory();
					yield computeSlotListCapacity(ec.getItems(), ec.getContainerSize(), Math.min(itemToAdd.getMaxStackSize(), ec.getMaxStackSize(itemToAdd)), itemToAdd);
				}
				case SHULKER_BOX -> {
					ItemContainerContents contents = container.get(DataComponents.CONTAINER);
					List<ItemStack> copies = contents != null ? contents.itemCopies().toList() : List.of();
					yield computeSlotListCapacity(copies, ShulkerBoxBlockEntity.CONTAINER_SIZE, itemToAdd.getMaxStackSize(), itemToAdd);
				}
				case BUNDLE -> {
					Fraction budget = maxBundleWeightDelta != null
							? maxBundleWeightDelta
							: remainingWeightOf(container.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));
					yield computeBundleInsertCapacity(itemToAdd, budget);
				}
			};
		}

		@Override
		public @Nullable Fraction remainingBundleWeight(ItemStack container, Kind kind) {
			if (kind != Kind.BUNDLE) {
				return null;
			}
			return remainingWeightOf(container.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));
		}

		@Override
		public List<IndexedItem<ItemStack>> indexedChildrenOf(ItemStack container, Kind kind) {
			return ContainerSearch.indexedStackChildrenOf(container, kind);
		}

		private static int computeSlotListCapacity(List<ItemStack> slots, int totalSlots, int stackLimit, ItemStack itemToAdd) {
			int total = 0;
			for (ItemStack existing : slots) {
				if (existing.isEmpty()) {
					total += stackLimit;
				} else if (itemToAdd.isStackable() && ItemStack.isSameItemSameComponents(existing, itemToAdd)) {
					total += Math.max(0, stackLimit - existing.getCount());
				}
			}
			int remainingEmptySlots = Math.max(0, totalSlots - slots.size());
			return total + remainingEmptySlots * stackLimit;
		}
	}
}
