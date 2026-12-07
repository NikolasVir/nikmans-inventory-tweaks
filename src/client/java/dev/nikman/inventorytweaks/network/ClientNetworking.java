package dev.nikman.inventorytweaks.network;

import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.ContainerLocator;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.inventory.ContainerInput;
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

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> syncSearchOptions());
	}

	public static boolean isServerModPresent() {
		return ClientPlayNetworking.canSend(ModNetworking.OpenWorkstationPayload.TYPE);
	}

	public static void requestOpenWorkstation(PortableWorkstation workstation) {
		sendIfSupported(new ModNetworking.OpenWorkstationPayload(workstation));
	}

	public static void syncSearchOptions() {
		if (Minecraft.getInstance() != null) {
			sendIfSupported(new ModNetworking.SyncSearchOptionsPayload(ModConfig.get().toSearchOptions()));
		}
	}

	public static void sendPinnedContainerClick(
			int containerId,
			ContainerLocator locator,
			int panelSlotIndex,
			int buttonNum,
			ContainerInput containerInput
	) {
		sendIfSupported(new ModNetworking.PinnedContainerClickPayload(
				containerId, locator, panelSlotIndex, buttonNum, containerInput
		));
	}

	public static void sendPinnedContainerQuickCraft(
			int containerId,
			ContainerLocator locator,
			int quickCraftType,
			List<Integer> panelSlots
	) {
		sendIfSupported(new ModNetworking.PinnedContainerQuickCraftPayload(
				containerId, locator, quickCraftType, panelSlots
		));
	}

	public static void sendPinnedBundleSelect(
			int containerId,
			ContainerLocator locator,
			int panelSlotIndex,
			int selectedItemIndex
	) {
		sendIfSupported(new ModNetworking.PinnedBundleSelectPayload(
				containerId, locator, panelSlotIndex, selectedItemIndex
		));
	}

	private static void sendIfSupported(CustomPacketPayload payload) {
		if (ClientPlayNetworking.canSend(payload.type())) {
			ClientPlayNetworking.send(payload);
		}
	}
}
