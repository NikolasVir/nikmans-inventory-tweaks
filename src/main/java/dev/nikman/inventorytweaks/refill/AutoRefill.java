package dev.nikman.inventorytweaks.refill;

import dev.nikman.inventorytweaks.container.ContainerSearch;
import dev.nikman.inventorytweaks.network.ModNetworking;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class AutoRefill {
	private static final Predicate<ContainerSearch.FoundPath> REFILL_PATH_FILTER = path ->
			path.fromEnderChest()
					|| !path.steps().isEmpty()
					|| (path.rootSlot() >= Inventory.SELECTION_SIZE && path.rootSlot() < Inventory.INVENTORY_SIZE);

	private static final Map<UUID, HandSnapshot> SNAPSHOTS = new ConcurrentHashMap<>();

	private AutoRefill() {
	}

	private record HandSnapshot(int selectedSlot, @Nullable Item mainHandItem, @Nullable Item offhandItem) {
		static HandSnapshot capture(ServerPlayer player) {
			ItemStack main = player.getMainHandItem();
			ItemStack off = player.getOffhandItem();
			return new HandSnapshot(
					player.getInventory().getSelectedSlot(),
					main.isEmpty() ? null : main.getItem(),
					off.isEmpty() ? null : off.getItem()
			);
		}
	}

	public static void register() {
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> syncSnapshot(handler.player));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> SNAPSHOTS.remove(handler.player.getUUID()));
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> syncSnapshot(newPlayer));

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				tickPlayer(player);
			}
		});
	}

	public static void syncSnapshot(ServerPlayer player) {
		SNAPSHOTS.put(player.getUUID(), HandSnapshot.capture(player));
	}

	private static void tickPlayer(ServerPlayer player) {
		if (!player.isAlive()
				|| player.hasInfiniteMaterials()
				|| player.isSpectator()
				|| player.containerMenu != player.inventoryMenu) {
			syncSnapshot(player);
			return;
		}

		HandSnapshot previous = SNAPSHOTS.get(player.getUUID());
		int selectedSlot = player.getInventory().getSelectedSlot();
		if (previous == null || previous.selectedSlot() != selectedSlot) {
			syncSnapshot(player);
			return;
		}

		boolean refilled = false;
		if (previous.mainHandItem() != null && player.getMainHandItem().isEmpty()) {
			refilled |= tryRefillSlot(player, selectedSlot, previous.mainHandItem());
		}
		if (previous.offhandItem() != null && player.getOffhandItem().isEmpty()) {
			refilled |= tryRefillSlot(player, Inventory.SLOT_OFFHAND, previous.offhandItem());
		}

		if (refilled) {
			player.inventoryMenu.broadcastChanges();
		}
		syncSnapshot(player);
	}

	private static boolean tryRefillSlot(ServerPlayer player, int targetSlot, Item depletedItem) {
		ContainerSearch.Options options = ModNetworking.searchOptionsFor(player);
		ItemStack replacement = ContainerSearch.extractFirst(
				player,
				options,
				stack -> stack.is(depletedItem),
				REFILL_PATH_FILTER,
				null
		);
		if (replacement.isEmpty()) {
			return false;
		}
		player.getInventory().setItem(targetSlot, replacement);
		return true;
	}
}
