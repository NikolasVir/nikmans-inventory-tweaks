package dev.nikman.inventorytweaks.container;

import dev.nikman.inventorytweaks.container.ContainerInsert.Indicator;
import dev.nikman.inventorytweaks.container.ContainerPanelLayout.Rect;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.VirtualPanelSlot;
import dev.nikman.inventorytweaks.container.ContainerSearch.Kind;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI.HoveredTarget;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI.Panel;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI.ScreenPanels;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.TooltipDisplay;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Renders floating hover previews, stacked pinned panels, slot highlights, indicators, and tooltips
 * for {@link InInventoryContainerUI}.
 */
final class ContainerPanelRenderer {
	static final int ENDER_FRAME_TINT = 0xFF2B4349;

	private static final Identifier SHULKER_GUI_TEXTURE =
			Identifier.withDefaultNamespace("textures/gui/container/shulker_box.png");
	private static final Identifier END_PORTAL_TEXTURE =
			Identifier.withDefaultNamespace("textures/entity/end_portal/end_portal.png");
	private static final Identifier SLOT_HIGHLIGHT_BACK_SPRITE =
			Identifier.withDefaultNamespace("container/slot_highlight_back");
	private static final Identifier SLOT_HIGHLIGHT_FRONT_SPRITE =
			Identifier.withDefaultNamespace("container/slot_highlight_front");

	private static final int LIGHT_TITLE_COLOR = 0xFFE8EEF0;
	private static final int DARK_TITLE_COLOR = 0xFF404040;
	private static final int QUICK_CRAFT_HIGHLIGHT = -2130706433;

	private ContainerPanelRenderer() {
	}

	static void renderAll(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			GuiGraphicsExtractor graphics,
			Font font,
			Player player,
			int mouseX,
			int mouseY
	) {
		ItemStack carried = screen.getMenu().getCarried();

		// Render pinned stack bottom-to-top, each on its own stratum above base screen & lower panels.
		for (int i = 0; i < state.pinnedStack.size(); i++) {
			Panel panel = state.pinnedStack.get(i);
			boolean isTopmost = (i == state.pinnedStack.size() - 1);
			int hoveredPanelSlot = isTopmost ? ContainerPanelLayout.slotIndexAt(panel.rect(), mouseX, mouseY) : -1;

			graphics.nextStratum();
			renderPanel(screen, graphics, font, player, panel, hoveredPanelSlot, isTopmost, state, carried);
		}

		// Render floating unpinned hover preview on top of pinned stack (when cursor is empty).
		if (state.hoverPreview != null) {
			graphics.nextStratum();
			renderPanel(screen, graphics, font, player, state.hoverPreview, -1, false, state, ItemStack.EMPTY);
		}
	}

	static boolean extractTooltip(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			GuiGraphicsExtractor graphics,
			Minecraft client,
			Player player,
			int mouseX,
			int mouseY,
			@Nullable KeyMapping pinContainerKey,
			boolean canPin
	) {
		// When a floating container preview UI is showing, suppress the redundant vanilla container item list
		// and show a compact hotkey hint tooltip (plus any non-container lore if present).
		if (state.hoverPreview != null) {
			HoveredTarget target = InInventoryContainerUI.findHoveredPinnableContainer(screen, state, player, mouseX, mouseY);
			List<Component> tooltipLines = new ArrayList<>();
			Identifier style = null;
			if (target != null && !target.stack().isEmpty()) {
				ItemStack copy = target.stack().copy();
				TooltipDisplay display = copy.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT);
				copy.set(DataComponents.TOOLTIP_DISPLAY, display.withHidden(DataComponents.CONTAINER, true));
				List<Component> stripped = Screen.getTooltipFromItem(client, copy);
				if (stripped.size() > 1) {
					tooltipLines.addAll(stripped);
				}
				style = copy.get(DataComponents.TOOLTIP_STYLE);
			}
			if (canPin && pinContainerKey != null && !pinContainerKey.isUnbound()) {
				Component keyName = pinContainerKey.getTranslatedKeyMessage().copy().withStyle(ChatFormatting.YELLOW);
				tooltipLines.add(Component.translatable("tooltip.nikmans-inventory-tweaks.pin_hint", keyName)
						.withStyle(ChatFormatting.GRAY));
			}
			if (!tooltipLines.isEmpty()) {
				List<FormattedCharSequence> ordered = tooltipLines.stream().map(Component::getVisualOrderText).toList();
				graphics.setTooltipForNextFrame(
						client.font,
						ordered,
						Optional.empty(),
						DefaultTooltipPositioner.INSTANCE,
						mouseX,
						mouseY,
						true,
						style
				);
			}
			return true;
		}

		if (state.pinnedStack.isEmpty() || !InInventoryContainerUI.isOverPinnedPanel(screen, mouseX, mouseY)) {
			return false;
		}

		Panel top = state.pinnedStack.getLast();
		if (top.rect().contains(mouseX, mouseY)) {
			int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect(), mouseX, mouseY);
			if (slotIdx >= 0) {
				Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator(), false);
				if (container != null) {
					ItemStack item = container.getItem(slotIdx);
					if (!item.isEmpty() && (screen.getMenu().getCarried().isEmpty() || showTooltipWithItemInHand(item))) {
						List<FormattedCharSequence> ordered = Screen.getTooltipFromItem(client, item)
								.stream()
								.map(Component::getVisualOrderText)
								.toList();
						graphics.setTooltipForNextFrame(
								client.font,
								ordered,
								item.getTooltipImage(),
								DefaultTooltipPositioner.INSTANCE,
								mouseX,
								mouseY,
								true,
								item.get(DataComponents.TOOLTIP_STYLE)
						);
					}
				}
			}
		}
		// Always suppress underlying base screen tooltip while cursor is over any pinned panel.
		return true;
	}

	private static boolean showTooltipWithItemInHand(ItemStack item) {
		return item.getTooltipImage()
				.map(ClientTooltipComponent::create)
				.map(ClientTooltipComponent::showTooltipWithItemInHand)
				.orElse(false);
	}

	private static void renderPanel(
			AbstractContainerScreen<?> screen,
			GuiGraphicsExtractor graphics,
			Font font,
			Player player,
			Panel panel,
			int hoveredSlotIdx,
			boolean isTopmostPinned,
			ScreenPanels state,
			ItemStack carried
	) {
		Container container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator(), false);
		if (container == null) {
			return;
		}

		Rect rect = panel.rect();
		int x = rect.x();
		int y = rect.y();

		if (panel.isEnderChest()) {
			drawEnderChestBackground(graphics, x, y);
		} else {
			drawShulkerBackground(graphics, x, y, panel.tintColor());
		}

		int titleColor = panel.isEnderChest() || ContainerPanelLayout.isDarkColor(panel.tintColor()) ? LIGHT_TITLE_COLOR : DARK_TITLE_COLOR;
		graphics.text(font, panel.title(), x + ContainerPanelLayout.TITLE_X, y + ContainerPanelLayout.TITLE_Y, titleColor, false);

		if (hoveredSlotIdx >= 0) {
			int sx = ContainerPanelLayout.slotScreenX(rect, hoveredSlotIdx);
			int sy = ContainerPanelLayout.slotScreenY(rect, hoveredSlotIdx);
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_HIGHLIGHT_BACK_SPRITE, sx - 4, sy - 4, 24, 24);
		}

		boolean showQuickCraft = isTopmostPinned
				&& state.quickCrafting
				&& !carried.isEmpty()
				&& state.quickCraftSlots.size() > 1;
		List<VirtualPanelSlot> virtualSlots = isTopmostPinned
				? ContainerPanelProtocol.createPanelSlots(container, panel.locator(), !panel.isEnderChest())
				: null;

		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			int sx = ContainerPanelLayout.slotScreenX(rect, i);
			int sy = ContainerPanelLayout.slotScreenY(rect, i);
			ItemStack stack = container.getItem(i);
			String countOverride = null;
			boolean quickCraftOverlay = false;

			if (showQuickCraft && state.quickCraftSlots.contains(i) && virtualSlots != null) {
				VirtualPanelSlot vSlot = virtualSlots.get(i);
				if (AbstractContainerMenu.canItemQuickReplace(vSlot, carried, true) && vSlot.mayPlace(carried)) {
					quickCraftOverlay = true;
					int maxSize = Math.min(carried.getMaxStackSize(), vSlot.getMaxStackSize(carried));
					int carry = stack.isEmpty() ? 0 : stack.getCount();
					int add = AbstractContainerMenu.getQuickCraftPlaceCount(state.quickCraftSlots.size(), state.quickCraftType, carried);
					int newCount = add + carry;
					if (newCount > maxSize) {
						newCount = maxSize;
						countOverride = ChatFormatting.YELLOW.toString() + maxSize;
					}
					stack = carried.copyWithCount(newCount);
				}
			}

			if (quickCraftOverlay) {
				graphics.fill(sx, sy, sx + 16, sy + 16, QUICK_CRAFT_HIGHLIGHT);
			}
			if (!stack.isEmpty()) {
				graphics.item(stack, sx, sy, sx + sy * ContainerPanelLayout.PANEL_WIDTH);
				graphics.itemDecorations(font, stack, sx, sy, countOverride);
			}

			// Feature #6 held-item indicator square on real containers inside pinned panels.
			if (isTopmostPinned && !quickCraftOverlay && !carried.isEmpty() && !stack.isEmpty() && ClientNetworking.isServerModPresent()) {
				Kind childKind = ContainerInsert.containerKindForInsert(stack);
				if (childKind != null && !ContainerInsert.isSameEnderChestPair(stack, carried)) {
					Indicator indicator = ContainerInsert.evaluateIndicator(player, stack, carried);
					ContainerIndicatorOverlay.drawIndicatorSquare(graphics, sx, sy, indicator);
				}
			}
		}

		if (hoveredSlotIdx >= 0) {
			int sx = ContainerPanelLayout.slotScreenX(rect, hoveredSlotIdx);
			int sy = ContainerPanelLayout.slotScreenY(rect, hoveredSlotIdx);
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_HIGHLIGHT_FRONT_SPRITE, sx - 4, sy - 4, 24, 24);
		}
	}

	private static void drawShulkerBackground(GuiGraphicsExtractor graphics, int x, int y, int tintColor) {
		graphics.blit(
				RenderPipelines.GUI_TEXTURED, SHULKER_GUI_TEXTURE,
				x, y, 0.0F, 0.0F,
				ContainerPanelLayout.PANEL_WIDTH, ContainerPanelLayout.TOP_SLICE_HEIGHT,
				256, 256, tintColor
		);
		graphics.blit(
				RenderPipelines.GUI_TEXTURED, SHULKER_GUI_TEXTURE,
				x, y + ContainerPanelLayout.TOP_SLICE_HEIGHT, 0.0F, ContainerPanelLayout.BOTTOM_SLICE_V,
				ContainerPanelLayout.PANEL_WIDTH, ContainerPanelLayout.BOTTOM_SLICE_HEIGHT,
				256, 256, tintColor
		);
	}

	private static void drawEnderChestBackground(GuiGraphicsExtractor graphics, int x, int y) {
		drawShulkerBackground(graphics, x, y, ENDER_FRAME_TINT);

		// Subtle animated End Portal parallax shimmer clipped inside the panel frame.
		long ms = Util.getMillis();
		float drift1X = (float) ((ms * 0.008) % 256.0);
		float drift1Y = (float) ((ms * 0.005) % 256.0);
		float drift2X = (float) ((256.0 - (ms * 0.013) % 256.0) % 256.0);
		float drift2Y = (float) ((ms * 0.009) % 256.0);

		graphics.enableScissor(x + 4, y + 4, x + ContainerPanelLayout.PANEL_WIDTH - 4, y + ContainerPanelLayout.PANEL_HEIGHT - 4);
		graphics.blit(
				RenderPipelines.GUI_TEXTURED, END_PORTAL_TEXTURE,
				x + 4, y + 4, drift1X, drift1Y,
				ContainerPanelLayout.PANEL_WIDTH - 8, ContainerPanelLayout.PANEL_HEIGHT - 8,
				256, 256, 0x3638B8A8
		);
		graphics.blit(
				RenderPipelines.GUI_TEXTURED, END_PORTAL_TEXTURE,
				x + 4, y + 4, drift2X, drift2Y,
				ContainerPanelLayout.PANEL_WIDTH - 8, ContainerPanelLayout.PANEL_HEIGHT - 8,
				256, 256, 0x269060E0
		);
		graphics.disableScissor();

		// Re-draw crisp slot grid slice gently tinted so all 27 slot wells remain clearly defined.
		graphics.blit(
				RenderPipelines.GUI_TEXTURED, SHULKER_GUI_TEXTURE,
				x + 7, y + 17, 7.0F, 17.0F,
				162, 54,
				256, 256, 0xC83A5E66
		);
	}
}
