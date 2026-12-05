package dev.nikman.inventorytweaks;

import dev.nikman.inventorytweaks.network.ModNetworking;
import dev.nikman.inventorytweaks.refill.AutoRefill;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NikmansInventoryTweaks implements ModInitializer {
	public static final String MOD_ID = "nikmans-inventory-tweaks";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		AutoRefill.register();
		ModNetworking.register();
		PortableWorkstation.registerUseHandler();
		LOGGER.info("Initialized {}", MOD_ID);
	}
}
