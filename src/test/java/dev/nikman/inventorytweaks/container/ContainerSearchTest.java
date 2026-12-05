package dev.nikman.inventorytweaks.container;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContainerSearchTest {
	private static final class TestNode {
		final String name;
		final ContainerSearch.@Nullable Kind kind;
		final List<TestNode> children;

		TestNode(String name, ContainerSearch.@Nullable Kind kind, TestNode... children) {
			this.name = name;
			this.kind = kind;
			this.children = new ArrayList<>(List.of(children));
		}
	}

	private static final ContainerSearch.Adapter<TestNode> ADAPTER = new ContainerSearch.Adapter<>() {
		@Override
		public ContainerSearch.@Nullable Kind kindOf(TestNode item) {
			return item.kind;
		}

		@Override
		public Iterable<? extends TestNode> childrenOf(TestNode item, ContainerSearch.Kind kind) {
			return item.children;
		}
	};

	private static TestNode item(String name) {
		return new TestNode(name, null);
	}

	private static TestNode bundle(String name, TestNode... children) {
		return new TestNode(name, ContainerSearch.Kind.BUNDLE, children);
	}

	private static TestNode shulker(String name, TestNode... children) {
		return new TestNode(name, ContainerSearch.Kind.SHULKER_BOX, children);
	}

	private static TestNode enderChest(String name) {
		return new TestNode(name, ContainerSearch.Kind.ENDER_CHEST);
	}

	private static List<String> collectVisited(List<TestNode> roots, List<TestNode> enderChestItems, ContainerSearch.Options options) {
		List<String> visited = new ArrayList<>();
		ContainerSearch.search(roots, () -> enderChestItems, options, ADAPTER, node -> {
			visited.add(node.name);
			return true;
		});
		return visited;
	}

	@Test
	void visitsBreadthFirstAcrossNestingLevels() {
		TestNode deepBundle = bundle("b2", item("loom"));
		TestNode shulker = shulker("s1", deepBundle, item("stonecutter"));
		List<TestNode> roots = List.of(shulker, item("crafting_table"));

		List<String> visited = collectVisited(roots, List.of(), ContainerSearch.Options.ALL);

		assertEquals(List.of("s1", "crafting_table", "b2", "stonecutter", "loom"), visited);
	}

	@Test
	void respectsMaxDepth() {
		TestNode innerBundle = bundle("b2", item("grindstone"));
		TestNode outerShulker = shulker("s1", innerBundle, item("loom"));
		List<TestNode> roots = List.of(outerShulker, item("crafting_table"));

		List<String> depth1 = collectVisited(roots, List.of(), new ContainerSearch.Options(1, true, true, true, true));
		assertEquals(List.of("s1", "crafting_table", "b2", "loom"), depth1);

		List<String> depth2 = collectVisited(roots, List.of(), new ContainerSearch.Options(2, true, true, true, true));
		assertEquals(List.of("s1", "crafting_table", "b2", "loom", "grindstone"), depth2);
	}

	@Test
	void requiresCarriedEnderChestEvenNested() {
		List<TestNode> enderContents = List.of(shulker("ec_shulker", item("smithing_table")));

		List<String> withoutEnderChest = collectVisited(List.of(item("dirt")), enderContents, ContainerSearch.Options.ALL);
		assertFalse(withoutEnderChest.contains("smithing_table"));

		List<TestNode> nestedEnderChest = List.of(shulker("inv_shulker", enderChest("ec")));
		List<String> withNestedEnderChest = collectVisited(nestedEnderChest, enderContents, ContainerSearch.Options.ALL);
		assertTrue(withNestedEnderChest.contains("smithing_table"));
	}

	@Test
	void guardsAgainstEnderChestAndBundleCycles() {
		TestNode cyclicEnderChest = enderChest("ec_inside");
		List<TestNode> enderContents = List.of(cyclicEnderChest, shulker("ec_s", enderChest("ec_deep"), item("loom")));
		List<String> visited = collectVisited(List.of(enderChest("ec_root")), enderContents, ContainerSearch.Options.ALL);

		assertEquals(List.of("ec_root", "ec_inside", "ec_s", "ec_deep", "loom"), visited);

		TestNode cyclicBundle = bundle("b_cycle");
		cyclicBundle.children.add(cyclicBundle);
		cyclicBundle.children.add(item("cartography_table"));
		List<String> bundleVisited = collectVisited(List.of(cyclicBundle), List.of(), ContainerSearch.Options.ALL);
		assertEquals(List.of("b_cycle", "b_cycle", "cartography_table"), bundleVisited);
	}

	@Test
	void enforcesVanillaNestingRules() {
		TestNode illegalShulkerInShulker = shulker("s_outer", shulker("s_inner", item("hidden1")));
		TestNode illegalShulkerInBundle = bundle("b_outer", shulker("s_in_b", item("hidden2")));
		TestNode legalBundleInBundle = bundle("b1", bundle("b2", item("visible")));

		List<String> visited = collectVisited(
				List.of(illegalShulkerInShulker, illegalShulkerInBundle, legalBundleInBundle),
				List.of(),
				ContainerSearch.Options.ALL
		);

		assertFalse(visited.contains("hidden1"));
		assertFalse(visited.contains("hidden2"));
		assertTrue(visited.contains("visible"));
	}

	@Test
	void respectsSourceToggles() {
		TestNode bundle = bundle("b1", item("from_bundle"));
		TestNode shulker = shulker("s1", item("from_shulker"));
		TestNode ec = enderChest("ec1");
		List<TestNode> roots = List.of(item("direct"), bundle, shulker, ec);
		List<TestNode> ecItems = List.of(item("from_ec"));

		List<String> onlyContainers = collectVisited(roots, ecItems, new ContainerSearch.Options(0, false, true, false, true));
		assertFalse(onlyContainers.contains("direct"));
		assertTrue(onlyContainers.contains("from_bundle"));
		assertFalse(onlyContainers.contains("from_shulker"));
		assertTrue(onlyContainers.contains("from_ec"));
	}

	@Test
	void stopsEarlyWhenVisitorReturnsFalse() {
		List<String> visited = new ArrayList<>();
		List<TestNode> roots = List.of(item("first"), item("second"), shulker("s1", item("third")));
		ContainerSearch.search(roots, List::of, ContainerSearch.Options.ALL, ADAPTER, node -> {
			visited.add(node.name);
			return !node.name.equals("first");
		});
		assertEquals(List.of("first"), visited);
	}

	@Test
	void resolvesShallowestPathAcrossInventoryAndEnderChest() {
		TestNode deepBundle = bundle("b_deep", item("stone"));
		TestNode ecShulker = shulker("ec_shulker", item("dirt"), deepBundle);
		List<ContainerSearch.IndexedItem<TestNode>> roots = List.of(
				new ContainerSearch.IndexedItem<>(9, enderChest("ec")),
				new ContainerSearch.IndexedItem<>(10, shulker("inv_shulker", item("cobble"), item("oak_planks")))
		);
		List<ContainerSearch.IndexedItem<TestNode>> ecItems = List.of(
				new ContainerSearch.IndexedItem<>(4, ecShulker)
		);

		ContainerSearch.FoundPath[] oakPath = {null};
		ContainerSearch.searchPaths(roots, () -> ecItems, ContainerSearch.Options.ALL.nestedOnly(), ADAPTER, (node, path) -> {
			if (node.name.equals("oak_planks")) {
				oakPath[0] = path;
				return false;
			}
			return true;
		});
		assertEquals(
				new ContainerSearch.FoundPath(false, 10, List.of(new ContainerSearch.Step(ContainerSearch.Kind.SHULKER_BOX, 1))),
				oakPath[0]
		);

		ContainerSearch.FoundPath[] stonePath = {null};
		ContainerSearch.searchPaths(roots, () -> ecItems, ContainerSearch.Options.ALL.nestedOnly(), ADAPTER, (node, path) -> {
			if (node.name.equals("stone")) {
				stonePath[0] = path;
				return false;
			}
			return true;
		});
		assertEquals(
				new ContainerSearch.FoundPath(true, 4, List.of(
						new ContainerSearch.Step(ContainerSearch.Kind.SHULKER_BOX, 1),
						new ContainerSearch.Step(ContainerSearch.Kind.BUNDLE, 0)
				)),
				stonePath[0]
		);
	}

	@Test
	void nestedOnlySkipsRootsAndContinuesPastFilteredPaths() {
		List<ContainerSearch.IndexedItem<TestNode>> roots = List.of(
				new ContainerSearch.IndexedItem<>(0, item("oak_planks")),
				new ContainerSearch.IndexedItem<>(1, shulker("s_hotbar", item("oak_planks"))),
				new ContainerSearch.IndexedItem<>(10, item("oak_planks"))
		);

		List<ContainerSearch.FoundPath> nestedMatches = new ArrayList<>();
		ContainerSearch.searchPaths(roots, List::of, ContainerSearch.Options.ALL.nestedOnly(), ADAPTER, (node, path) -> {
			if (node.name.equals("oak_planks")) {
				nestedMatches.add(path);
			}
			return true;
		});
		assertEquals(
				List.of(new ContainerSearch.FoundPath(false, 1, List.of(new ContainerSearch.Step(ContainerSearch.Kind.SHULKER_BOX, 0)))),
				nestedMatches
		);

		// Simulate Auto-Refill filter: reject depth-0 hotbar (slot < 9), accept depth-0 main inv (slot >= 9) before depth-1.
		ContainerSearch.FoundPath[] refillMatch = {null};
		ContainerSearch.searchPaths(roots, List::of, ContainerSearch.Options.ALL, ADAPTER, (node, path) -> {
			if (node.name.equals("oak_planks") && (!path.steps().isEmpty() || path.rootSlot() >= 9)) {
				refillMatch[0] = path;
				return false;
			}
			return true;
		});
		assertEquals(new ContainerSearch.FoundPath(false, 10, List.of()), refillMatch[0]);
	}
}
