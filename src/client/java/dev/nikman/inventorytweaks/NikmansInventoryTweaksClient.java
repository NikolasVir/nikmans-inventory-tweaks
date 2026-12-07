package dev.nikman.inventorytweaks;

import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.container.ContainerIndicatorOverlay;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.transfer.QuickItemTransfer;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip;
import net.fabricmc.api.ClientModInitializer;

public class NikmansInventoryTweaksClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ModConfig.load();
		ClientNetworking.register();
		WorkstationStrip.register();
		InInventoryContainerUI.register();
		ContainerIndicatorOverlay.register();
		InventorySorter.register();
		QuickItemTransfer.register();
	}
}
