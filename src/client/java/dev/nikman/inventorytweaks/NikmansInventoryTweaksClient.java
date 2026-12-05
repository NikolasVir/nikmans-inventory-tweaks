package dev.nikman.inventorytweaks;

import dev.nikman.inventorytweaks.config.ModConfig;
import net.fabricmc.api.ClientModInitializer;

public class NikmansInventoryTweaksClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ModConfig.load();
	}
}
