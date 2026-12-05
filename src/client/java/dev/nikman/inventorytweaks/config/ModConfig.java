package dev.nikman.inventorytweaks.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.nikman.inventorytweaks.NikmansInventoryTweaks;
import dev.nikman.inventorytweaks.container.ContainerSearch;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ModConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = FabricLoader.getInstance()
			.getConfigDir()
			.resolve(NikmansInventoryTweaks.MOD_ID + ".json");

	private static ModConfig instance = new ModConfig();

	public boolean invertScrollDirection = false;
	public boolean inventoryWorkstations = false;
	public int maxContainerDepth = 0;
	public boolean sourceInventory = true;
	public boolean sourceBundles = true;
	public boolean sourceShulkerBoxes = true;
	public boolean sourceEnderChest = true;

	public static ModConfig get() {
		return instance;
	}

	public static void load() {
		if (!Files.exists(CONFIG_PATH)) {
			instance = new ModConfig();
			save();
			return;
		}
		try {
			ModConfig loaded = GSON.fromJson(Files.readString(CONFIG_PATH), ModConfig.class);
			instance = loaded != null ? loaded : new ModConfig();
			instance.sanitize();
		} catch (IOException | JsonParseException e) {
			NikmansInventoryTweaks.LOGGER.warn("Failed to load config, using defaults", e);
			instance = new ModConfig();
		}
	}

	public static void save() {
		instance.sanitize();
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			Files.writeString(CONFIG_PATH, GSON.toJson(instance));
		} catch (IOException e) {
			NikmansInventoryTweaks.LOGGER.error("Failed to save config", e);
		}
		ClientNetworking.syncSearchOptions();
	}

	public ContainerSearch.Options toSearchOptions() {
		return new ContainerSearch.Options(
				this.maxContainerDepth,
				this.sourceInventory,
				this.sourceBundles,
				this.sourceShulkerBoxes,
				this.sourceEnderChest
		);
	}

	private void sanitize() {
		if (maxContainerDepth < 0) {
			maxContainerDepth = 0;
		}
	}
}
