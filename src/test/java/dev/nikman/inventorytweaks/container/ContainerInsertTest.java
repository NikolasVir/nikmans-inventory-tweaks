package dev.nikman.inventorytweaks.container;

import dev.nikman.inventorytweaks.container.ContainerInsert.Adapter;
import dev.nikman.inventorytweaks.container.ContainerInsert.Indicator;
import dev.nikman.inventorytweaks.container.ContainerInsert.Plan;
import dev.nikman.inventorytweaks.container.ContainerSearch.IndexedItem;
import dev.nikman.inventorytweaks.container.ContainerSearch.Kind;
import org.apache.commons.lang3.math.Fraction;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContainerInsertTest {

	private static final class Node {
		final String id;
		final @Nullable Kind kind;
		final int freeSlots;
		final @Nullable Fraction bundleRemainingWeight;
		final List<Node> children = new ArrayList<>();

		Node(String id, @Nullable Kind kind, int freeSlots, @Nullable Fraction bundleRemainingWeight) {
			this.id = id;
			this.kind = kind;
			this.freeSlots = freeSlots;
			this.bundleRemainingWeight = bundleRemainingWeight;
		}

		Node add(Node child) {
			this.children.add(child);
			return this;
		}

		static Node item(String id) {
			return new Node(id, null, 0, null);
		}

		static Node shulker(String id, int freeSlots) {
			return new Node(id, Kind.SHULKER_BOX, freeSlots, null);
		}

		static Node enderChest(String id, int freeSlots) {
			return new Node(id, Kind.ENDER_CHEST, freeSlots, null);
		}

		static Node bundle(String id, Fraction remainingWeight) {
			return new Node(id, Kind.BUNDLE, 0, remainingWeight);
		}
	}

	private static final Adapter<Node> TEST_ADAPTER = new Adapter<>() {
		@Override
		public @Nullable Kind kindOf(Node item) {
			return item.kind;
		}

		@Override
		public boolean directlyContainsMatch(Node container, Kind kind, Node itemToAdd) {
			for (Node child : container.children) {
				if (child.id.equals(itemToAdd.id)) {
					return true;
				}
			}
			return false;
		}

		@Override
		public int directCapacity(Node container, Kind kind, Node itemToAdd, @Nullable Fraction maxBundleWeightDelta) {
			if (kind == Kind.BUNDLE) {
				if (itemToAdd.kind == Kind.SHULKER_BOX) {
					return 0;
				}
				Fraction budget = maxBundleWeightDelta != null ? maxBundleWeightDelta : container.bundleRemainingWeight;
				if (budget == null || budget.compareTo(Fraction.ZERO) <= 0) {
					return 0;
				}
				// Each normal item weighs 1/64 in this test model.
				return budget.multiplyBy(Fraction.getFraction(64, 1)).intValue();
			}
			if (kind == Kind.SHULKER_BOX && itemToAdd.kind == Kind.SHULKER_BOX) {
				return 0;
			}
			return container.freeSlots * 64;
		}

		@Override
		public @Nullable Fraction remainingBundleWeight(Node container, Kind kind) {
			return kind == Kind.BUNDLE ? container.bundleRemainingWeight : null;
		}

		@Override
		public List<IndexedItem<Node>> indexedChildrenOf(Node container, Kind kind) {
			List<IndexedItem<Node>> result = new ArrayList<>();
			for (int i = 0; i < container.children.size(); i++) {
				result.add(new IndexedItem<>(i, container.children.get(i)));
			}
			return result;
		}
	};

	private static List<IndexedItem<Node>> indexed(List<Node> nodes) {
		List<IndexedItem<Node>> result = new ArrayList<>();
		for (int i = 0; i < nodes.size(); i++) {
			result.add(new IndexedItem<>(i, nodes.get(i)));
		}
		return result;
	}

	@Test
	void greenWhiteRedBasicStates() {
		Node diamond = Node.item("diamond");

		// Green: match present and space available.
		Node greenBox = Node.shulker("s1", 5).add(Node.item("diamond"));
		Plan greenPlan = ContainerInsert.evaluate(greenBox, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.GREEN, greenPlan.indicator());
		assertEquals(1, greenPlan.insertChain().size());

		// White: match absent, space available.
		Node whiteBox = Node.shulker("s2", 5).add(Node.item("dirt"));
		Plan whitePlan = ContainerInsert.evaluate(whiteBox, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.WHITE, whitePlan.indicator());
		assertEquals(1, whitePlan.insertChain().size());

		// Red: full and no match space.
		Node redBox = Node.shulker("s3", 0).add(Node.item("diamond"));
		Plan redPlan = ContainerInsert.evaluate(redBox, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.RED, redPlan.indicator());
		assertTrue(redPlan.insertChain().isEmpty());
	}

	@Test
	void nestedMatchFullBubblesUpToParentWithSpace() {
		Node diamond = Node.item("diamond");
		Node fullBundle = Node.bundle("b1", Fraction.ZERO).add(Node.item("diamond"));
		Node shulker = Node.shulker("s1", 3).add(fullBundle);

		Plan plan = ContainerInsert.evaluate(shulker, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.GREEN, plan.indicator());
		assertEquals(2, plan.insertChain().size());
		assertEquals(Kind.BUNDLE, plan.insertChain().get(0).kind());
		assertEquals(Kind.SHULKER_BOX, plan.insertChain().get(1).kind());
	}

	@Test
	void nestedMatchFullAndAllParentsFullIsRed() {
		Node diamond = Node.item("diamond");
		Node fullBundle = Node.bundle("b1", Fraction.ZERO).add(Node.item("diamond"));
		Node fullShulker = Node.shulker("s1", 0).add(fullBundle);

		Plan plan = ContainerInsert.evaluate(fullShulker, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.RED, plan.indicator());
		assertTrue(plan.insertChain().isEmpty());
	}

	@Test
	void prefersSiblingMatchWithDirectSpaceOverFullMatchNeedingBubble() {
		Node diamond = Node.item("diamond");
		Node fullShulker = Node.shulker("s_full", 0).add(Node.item("diamond"));
		Node roomShulker = Node.shulker("s_room", 2).add(Node.item("diamond"));
		Node ec = Node.enderChest("ec", 5);
		List<Node> ecItems = List.of(fullShulker, roomShulker);

		Plan plan = ContainerInsert.evaluate(ec, () -> indexed(ecItems), diamond, TEST_ADAPTER);
		assertEquals(Indicator.GREEN, plan.indicator());
		assertEquals(2, plan.insertChain().size());
		// Should target roomShulker (EC slot 1) first, then bubble up to EC.
		assertEquals(1, plan.insertChain().get(0).enderChestSlot());
		assertEquals(Kind.SHULKER_BOX, plan.insertChain().get(0).kind());
		assertEquals(Kind.ENDER_CHEST, plan.insertChain().get(1).kind());
	}

	@Test
	void fullContainerWithUnrelatedEmptyBundleIsRed() {
		Node diamond = Node.item("diamond");
		Node emptyBundle = Node.bundle("b_empty", Fraction.ONE);
		Node fullShulker = Node.shulker("s_full", 0).add(emptyBundle);

		// Diamond is NOT present in the empty bundle, and shulker itself has 0 space -> RED.
		Plan plan = ContainerInsert.evaluate(fullShulker, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.RED, plan.indicator());
	}

	@Test
	void outerBundleWeightCapsNestedBundleCapacity() {
		Node diamond = Node.item("diamond");
		// Inner bundle looks empty internally (63/64 remaining), but outer bundle is 100% full (0 remaining).
		Node innerBundle = Node.bundle("inner", Fraction.getFraction(63, 64)).add(Node.item("diamond"));
		Node fullOuterBundle = Node.bundle("outer", Fraction.ZERO).add(innerBundle);

		Plan fullPlan = ContainerInsert.evaluate(fullOuterBundle, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.RED, fullPlan.indicator());

		// With 4/64 remaining on outer bundle, inner bundle is GREEN and chain is [inner, outer].
		Node outerWithRoom = Node.bundle("outer_room", Fraction.getFraction(4, 64)).add(innerBundle);
		Plan roomPlan = ContainerInsert.evaluate(outerWithRoom, List::of, diamond, TEST_ADAPTER);
		assertEquals(Indicator.GREEN, roomPlan.indicator());
		assertEquals(2, roomPlan.insertChain().size());
	}

	@Test
	void cyclicEnderChestAndBundleGuardTerminatesSafely() {
		Node diamond = Node.item("diamond");
		Node ec = Node.enderChest("ec", 0);
		Node cyclicEc = Node.enderChest("ec_inner", 0);
		Node cyclicBundle = Node.bundle("b_cycle", Fraction.ZERO);
		cyclicBundle.add(cyclicBundle);
		List<Node> ecItems = List.of(cyclicEc, cyclicBundle);

		Plan plan = ContainerInsert.evaluate(ec, () -> indexed(ecItems), diamond, TEST_ADAPTER);
		assertEquals(Indicator.RED, plan.indicator());
	}
}
