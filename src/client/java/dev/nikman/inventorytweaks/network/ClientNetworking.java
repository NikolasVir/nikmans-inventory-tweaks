package dev.nikman.inventorytweaks.network;

import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;

import java.util.List;

public final class ClientNetworking {
	private ClientNetworking() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(ModNetworking.SyncEnderChestPayload.TYPE, (payload, context) -> {
			PlayerEnderChestContainer enderChest = context.player().getEnderChestInventory();
			List<ItemStack> items = payload.items();
			int size = enderChest.getContainerSize();
			for (int i = 0; i < size; i++) {
				enderChest.setItem(i, i < items.size() ? items.get(i) : ItemStack.EMPTY);
			}
		});
	}

	public static boolean isServerModPresent() {
		return ClientPlayNetworking.canSend(ModNetworking.OpenWorkstationPayload.TYPE);
	}

	public static void requestOpenWorkstation(PortableWorkstation workstation) {
		if (isServerModPresent()) {
			ClientPlayNetworking.send(new ModNetworking.OpenWorkstationPayload(workstation));
		}
	}
}
