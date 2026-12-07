package dev.nikman.inventorytweaks.transfer;

import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.Direction;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.SingleMovePlan;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.SourceSlot;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.TargetSlot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuickTransferPlannerTest {

	@Test
	void scrollDirectionRespectsInvertFlag() {
		assertNull(QuickTransferPlanner.resolveScrollDirection(0, false));
		assertNull(QuickTransferPlanner.resolveScrollDirection(0, true));

		// Default: up (+1) pushes to container, down (-1) pulls into player inventory.
		assertEquals(Direction.PUSH_TO_CONTAINER, QuickTransferPlanner.resolveScrollDirection(1, false));
		assertEquals(Direction.PULL_INTO_PLAYER, QuickTransferPlanner.resolveScrollDirection(-1, false));

		// Inverted: up (+1) pulls into player inventory, down (-1) pushes to container.
		assertEquals(Direction.PULL_INTO_PLAYER, QuickTransferPlanner.resolveScrollDirection(1, true));
		assertEquals(Direction.PUSH_TO_CONTAINER, QuickTransferPlanner.resolveScrollDirection(-1, true));
	}

	@Test
	void mergesIntoPartialStackBeforeEmptySlotWithinSamePriority() {
		List<TargetSlot> targets = List.of(
				new TargetSlot(0, 0, null, 0, 64, true),
				new TargetSlot(1, 0, "M", 64, 64, true),
				new TargetSlot(2, 0, "O", 10, 64, true),
				new TargetSlot(3, 0, "M", 12, 64, true)
		);

		assertEquals(3, QuickTransferPlanner.findBestTargetSlot(targets, "M", null));
	}

	@Test
	void prioritizesFuelGroupOverMaterialGroupEvenIfMaterialHasPartialStack() {
		// Slot 0 = Material (priority 1, already has partial stack of logs)
		// Slot 1 = Fuel (priority 0, empty)
		List<TargetSlot> targets = List.of(
				new TargetSlot(0, 1, "M", 10, 64, true),
				new TargetSlot(1, 0, null, 0, 64, true)
		);

		assertEquals(1, QuickTransferPlanner.findBestTargetSlot(targets, "M", null));
	}

	@Test
	void overflowsFromFullFuelGroupToMaterialGroup() {
		// Slot 0 = Material (priority 1, empty)
		// Slot 1 = Fuel (priority 0, full)
		List<TargetSlot> targets = List.of(
				new TargetSlot(0, 1, null, 0, 64, true),
				new TargetSlot(1, 0, "M", 64, 64, true)
		);

		assertEquals(0, QuickTransferPlanner.findBestTargetSlot(targets, "M", null));
	}

	@Test
	void rejectsInvalidSlotsLikeEggInFurnace() {
		List<TargetSlot> targets = List.of(
				new TargetSlot(0, 1, null, 0, 16, false),
				new TargetSlot(1, 0, null, 0, 16, false),
				new TargetSlot(2, 2, null, 0, 16, false)
		);

		assertEquals(-1, QuickTransferPlanner.findBestTargetSlot(targets, "M", null));
		assertEquals(0, QuickTransferPlanner.computeTotalCapacity(targets, "M"));
	}

	@Test
	void preferredTargetChosenWhenAcceptingAndHasRoom() {
		List<TargetSlot> targets = List.of(
				new TargetSlot(0, 1, "M", 10, 64, true),
				new TargetSlot(1, 0, null, 0, 64, true)
		);

		// Explicitly hovering material slot 0 and scrolling up pushes into slot 0.
		assertEquals(0, QuickTransferPlanner.findBestTargetSlot(targets, "M", 0));

		// If preferred slot rejects item, falls back to priority group 0.
		List<TargetSlot> rejectedPreferred = List.of(
				new TargetSlot(0, 1, null, 0, 64, false),
				new TargetSlot(1, 0, null, 0, 64, true)
		);
		assertEquals(1, QuickTransferPlanner.findBestTargetSlot(rejectedPreferred, "M", 0));
	}

	@Test
	void singleItemPlanUsesLeftClickForCountOneAndRightClickForMultiStack() {
		List<TargetSlot> targets = List.of(new TargetSlot(5, 0, null, 0, 64, true));

		// Count == 1 (e.g. Bundle or last item): MUST left-click target so Bundles do not extract.
		SingleMovePlan onePlan = QuickTransferPlanner.planSingleItemTransfer(
				new SourceSlot(0, "M", 1, 1, true), targets, null, false
		);
		assertNotNull(onePlan);
		assertEquals(5, onePlan.targetId());
		assertTrue(onePlan.leftClickTarget());
		assertFalse(onePlan.returnRemainderToSource());
		assertFalse(onePlan.useQuickMoveFallback());

		// Count > 1 on returnable slot: right-click target to deposit 1 and return remainder to source.
		SingleMovePlan stackPlan = QuickTransferPlanner.planSingleItemTransfer(
				new SourceSlot(0, "M", 10, 64, true), targets, null, false
		);
		assertNotNull(stackPlan);
		assertEquals(5, stackPlan.targetId());
		assertFalse(stackPlan.leftClickTarget());
		assertTrue(stackPlan.returnRemainderToSource());
		assertFalse(stackPlan.useQuickMoveFallback());

		// Non-returnable output slot with count > 1 (e.g. FurnaceResultSlot): uses quick-move fallback if allowed.
		SingleMovePlan fallbackPlan = QuickTransferPlanner.planSingleItemTransfer(
				new SourceSlot(2, "M", 5, 64, false), targets, null, true
		);
		assertNotNull(fallbackPlan);
		assertTrue(fallbackPlan.useQuickMoveFallback());

		// Disallowed fallback returns null (never leaves items stranded on cursor).
		assertNull(QuickTransferPlanner.planSingleItemTransfer(
				new SourceSlot(2, "M", 5, 64, false), targets, null, false
		));
	}

	@Test
	void findsSmallestPartialMatchingSourceSlotFirst() {
		List<SourceSlot> sources = List.of(
				new SourceSlot(9, "M", 64, 64, true),
				new SourceSlot(10, "O", 2, 64, true),
				new SourceSlot(11, "M", 4, 64, true),
				new SourceSlot(12, "M", 16, 64, true)
		);

		assertEquals(11, QuickTransferPlanner.findBestMatchingSourceSlot(sources, "M"));
		assertEquals(-1, QuickTransferPlanner.findBestMatchingSourceSlot(sources, "MISSING"));
	}

	@Test
	void computesTotalCapacityRespectingSlotMaxStack() {
		// Simulates Beacon payment (max 1) + partial stack + empty slot + rejected slot.
		List<TargetSlot> targets = List.of(
				new TargetSlot(0, 0, null, 0, 1, true),
				new TargetSlot(1, 0, "M", 60, 64, true),
				new TargetSlot(2, 0, "O", 1, 64, true),
				new TargetSlot(3, 0, null, 0, 64, false)
		);

		assertEquals(5, QuickTransferPlanner.computeTotalCapacity(targets, "M"));
	}
}
