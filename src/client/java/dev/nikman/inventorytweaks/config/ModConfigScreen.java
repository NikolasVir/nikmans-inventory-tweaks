package dev.nikman.inventorytweaks.config;

import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class ModConfigScreen {
	private ModConfigScreen() {
	}

	public static Screen create(Screen parent) {
		ModConfig config = ModConfig.get();
		ConfigBuilder builder = ConfigBuilder.create()
				.setParentScreen(parent)
				.setTitle(Component.translatable("config.nikmans-inventory-tweaks.title"))
				.setSavingRunnable(ModConfig::save);

		ConfigEntryBuilder entries = builder.entryBuilder();

		ConfigCategory general = builder.getOrCreateCategory(
				Component.translatable("config.nikmans-inventory-tweaks.category.general"));
		general.addEntry(entries.startBooleanToggle(
						Component.translatable("config.nikmans-inventory-tweaks.option.invertScrollDirection"),
						config.invertScrollDirection)
				.setDefaultValue(false)
				.setTooltip(Component.translatable("config.nikmans-inventory-tweaks.option.invertScrollDirection.tooltip"))
				.setSaveConsumer(v -> config.invertScrollDirection = v)
				.build());
		general.addEntry(entries.startBooleanToggle(
						Component.translatable("config.nikmans-inventory-tweaks.option.inventoryWorkstations"),
						config.inventoryWorkstations)
				.setDefaultValue(false)
				.setTooltip(Component.translatable("config.nikmans-inventory-tweaks.option.inventoryWorkstations.tooltip"))
				.setSaveConsumer(v -> config.inventoryWorkstations = v)
				.build());

		ConfigCategory containers = builder.getOrCreateCategory(
				Component.translatable("config.nikmans-inventory-tweaks.category.containers"));
		containers.addEntry(entries.startIntField(
						Component.translatable("config.nikmans-inventory-tweaks.option.maxContainerDepth"),
						config.maxContainerDepth)
				.setDefaultValue(0)
				.setMin(0)
				.setTooltip(Component.translatable("config.nikmans-inventory-tweaks.option.maxContainerDepth.tooltip"))
				.setSaveConsumer(v -> config.maxContainerDepth = v)
				.build());
		containers.addEntry(entries.startBooleanToggle(
						Component.translatable("config.nikmans-inventory-tweaks.option.sourceInventory"),
						config.sourceInventory)
				.setDefaultValue(true)
				.setSaveConsumer(v -> config.sourceInventory = v)
				.build());
		containers.addEntry(entries.startBooleanToggle(
						Component.translatable("config.nikmans-inventory-tweaks.option.sourceBundles"),
						config.sourceBundles)
				.setDefaultValue(true)
				.setSaveConsumer(v -> config.sourceBundles = v)
				.build());
		containers.addEntry(entries.startBooleanToggle(
						Component.translatable("config.nikmans-inventory-tweaks.option.sourceShulkerBoxes"),
						config.sourceShulkerBoxes)
				.setDefaultValue(true)
				.setSaveConsumer(v -> config.sourceShulkerBoxes = v)
				.build());
		containers.addEntry(entries.startBooleanToggle(
						Component.translatable("config.nikmans-inventory-tweaks.option.sourceEnderChest"),
						config.sourceEnderChest)
				.setDefaultValue(true)
				.setSaveConsumer(v -> config.sourceEnderChest = v)
				.build());

		return builder.build();
	}
}
