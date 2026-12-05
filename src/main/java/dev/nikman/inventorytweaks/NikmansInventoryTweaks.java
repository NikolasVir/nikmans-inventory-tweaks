package dev.nikman.inventorytweaks;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NikmansInventoryTweaks implements ModInitializer {
	public static final String MOD_ID = "nikmans-inventory-tweaks";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Initialized {}", MOD_ID);
	}
}
