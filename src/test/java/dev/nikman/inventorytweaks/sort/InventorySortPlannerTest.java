package dev.nikman.inventorytweaks.sort;

import dev.nikman.inventorytweaks.sort.InventorySortPlanner.Click;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner.SlotEntry;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventorySortPlannerTest {
	private static SlotEntry stack(String name, int count) {
		return stack(name, "minecraft:" + name.toLowerCase(), count, 64, "", false);
	}

	private static SlotEntry bundle(String name) {
		return stack(name, "minecraft:bundle", 1, 1, "", true);
	}

	private static SlotEntry stack(String name, String id, int count, int maxStack, String components, boolean noDirectSwap) {
		String mergeKey = id + "|" + components;
		return new SlotEntry(name.toLowerCase(), id, mergeKey, components, count, maxStack, noDirectSwap);
	}

	private static List<@Nullable SlotEntry> sortViaVanillaClicks(int scratchHotbar, SlotEntry... initial) {
		List<@Nullable SlotEntry> slots = new ArrayList<>(Arrays.asList(initial));
		List<@Nullable SlotEntry> hotbar = new ArrayList<>(Collections.nCopies(9, null));
		hotbar.set(0, stack("Pickaxe", "minecraft:diamond_pickaxe", 1, 1, "", false));
		List<@Nullable SlotEntry> hotbarBefore = new ArrayList<>(hotbar);

		List<Click> clicks = InventorySortPlanner.planClicks(slots, scratchHotbar);
		SlotEntry cursor = InventorySortPlanner.simulateClicks(slots, hotbar, clicks);
		assertNull(cursor, "Cursor must be empty after sorting");
		assertEquals(hotbarBefore, hotbar, "Hotbar must remain untouched after sorting");
		assertTrue(InventorySortPlanner.planClicks(slots, scratchHotbar).isEmpty(), "Second sort must be idempotent");
		return slots;
	}

	@Test
	void sortsAlphabeticallyAndCompactsEmptySlots() {
		List<@Nullable SlotEntry> result = sortViaVanillaClicks(
				0,
				null,
				stack("Stone", 32),
				null,
				stack("Apple", 12),
				stack("Dirt", 64)
		);

		assertEquals(
				Arrays.asList(stack("Apple", 12), stack("Dirt", 64), stack("Stone", 32), null, null),
				result
		);
	}

	@Test
	void mergesPartialStacksAndPlacesLargerStacksFirst() {
		List<@Nullable SlotEntry> result = sortViaVanillaClicks(
				0,
				stack("Oak Planks", 20),
				stack("Cobblestone", 10),
				stack("Oak Planks", 50),
				stack("Oak Planks", 10),
				stack("Cobblestone", 64)
		);

		assertEquals(
				Arrays.asList(
						stack("Cobblestone", 64),
						stack("Cobblestone", 10),
						stack("Oak Planks", 64),
						stack("Oak Planks", 16),
						null
				),
				result
		);
	}

	@Test
	void handlesFullContainerWithZeroEmptySlots() {
		List<@Nullable SlotEntry> result = sortViaVanillaClicks(
				0,
				stack("Torch", 17),
				stack("Diamond", 5),
				stack("Torch", 64),
				stack("Apple", 16)
		);

		assertEquals(
				Arrays.asList(
						stack("Apple", 16),
						stack("Diamond", 5),
						stack("Torch", 64),
						stack("Torch", 17)
				),
				result
		);
	}

	@Test
	void sortsBundlesWithoutTriggeringBundleInsert() {
		// Exact Shulker Box scenario: Bundle sits at slot 6 and needs to move to slot 0, with empty slots available.
		List<@Nullable SlotEntry> result = sortViaVanillaClicks(
				-1,
				stack("Crafting Table", 1),
				stack("Stonecutter", 1),
				stack("Loom", 1),
				stack("Smithing Table", 1),
				stack("Cartography Table", 1),
				stack("Grindstone", 1),
				bundle("Bundle"),
				stack("Ender Chest", 1),
				null
		);

		assertEquals(
				Arrays.asList(
						bundle("Bundle"),
						stack("Cartography Table", 1),
						stack("Crafting Table", 1),
						stack("Ender Chest", 1),
						stack("Grindstone", 1),
						stack("Loom", 1),
						stack("Smithing Table", 1),
						stack("Stonecutter", 1),
						null
				),
				result
		);
	}

	@Test
	void sortsFullContainerWithBundleViaHotbarSwapFallback() {
		// 0 empty slots + Bundle must swap cleanly using scratch hotbar slot without inserting into Bundle or altering hotbar.
		List<@Nullable SlotEntry> result = sortViaVanillaClicks(
				0,
				stack("Stone", 16),
				bundle("Bundle"),
				stack("Apple", 8)
		);

		assertEquals(
				Arrays.asList(
						stack("Apple", 8),
						bundle("Bundle"),
						stack("Stone", 16)
				),
				result
		);
	}

	@Test
	void respectsNonStackableAndDifferentComponents() {
		SlotEntry swordFresh = stack("Diamond Sword", "minecraft:diamond_sword", 1, 1, "dmg=0", false);
		SlotEntry swordWorn = stack("Diamond Sword", "minecraft:diamond_sword", 1, 1, "dmg=50", false);
		SlotEntry namedApple = stack("Alpha Fruit", "minecraft:apple", 3, 64, "name=Alpha Fruit", false);
		SlotEntry plainApple = stack("Apple", "minecraft:apple", 5, 64, "", false);

		List<@Nullable SlotEntry> result = sortViaVanillaClicks(
				0,
				swordWorn,
				plainApple,
				swordFresh,
				namedApple
		);

		assertEquals(Arrays.asList(namedApple, plainApple, swordFresh, swordWorn), result);
	}

	@Test
	void handlesMaxStack16ItemsLikeEnderPearls() {
		SlotEntry pearl1 = stack("Ender Pearl", "minecraft:ender_pearl", 10, 16, "", false);
		SlotEntry pearl2 = stack("Ender Pearl", "minecraft:ender_pearl", 12, 16, "", false);
		SlotEntry snow = stack("Snowball", "minecraft:snowball", 16, 16, "", false);

		List<@Nullable SlotEntry> result = sortViaVanillaClicks(0, snow, pearl1, pearl2);

		assertEquals(
				Arrays.asList(
						stack("Ender Pearl", "minecraft:ender_pearl", 16, 16, "", false),
						stack("Ender Pearl", "minecraft:ender_pearl", 6, 16, "", false),
						snow
				),
				result
		);
	}

	@Test
	void skipsBundleSwapSafelyWhenFullAndNoScratchHotbar() {
		List<@Nullable SlotEntry> slots = new ArrayList<>(Arrays.asList(
				stack("Stone", 16),
				stack("Apple", 8),
				bundle("Bundle")
		));
		List<@Nullable SlotEntry> hotbar = new ArrayList<>(Collections.nCopies(9, null));

		List<Click> clicks = InventorySortPlanner.planClicks(slots, -1);
		SlotEntry cursor = InventorySortPlanner.simulateClicks(slots, hotbar, clicks);

		assertNull(cursor);
		// Non-bundle items still sort cleanly while bundle is never unsafely left-clicked.
		assertEquals(Arrays.asList(stack("Apple", 8), stack("Stone", 16), bundle("Bundle")), slots);
	}

	@Test
	void handlesMultipleBundlesIncludingColoredAndFilledInFullContainer() {
		SlotEntry emptyBundle = stack("Bundle", "minecraft:bundle", 1, 1, "", true);
		SlotEntry filledBundle = stack("Bundle", "minecraft:bundle", 1, 1, "contents=[diamond]", true);
		SlotEntry redBundle = stack("Red Bundle", "minecraft:red_bundle", 1, 1, "", true);

		List<@Nullable SlotEntry> result = sortViaVanillaClicks(
				0,
				redBundle,
				stack("Stone", 10),
				filledBundle,
				emptyBundle
		);

		assertEquals(Arrays.asList(emptyBundle, filledBundle, redBundle, stack("Stone", 10)), result);
	}

	@Test
	void conservesItemsAndSortsDeterministicallyAcrossRandomInventories() {
		Random random = new Random(263263L);
		SlotEntry[] templates = {
				stack("Apple", "minecraft:apple", 1, 64, "", false),
				stack("Cobblestone", "minecraft:cobblestone", 1, 64, "", false),
				stack("Oak Planks", "minecraft:oak_planks", 1, 64, "", false),
				stack("Ender Pearl", "minecraft:ender_pearl", 1, 16, "", false),
				stack("Diamond Pickaxe", "minecraft:diamond_pickaxe", 1, 1, "dmg=0", false),
				stack("Diamond Pickaxe", "minecraft:diamond_pickaxe", 1, 1, "dmg=120", false),
				stack("Bundle", "minecraft:bundle", 1, 1, "", true),
				stack("Red Bundle", "minecraft:red_bundle", 1, 1, "contents=[stick]", true)
		};

		for (int trial = 0; trial < 50; trial++) {
			int size = trial % 3 == 0 ? 27 : (trial % 3 == 1 ? 54 : 9);
			boolean forceFull = trial % 2 == 0;
			List<@Nullable SlotEntry> slots = new ArrayList<>(size);
			for (int i = 0; i < size; i++) {
				if (!forceFull && random.nextInt(4) == 0) {
					slots.add(null);
				} else {
					SlotEntry tpl = templates[random.nextInt(templates.length)];
					int count = tpl.maxStackSize() == 1 ? 1 : 1 + random.nextInt(tpl.maxStackSize());
					slots.add(tpl.withCount(count));
				}
			}

			Map<String, Integer> countsBefore = totalCounts(slots);
			List<@Nullable SlotEntry> sorted = sortViaVanillaClicks(0, slots.toArray(new SlotEntry[0]));
			assertEquals(countsBefore, totalCounts(sorted), "Item counts must be conserved on trial " + trial);

			boolean seenEmpty = false;
			for (int i = 0; i < sorted.size(); i++) {
				SlotEntry curr = sorted.get(i);
				if (curr == null) {
					seenEmpty = true;
				} else {
					if (seenEmpty) {
						throw new AssertionError("Non-empty slot after empty slot on trial " + trial);
					}
					if (i > 0) {
						SlotEntry prev = sorted.get(i - 1);
						int cmp = prev.sortKey().compareTo(curr.sortKey());
						assertTrue(cmp <= 0, "Expected A-Z order on trial " + trial);
						if (cmp == 0 && prev.canMergeWith(curr)) {
							assertEquals(prev.maxStackSize(), prev.count(), "Expected full stack before partial on trial " + trial);
						}
					}
				}
			}
		}
	}

	private static Map<String, Integer> totalCounts(List<@Nullable SlotEntry> slots) {
		Map<String, Integer> counts = new HashMap<>();
		for (SlotEntry entry : slots) {
			if (entry != null) {
				String key = entry.itemId() + "|" + entry.tieKey();
				counts.merge(key, entry.count(), Integer::sum);
			}
		}
		return counts;
	}

	@Test
	void producesZeroClicksWhenAlreadySortedOrEmpty() {
		assertTrue(InventorySortPlanner.planClicks(Arrays.asList(null, null, null), 0).isEmpty());
		assertTrue(InventorySortPlanner.planClicks(Arrays.asList(
				stack("Apple", 64),
				stack("Apple", 8),
				stack("Stone", 12),
				null
		), 0).isEmpty());
	}
}
