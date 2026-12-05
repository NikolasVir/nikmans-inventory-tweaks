package dev.nikman.inventorytweaks.pickblock;

import dev.nikman.inventorytweaks.container.ContainerSearch;
import dev.nikman.inventorytweaks.network.ModNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class RecursivePickBlock {
	private RecursivePickBlock() {
	}

	public static boolean tryPickFromNestedContainers(ServerPlayer player, ItemStack target) {
		if (target.isEmpty() || player.hasInfiniteMaterials() || player.isSpectator() || !player.isAlive()) {
			return false;
		}

		Inventory inventory = player.getInventory();
		ContainerSearch.Options nestedOptions = ModNetworking.searchOptionsFor(player).nestedOnly();
		Item targetItem = target.getItem();

		int targetHotbarSlot = inventory.getSuitableHotbarSlot();
		ItemStack displaced = inventory.getItem(targetHotbarSlot);

		if (displaced.isEmpty()) {
			ItemStack extracted = ContainerSearch.extractFirst(player, nestedOptions, stack -> stack.is(targetItem), path -> true, null);
			if (extracted.isEmpty()) {
				return false;
			}
			inventory.setSelectedSlot(targetHotbarSlot);
			inventory.setItem(targetHotbarSlot, extracted);
			return true;
		}

		int freeSlot = inventory.getFreeSlot();
		if (freeSlot != -1) {
			// Extract first so if targetHotbarSlot itself holds the container, we move its updated copy to freeSlot.
			ItemStack extracted = ContainerSearch.extractFirst(player, nestedOptions, stack -> stack.is(targetItem), path -> true, null);
			if (extracted.isEmpty()) {
				return false;
			}
			ItemStack updatedDisplaced = inventory.getItem(targetHotbarSlot);
			inventory.setItem(freeSlot, updatedDisplaced);
			inventory.setSelectedSlot(targetHotbarSlot);
			inventory.setItem(targetHotbarSlot, extracted);
			return true;
		}

		// Entire 36-slot inventory is full: atomically swap displaced hotbar item into the vacated container slot/bundle.
		for (int offset = 0; offset < Inventory.SELECTION_SIZE; offset++) {
			int hotbarSlot = (targetHotbarSlot + offset) % Inventory.SELECTION_SIZE;
			ItemStack candidateDisplaced = inventory.getItem(hotbarSlot);
			ItemStack extracted = ContainerSearch.extractFirst(
					player,
					nestedOptions,
					stack -> stack.is(targetItem),
					path -> path.fromEnderChest() || path.rootSlot() != hotbarSlot,
					candidateDisplaced
			);
			if (!extracted.isEmpty()) {
				inventory.setSelectedSlot(hotbarSlot);
				inventory.setItem(hotbarSlot, extracted);
				return true;
			}
		}

		return false;
	}
}
