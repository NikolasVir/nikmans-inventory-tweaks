package dev.nikman.inventorytweaks.container;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.container.ContainerInsert.Indicator;
import dev.nikman.inventorytweaks.container.ContainerPanelLayout.Rect;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.ContainerLocator;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.TargetType;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.VirtualPanelContainer;
import dev.nikman.inventorytweaks.container.ContainerPanelProtocol.VirtualPanelSlot;
import dev.nikman.inventorytweaks.container.ContainerSearch.Kind;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner.Click;
import dev.nikman.inventorytweaks.sort.InventorySortPlanner.SlotEntry;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.sort.InventorySorter.ScreenAccess;
import dev.nikman.inventorytweaks.transfer.QuickItemTransfer;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner;
import dev.nikman.inventorytweaks.transfer.QuickTransferPlanner.Direction;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip.ContainerPos;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ScrollWheelHandler;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.joml.Vector2i;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * In-Inventory Container UI for Shulker Boxes and Ender Chests:
 * - Floating chest-style hover preview alongside the vanilla tooltip (Shulker color tint / End Portal style).
 * - Client-only preview fallback when the mod is absent on the server.
 * - Configurable Alt keybind to pin/stack floating UIs for full vanilla + mod interactions (recursive nesting).
 */
public final class InInventoryContainerUI {
	private static final Identifier SHULKER_GUI_TEXTURE =
			Identifier.withDefaultNamespace("textures/gui/container/shulker_box.png");
	private static final Identifier END_PORTAL_TEXTURE =
			Identifier.withDefaultNamespace("textures/entity/end_portal/end_portal.png");
	private static final Identifier SLOT_HIGHLIGHT_BACK_SPRITE =
			Identifier.withDefaultNamespace("container/slot_highlight_back");
	private static final Identifier SLOT_HIGHLIGHT_FRONT_SPRITE =
			Identifier.withDefaultNamespace("container/slot_highlight_front");

	private static final int ENDER_FRAME_TINT = 0xFF2B4349;
	private static final int LIGHT_TITLE_COLOR = 0xFFE8EEF0;
	private static final int DARK_TITLE_COLOR = 0xFF404040;
	private static final int QUICK_CRAFT_HIGHLIGHT = -2130706433;
	private static final long DOUBLE_CLICK_MS = 250L;

	private static final Map<Screen, ScreenPanels> SESSIONS = new WeakHashMap<>();

	private static @Nullable KeyMapping pinContainerKey;

	private InInventoryContainerUI() {
	}

	public static KeyMapping pinContainerKey() {
		if (pinContainerKey == null) {
			throw new IllegalStateException("InInventoryContainerUI.register() not called yet");
		}
		return pinContainerKey;
	}

	public static void register() {
		pinContainerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nikmans-inventory-tweaks.pin_container",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_LALT,
				InventorySorter.KEY_CATEGORY
		));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}

			ScreenPanels state = new ScreenPanels();
			SESSIONS.put(screen, state);

			ScreenEvents.remove(screen).register(SESSIONS::remove);

			ScreenEvents.afterTick(screen).register(s -> validatePinnedStack(containerScreen, state));

			ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) ->
					onAllowKeyPress(containerScreen, state, event));

			ScreenKeyboardEvents.afterKeyRelease(screen).register((s, event) -> {
				if (matchesPinKey(event)) {
					state.pinKeyHeld = false;
				}
			});

			ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
					onAllowMouseClick(containerScreen, state, event));

			ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) ->
					onAllowMouseDrag(containerScreen, state, event));

			ScreenMouseEvents.allowMouseRelease(screen).register((s, event) ->
					onAllowMouseRelease(containerScreen, state, event));

			ScreenMouseEvents.allowMouseScroll(screen).register((s, mouseX, mouseY, scrollX, scrollY) ->
					onAllowMouseScroll(containerScreen, state, mouseX, mouseY, scrollX, scrollY));
		});
	}

	// ---- Public inspection helpers (also used by AbstractContainerScreenMixin & tests) ----

	public static int getPinnedCount(AbstractContainerScreen<?> screen) {
		ScreenPanels state = SESSIONS.get(screen);
		return state != null ? state.pinnedStack.size() : 0;
	}

	public static @Nullable Rect getTopPinnedRect(AbstractContainerScreen<?> screen) {
		ScreenPanels state = SESSIONS.get(screen);
		if (state == null || state.pinnedStack.isEmpty()) {
			return null;
		}
		return state.pinnedStack.getLast().rect;
	}

	public static @Nullable Rect getPreviewRect(AbstractContainerScreen<?> screen) {
		ScreenPanels state = SESSIONS.get(screen);
		return state != null && state.hoverPreview != null ? state.hoverPreview.rect : null;
	}

	public static boolean isOverPinnedPanel(AbstractContainerScreen<?> screen, double x, double y) {
		ScreenPanels state = SESSIONS.get(screen);
		if (state == null || state.pinnedStack.isEmpty()) {
			return false;
		}
		for (PinnedPanel panel : state.pinnedStack) {
			if (panel.rect.contains(x, y)) {
				return true;
			}
		}
		return false;
	}

	public static void renderPanels(
			AbstractContainerScreen<?> screen,
			GuiGraphicsExtractor graphics,
			int mouseX,
			int mouseY
	) {
		ScreenPanels state = SESSIONS.get(screen);
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (state == null || player == null) {
			return;
		}

		validatePinnedStack(screen, state);
		updateHoverPreview(screen, state, player, mouseX, mouseY);

		Font font = client.font;
		ItemStack carried = screen.getMenu().getCarried();

		// Render pinned stack bottom-to-top, each on its own stratum above base screen & lower panels.
		for (int i = 0; i < state.pinnedStack.size(); i++) {
			PinnedPanel panel = state.pinnedStack.get(i);
			boolean isTopmost = (i == state.pinnedStack.size() - 1);
			int hoveredPanelSlot = isTopmost ? ContainerPanelLayout.slotIndexAt(panel.rect, mouseX, mouseY) : -1;

			graphics.nextStratum();
			renderPanel(screen, graphics, font, player, panel.locator, panel.rect, panel.title, panel.tintColor,
					panel.isEnderChest, hoveredPanelSlot, isTopmost, state, carried);
		}

		// Render floating unpinned hover preview on top of pinned stack (when cursor is empty).
		if (state.hoverPreview != null) {
			PreviewPanel preview = state.hoverPreview;
			graphics.nextStratum();
			renderPanel(screen, graphics, font, player, preview.locator, preview.rect, preview.title, preview.tintColor,
					preview.isEnderChest, -1, false, state, ItemStack.EMPTY);
		}
	}

	public static boolean extractTooltip(
			AbstractContainerScreen<?> screen,
			GuiGraphicsExtractor graphics,
			int mouseX,
			int mouseY
	) {
		ScreenPanels state = SESSIONS.get(screen);
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (state == null || player == null) {
			return false;
		}

		// When a floating container preview UI is showing, suppress the redundant vanilla container item list
		// and show a compact hotkey hint tooltip (plus any non-container lore if present).
		if (state.hoverPreview != null) {
			HoveredTarget target = findHoveredPinnableContainer(screen, state, player, mouseX, mouseY);
			List<Component> tooltipLines = new ArrayList<>();
			Identifier style = null;
			if (target != null && !target.stack.isEmpty()) {
				ItemStack copy = target.stack.copy();
				TooltipDisplay display = copy.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT);
				copy.set(DataComponents.TOOLTIP_DISPLAY, display.withHidden(DataComponents.CONTAINER, true));
				List<Component> stripped = Screen.getTooltipFromItem(client, copy);
				if (stripped.size() > 1) {
					tooltipLines.addAll(stripped);
				}
				style = copy.get(DataComponents.TOOLTIP_STYLE);
			}
			if (canPinOnScreen(screen) && pinContainerKey != null && !pinContainerKey.isUnbound()) {
				Component keyName = pinContainerKey.getTranslatedKeyMessage().copy().withStyle(ChatFormatting.YELLOW);
				tooltipLines.add(Component.translatable("tooltip.nikmans-inventory-tweaks.pin_hint", keyName)
						.withStyle(ChatFormatting.GRAY));
			}
			if (!tooltipLines.isEmpty()) {
				List<FormattedCharSequence> ordered = tooltipLines.stream().map(Component::getVisualOrderText).toList();
				graphics.setTooltipForNextFrame(
						client.font,
						ordered,
						java.util.Optional.empty(),
						DefaultTooltipPositioner.INSTANCE,
						mouseX,
						mouseY,
						true,
						style
				);
			}
			return true;
		}

		if (state.pinnedStack.isEmpty() || !isOverPinnedPanel(screen, mouseX, mouseY)) {
			return false;
		}

		PinnedPanel top = state.pinnedStack.getLast();
		if (top.rect.contains(mouseX, mouseY)) {
			int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, mouseX, mouseY);
			if (slotIdx >= 0) {
				VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator, false);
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

	// ---- Rendering internals ----

	private static void renderPanel(
			AbstractContainerScreen<?> screen,
			GuiGraphicsExtractor graphics,
			Font font,
			Player player,
			ContainerLocator locator,
			Rect rect,
			Component title,
			int tintColor,
			boolean isEnderChest,
			int hoveredSlotIdx,
			boolean isTopmostPinned,
			ScreenPanels state,
			ItemStack carried
	) {
		VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), locator, false);
		if (container == null) {
			return;
		}

		int x = rect.x();
		int y = rect.y();

		if (isEnderChest) {
			drawEnderChestBackground(graphics, x, y);
		} else {
			drawShulkerBackground(graphics, x, y, tintColor);
		}

		int titleColor = isEnderChest || ContainerPanelLayout.isDarkColor(tintColor) ? LIGHT_TITLE_COLOR : DARK_TITLE_COLOR;
		graphics.text(font, title, x + ContainerPanelLayout.TITLE_X, y + ContainerPanelLayout.TITLE_Y, titleColor, false);

		// Vanilla slot hover back highlight.
		if (hoveredSlotIdx >= 0) {
			int sx = ContainerPanelLayout.slotScreenX(rect, hoveredSlotIdx);
			int sy = ContainerPanelLayout.slotScreenY(rect, hoveredSlotIdx);
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_HIGHLIGHT_BACK_SPRITE, sx - 4, sy - 4, 24, 24);
		}

		boolean showQuickCraft = isTopmostPinned
				&& state.quickCrafting
				&& !carried.isEmpty()
				&& state.quickCraftSlots.size() > 1;
		boolean isShulker = !isEnderChest;
		List<VirtualPanelSlot> virtualSlots = isTopmostPinned
				? ContainerPanelProtocol.createPanelSlots(container, locator, isShulker)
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

			// Feature #6 held-item indicator square on containers inside pinned panels.
			if (isTopmostPinned && !carried.isEmpty() && !stack.isEmpty() && ClientNetworking.isServerModPresent()) {
				Kind childKind = ContainerInsert.containerKindForInsert(stack);
				if (childKind != null && !(childKind == Kind.ENDER_CHEST && carried.is(Items.ENDER_CHEST))) {
					Indicator indicator = ContainerInsert.evaluateIndicator(player, stack, carried);
					drawIndicatorSquare(graphics, sx, sy, indicator);
				}
			}
		}

		// Vanilla slot hover front highlight.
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
		// Base vanilla frame tinted to deep End obsidian-teal (inherits resource pack geometry).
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

	private static void drawIndicatorSquare(GuiGraphicsExtractor graphics, int slotX, int slotY, Indicator indicator) {
		int fillColor = switch (indicator) {
			case GREEN -> 0xFF55FF55;
			case WHITE -> 0xFFFFFFFF;
			case RED -> 0xFFFF5555;
		};
		int x0 = slotX + 11;
		int y0 = slotY + 11;
		graphics.fill(x0, y0, x0 + 5, y0 + 5, 0xCC000000);
		graphics.fill(x0 + 1, y0 + 1, x0 + 4, y0 + 4, fillColor);
	}

	// ---- Preview & Pinning ----

	private static void updateHoverPreview(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			Player player,
			int mouseX,
			int mouseY
	) {
		if (!screen.getMenu().getCarried().isEmpty()) {
			state.hoverPreview = null;
			return;
		}
		HoveredTarget target = findHoveredPinnableContainer(screen, state, player, mouseX, mouseY);
		if (target == null || isAlreadyPinned(state, target.locator)) {
			state.hoverPreview = null;
			return;
		}
		List<Rect> pinnedRects = new ArrayList<>(state.pinnedStack.size());
		for (PinnedPanel panel : state.pinnedStack) {
			pinnedRects.add(panel.rect);
		}
		Rect rect = ContainerPanelLayout.placePreview(
				target.slotScreenX,
				target.slotScreenY,
				mouseX,
				mouseY,
				screen.width,
				screen.height,
				pinnedRects
		);
		state.hoverPreview = new PreviewPanel(target.locator, rect, target.title, target.tintColor, target.isEnderChest);
	}

	private static @Nullable HoveredTarget findHoveredPinnableContainer(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			Player player,
			double mouseX,
			double mouseY
	) {
		// 1. If mouse is inside the topmost pinned panel, inspect nested containers inside it.
		if (!state.pinnedStack.isEmpty()) {
			PinnedPanel top = state.pinnedStack.getLast();
			if (top.rect.contains(mouseX, mouseY)) {
				int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, mouseX, mouseY);
				if (slotIdx < 0) {
					return null;
				}
				VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator, false);
				if (container == null) {
					return null;
				}
				ItemStack stack = container.getItem(slotIdx);
				Kind kind = panelKindOf(stack);
				if (kind == null) {
					return null;
				}
				ContainerLocator childLocator;
				if (kind == Kind.ENDER_CHEST) {
					childLocator = ContainerLocator.enderChest();
				} else if (top.locator.type() == TargetType.ENDER_CHEST) {
					childLocator = ContainerLocator.enderChestShulker(slotIdx);
				} else {
					return null;
				}
				int sx = ContainerPanelLayout.slotScreenX(top.rect, slotIdx);
				int sy = ContainerPanelLayout.slotScreenY(top.rect, slotIdx);
				return buildHoveredTarget(childLocator, stack, kind, sx, sy);
			}
			// If over a lower pinned panel (not topmost), don't open a preview underneath.
			if (isOverPinnedPanel(screen, mouseX, mouseY)) {
				return null;
			}
		}

		// 2. Otherwise inspect base container screen slot under cursor.
		Slot baseSlot = findBaseSlotAt(screen, mouseX, mouseY);
		if (baseSlot == null || !baseSlot.isActive() || !baseSlot.hasItem()) {
			return null;
		}
		ItemStack stack = baseSlot.getItem();
		Kind kind = panelKindOf(stack);
		if (kind == null) {
			return null;
		}
		ContainerLocator locator = kind == Kind.ENDER_CHEST
				? ContainerLocator.enderChest()
				: ContainerLocator.menuShulker(baseSlot.index);
		ContainerPos pos = (ContainerPos) screen;
		int sx = pos.inventorytweaks$getLeftPos() + baseSlot.x;
		int sy = pos.inventorytweaks$getTopPos() + baseSlot.y;
		return buildHoveredTarget(locator, stack, kind, sx, sy);
	}

	private static HoveredTarget buildHoveredTarget(
			ContainerLocator locator,
			ItemStack stack,
			Kind kind,
			int slotScreenX,
			int slotScreenY
	) {
		boolean isEnderChest = kind == Kind.ENDER_CHEST;
		Component title = stack.getHoverName();
		int tint = isEnderChest ? ENDER_FRAME_TINT : shulkerTintOf(stack);
		return new HoveredTarget(locator, stack, title, tint, isEnderChest, slotScreenX, slotScreenY);
	}

	private static @Nullable Kind panelKindOf(ItemStack stack) {
		Kind kind = ContainerInsert.containerKindForInsert(stack);
		return (kind == Kind.SHULKER_BOX || kind == Kind.ENDER_CHEST) ? kind : null;
	}

	private static int shulkerTintOf(ItemStack stack) {
		if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock shulkerBlock) {
			DyeColor color = shulkerBlock.getColor();
			return ContainerPanelLayout.shulkerTintColor(color != null ? color.getTextureDiffuseColor() : null);
		}
		return ContainerPanelLayout.shulkerTintColor(null);
	}

	private static boolean isAlreadyPinned(ScreenPanels state, ContainerLocator locator) {
		for (PinnedPanel panel : state.pinnedStack) {
			if (panel.locator.equals(locator)) {
				return true;
			}
			// Guard against pinning Ender Chest twice anywhere on the stack.
			if (locator.type() == TargetType.ENDER_CHEST && panel.locator.type() == TargetType.ENDER_CHEST) {
				return true;
			}
		}
		return false;
	}

	private static boolean canPinOnScreen(AbstractContainerScreen<?> screen) {
		return ClientNetworking.isServerModPresent() && !(screen instanceof CreativeModeInventoryScreen);
	}

	private static boolean handlePinKeyTap(AbstractContainerScreen<?> screen, ScreenPanels state) {
		if (!canPinOnScreen(screen)) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return false;
		}

		double mx = client.mouseHandler.getScaledXPos(client.getWindow());
		double my = client.mouseHandler.getScaledYPos(client.getWindow());
		HoveredTarget target = findHoveredPinnableContainer(screen, state, player, mx, my);

		if (target != null && !isAlreadyPinned(state, target.locator)) {
			// Verify the container is modifiable before pinning.
			if (ContainerPanelProtocol.resolve(player, screen.getMenu(), target.locator, true) != null) {
				Rect rect;
				if (state.hoverPreview != null && state.hoverPreview.locator.equals(target.locator)) {
					rect = state.hoverPreview.rect;
				} else {
					List<Rect> existing = new ArrayList<>(state.pinnedStack.size());
					for (PinnedPanel p : state.pinnedStack) {
						existing.add(p.rect);
					}
					rect = ContainerPanelLayout.placePreview(
							target.slotScreenX, target.slotScreenY, (int) mx, (int) my,
							screen.width, screen.height, existing
					);
				}
				state.pinnedStack.add(new PinnedPanel(target.locator, rect, target.title, target.tintColor, target.isEnderChest));
				state.hoverPreview = null;
				return true;
			}
		}

		// Not hovering a new pinnable container -> pop only the topmost pinned UI.
		if (!state.pinnedStack.isEmpty()) {
			popTopPanel(state);
			return true;
		}
		return false;
	}

	private static void popTopPanel(ScreenPanels state) {
		if (!state.pinnedStack.isEmpty()) {
			state.pinnedStack.removeLast();
		}
		state.clearInteractionState();
	}

	private static void validatePinnedStack(AbstractContainerScreen<?> screen, ScreenPanels state) {
		if (state.pinnedStack.isEmpty()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null || !canPinOnScreen(screen)) {
			state.pinnedStack.clear();
			state.clearInteractionState();
			return;
		}
		for (int i = 0; i < state.pinnedStack.size(); i++) {
			PinnedPanel panel = state.pinnedStack.get(i);
			if (ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true) == null) {
				// Backing container moved/removed -> pop this panel and everything pinned above it.
				while (state.pinnedStack.size() > i) {
					state.pinnedStack.removeLast();
				}
				state.clearInteractionState();
				break;
			}
		}
	}

	// ---- Input Handling (Vanilla + Mod Features inside Pinned Panels) ----

	private static boolean onAllowKeyPress(AbstractContainerScreen<?> screen, ScreenPanels state, KeyEvent event) {
		if (screen.isInputCaptured()) {
			return true;
		}

		if (matchesPinKey(event)) {
			if (state.pinKeyHeld) {
				return false;
			}
			state.pinKeyHeld = true;
			return !handlePinKeyTap(screen, state);
		}

		if (state.pinnedStack.isEmpty()) {
			return true;
		}

		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		// Esc / E closes the entire screen along with all pinned UIs (vanilla handles closing).
		if (event.isEscape() || client.options.keyInventory.matches(event)) {
			state.pinnedStack.clear();
			state.clearInteractionState();
			return true;
		}

		double mx = client.mouseHandler.getScaledXPos(client.getWindow());
		double my = client.mouseHandler.getScaledYPos(client.getWindow());
		PinnedPanel top = state.pinnedStack.getLast();
		if (!top.rect.contains(mx, my)) {
			return true;
		}

		// Feature #4: Inventory Auto-Sort hotkey inside pinned panel.
		if (InventorySorter.sortKey().matches(event)) {
			return !sortPinnedPanel(screen, player, top);
		}

		int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, mx, my);
		if (slotIdx < 0) {
			return true;
		}

		// Vanilla hotbar swap keys (1..9, F offhand).
		if (screen.getMenu().getCarried().isEmpty()) {
			if (client.options.keySwapOffhand.matches(event)) {
				sendAndPredictClick(screen, player, top.locator, slotIdx, Inventory.SLOT_OFFHAND, ContainerInput.SWAP);
				return false;
			}
			for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
				if (client.options.keyHotbarSlots[i].matches(event)) {
					sendAndPredictClick(screen, player, top.locator, slotIdx, i, ContainerInput.SWAP);
					return false;
				}
			}
		}

		// Vanilla Drop (Q / Ctrl+Q) and Creative Clone.
		if (client.options.keyDrop.matches(event)) {
			boolean dropAll = event.hasControlDown() || client.hasControlDown();
			sendAndPredictClick(screen, player, top.locator, slotIdx, dropAll ? 1 : 0, ContainerInput.THROW);
			return false;
		}
		if (client.options.keyPickItem.matches(event) && player.hasInfiniteMaterials()) {
			sendAndPredictClick(screen, player, top.locator, slotIdx, 0, ContainerInput.CLONE);
			return false;
		}

		return true;
	}

	private static boolean onAllowMouseClick(AbstractContainerScreen<?> screen, ScreenPanels state, MouseButtonEvent event) {
		if (pinContainerKey != null && pinContainerKey.matchesMouse(event)) {
			return !handlePinKeyTap(screen, state);
		}

		if (state.pinnedStack.isEmpty()) {
			return true;
		}

		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		PinnedPanel top = state.pinnedStack.getLast();
		double mx = event.x();
		double my = event.y();

		if (!top.rect.contains(mx, my)) {
			if (!isOverPinnedPanel(screen, mx, my)) {
				Slot baseSlot = findBaseSlotAt(screen, mx, my);
				if (baseSlot != null) {
					boolean isPlayerSlot = isEligiblePlayerTarget(baseSlot, true);
					// Feature #2 Space + Left-Click: main inventory (9..35) -> pinned panel (hotbar untouched);
					// explicit Space + Left-Click on hotbar (0..8) -> moves hotbar (0..8) into pinned panel.
					if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
							&& !screen.isInputCaptured()
							&& screen.getMenu().getCarried().isEmpty()
							&& baseSlot.hasItem()
							&& isPlayerSlot
							&& isTransferAllKeyDown()) {
						boolean clickedHotbar = baseSlot.getContainerSlot() < Inventory.SELECTION_SIZE;
						transferPlayerSectionToPinnedPanel(screen, player, top, clickedHotbar);
						return false;
					}

					// Shift + Left-Click & start Shift+Drag from ANY player slot (main inv OR hotbar!) directly into topmost pinned panel.
					if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
							&& (event.hasShiftDown() || client.hasShiftDown())
							&& screen.getMenu().getCarried().isEmpty()
							&& isPlayerSlot) {
						state.shiftDragActive = true;
						state.shiftDragFromPlayer = true;
						state.shiftDragVisited.clear();
						state.shiftDragVisited.add(baseSlot.index);
						if (baseSlot.hasItem() && !isBackingSlotOf(top, baseSlot)) {
							movePlayerStackToPanel(screen, player, top, baseSlot);
						}
						return false;
					}

					// Allow normal vanilla interactions with base inventory slots (moving items to/from pinned UI).
					return true;
				}
				if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
						&& (event.hasShiftDown() || client.hasShiftDown())
						&& screen.getMenu().getCarried().isEmpty()
						&& isNearPlayerSlots(screen, mx, my)) {
					state.shiftDragActive = true;
					state.shiftDragFromPlayer = true;
					state.shiftDragVisited.clear();
					return false;
				}
				if (WorkstationStrip.isOverButton(screen, mx, my)) {
					return true;
				}
			}

			// Clicking outside the topmost pinned UI pops only the topmost pinned panel.
			popTopPanel(state);
			return false;
		}

		// Mouse is INSIDE the topmost pinned panel!
		// Feature #4: Auto-Sort mouse binding (default Middle Click).
		if (InventorySorter.sortKey().matchesMouse(event)) {
			if (sortPinnedPanel(screen, player, top)) {
				return false;
			}
			// Fall through to Creative clone if middle-click in creative & sort didn't run (e.g. non-empty cursor).
		}

		int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, mx, my);
		if (slotIdx < 0) {
			return false; // Clicked inside panel border/header -> absorb without popping.
		}

		ItemStack carried = screen.getMenu().getCarried();
		VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator, true);
		if (container == null) {
			validatePinnedStack(screen, state);
			return false;
		}
		ItemStack clickedStack = container.getItem(slotIdx);

		// Feature #2: Space + Left-Click on any non-empty item in pinned panel -> transfer entire panel to player main inventory (hotbar untouched).
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
				&& !screen.isInputCaptured()
				&& carried.isEmpty()
				&& !clickedStack.isEmpty()
				&& isTransferAllKeyDown()) {
			transferPinnedPanelToMainInventory(screen, player, top);
			return false;
		}

		// Feature #2: Shift + Left-Click & start Shift+Drag sweep inside pinned panel.
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
				&& (event.hasShiftDown() || client.hasShiftDown())
				&& carried.isEmpty()) {
			state.shiftDragActive = true;
			state.shiftDragFromPlayer = false;
			state.shiftDragVisited.clear();
			state.shiftDragVisited.add(slotIdx);
			if (!clickedStack.isEmpty()) {
				sendAndPredictClick(screen, player, top.locator, slotIdx, 0, ContainerInput.QUICK_MOVE);
			}
			return false;
		}

		// Feature #6: Right-click quick-insert & right-click drag sliding inside pinned panel.
		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && !carried.isEmpty() && !clickedStack.isEmpty()) {
			Kind clickedKind = ContainerInsert.containerKindForInsert(clickedStack);
			Kind carriedKind = ContainerInsert.containerKindForInsert(carried);
			if ((clickedKind != null || carriedKind != null)
					&& !(clickedKind == Kind.ENDER_CHEST && carriedKind == Kind.ENDER_CHEST
					&& ItemStack.isSameItemSameComponents(clickedStack, carried))) {
				sendAndPredictClick(screen, player, top.locator, slotIdx, 1, ContainerInput.PICKUP);
				if (carriedKind != null && !(clickedKind != null && ContainerInsert.canContainerTypeAccept(clickedKind, carried))) {
					state.rightDragPulling = true;
					state.rightDragVisited.clear();
					state.rightDragVisited.add(slotIdx);
				}
				state.consumeNextRightRelease = true;
				return false;
			}
		}

		// Standard vanilla clicks: left, right, middle clone, hotbar mouse bindings.
		boolean cloning = client.options.keyPickItem.matchesMouse(event) && player.hasInfiniteMaterials();
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT
				&& event.button() != InputConstants.MOUSE_BUTTON_RIGHT
				&& !cloning) {
			if (carried.isEmpty()) {
				if (client.options.keySwapOffhand.matchesMouse(event)) {
					sendAndPredictClick(screen, player, top.locator, slotIdx, Inventory.SLOT_OFFHAND, ContainerInput.SWAP);
				} else {
					for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
						if (client.options.keyHotbarSlots[i].matchesMouse(event)) {
							sendAndPredictClick(screen, player, top.locator, slotIdx, i, ContainerInput.SWAP);
							break;
						}
					}
				}
			}
			return false;
		}

		long now = Util.getMillis();
		boolean isDoubleClick = (event.button() == InputConstants.MOUSE_BUTTON_LEFT)
				&& (slotIdx == state.lastClickSlot)
				&& (now - state.lastClickTimeMs <= DOUBLE_CLICK_MS);
		state.lastClickSlot = slotIdx;
		state.lastClickTimeMs = now;

		if (carried.isEmpty()) {
			if (cloning) {
				sendAndPredictClick(screen, player, top.locator, slotIdx, 0, ContainerInput.CLONE);
			} else {
				int btn = event.button() == InputConstants.MOUSE_BUTTON_RIGHT ? 1 : 0;
				sendAndPredictClick(screen, player, top.locator, slotIdx, btn, ContainerInput.PICKUP);
			}
			state.skipNextRelease = true;
		} else if (isDoubleClick && clickedStack.isEmpty()) {
			sendAndPredictClick(screen, player, top.locator, slotIdx, 0, ContainerInput.PICKUP_ALL);
			state.lastClickSlot = -1;
			state.lastClickTimeMs = 0L;
			state.skipNextRelease = true;
		} else {
			// Begin drag-split (QUICK_CRAFT) or single release click.
			state.quickCrafting = true;
			state.quickCraftButton = event.button();
			state.quickCraftSlots.clear();
			state.quickCraftType = event.button() == InputConstants.MOUSE_BUTTON_RIGHT ? 1 : (cloning ? 2 : 0);
			state.quickCraftSlots.add(slotIdx);
		}
		return false;
	}

	private static boolean onAllowMouseDrag(AbstractContainerScreen<?> screen, ScreenPanels state, MouseButtonEvent event) {
		if (state.pinnedStack.isEmpty()) {
			return true;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}
		PinnedPanel top = state.pinnedStack.getLast();

		if (state.shiftDragActive && event.button() == InputConstants.MOUSE_BUTTON_LEFT && client.hasShiftDown()) {
			if (state.shiftDragFromPlayer) {
				if (!isOverPinnedPanel(screen, event.x(), event.y())) {
					Slot baseSlot = findBaseSlotAt(screen, event.x(), event.y());
					if (baseSlot != null
							&& isEligiblePlayerTarget(baseSlot, true)
							&& state.shiftDragVisited.add(baseSlot.index)
							&& baseSlot.hasItem()
							&& !isBackingSlotOf(top, baseSlot)) {
						movePlayerStackToPanel(screen, player, top, baseSlot);
					}
				}
			} else if (top.rect.contains(event.x(), event.y())) {
				int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, event.x(), event.y());
				if (slotIdx >= 0 && state.shiftDragVisited.add(slotIdx)) {
					sendAndPredictClick(screen, player, top.locator, slotIdx, 0, ContainerInput.QUICK_MOVE);
				}
			}
			return false;
		}

		if (state.rightDragPulling && event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
			ItemStack carried = screen.getMenu().getCarried();
			Kind carriedKind = ContainerInsert.containerKindForInsert(carried);
			if (carriedKind != null && top.rect.contains(event.x(), event.y())) {
				int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, event.x(), event.y());
				if (slotIdx >= 0 && state.rightDragVisited.add(slotIdx)) {
					VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator, true);
					if (container != null) {
						ItemStack hoveredStack = container.getItem(slotIdx);
						Kind hoveredKind = ContainerInsert.containerKindForInsert(hoveredStack);
						if (!hoveredStack.isEmpty()
								&& !(hoveredKind != null && ContainerInsert.canContainerTypeAccept(hoveredKind, carried))
								&& ContainerInsert.canContainerTypeAccept(carriedKind, hoveredStack)) {
							sendAndPredictClick(screen, player, top.locator, slotIdx, 1, ContainerInput.PICKUP);
						}
					}
				}
			}
			return false;
		}

		if (state.quickCrafting && event.button() == state.quickCraftButton) {
			if (top.rect.contains(event.x(), event.y())) {
				int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, event.x(), event.y());
				ItemStack carried = screen.getMenu().getCarried();
				if (slotIdx >= 0 && !carried.isEmpty()
						&& (carried.getCount() > state.quickCraftSlots.size() || state.quickCraftType == 2)) {
					VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator, true);
					if (container != null) {
						VirtualPanelSlot vSlot = ContainerPanelProtocol.createPanelSlots(container, top.locator, !top.isEnderChest).get(slotIdx);
						if (AbstractContainerMenu.canItemQuickReplace(vSlot, carried, true) && vSlot.mayPlace(carried)) {
							state.quickCraftSlots.add(slotIdx);
						}
					}
				}
			}
			return false;
		}

		return !top.rect.contains(event.x(), event.y());
	}

	private static boolean onAllowMouseRelease(AbstractContainerScreen<?> screen, ScreenPanels state, MouseButtonEvent event) {
		if (state.pinnedStack.isEmpty()) {
			return true;
		}

		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && state.shiftDragActive) {
			state.shiftDragActive = false;
			state.shiftDragVisited.clear();
			return false;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && (state.rightDragPulling || state.consumeNextRightRelease)) {
			state.rightDragPulling = false;
			state.consumeNextRightRelease = false;
			state.rightDragVisited.clear();
			return false;
		}
		if (state.skipNextRelease) {
			state.skipNextRelease = false;
			return false;
		}
		if (state.quickCrafting) {
			Minecraft client = Minecraft.getInstance();
			Player player = client != null ? client.player : null;
			PinnedPanel top = state.pinnedStack.getLast();
			if (player != null && event.button() == state.quickCraftButton && !state.quickCraftSlots.isEmpty()) {
				List<Integer> slots = new ArrayList<>(state.quickCraftSlots);
				if (slots.size() == 1) {
					int btn = state.quickCraftType == 1 ? 1 : 0;
					sendAndPredictClick(screen, player, top.locator, slots.getFirst(), btn, ContainerInput.PICKUP);
				} else {
					sendAndPredictQuickCraft(screen, player, top.locator, state.quickCraftType, slots);
				}
			}
			state.quickCrafting = false;
			state.quickCraftSlots.clear();
			return false;
		}

		return !isOverPinnedPanel(screen, event.x(), event.y());
	}

	private static boolean onAllowMouseScroll(
			AbstractContainerScreen<?> screen,
			ScreenPanels state,
			double mouseX,
			double mouseY,
			double scrollX,
			double scrollY
	) {
		if (scrollY == 0.0 || state.pinnedStack.isEmpty() || !screen.getMenu().getCarried().isEmpty()) {
			return true;
		}
		Minecraft client = Minecraft.getInstance();
		Player player = client != null ? client.player : null;
		if (player == null) {
			return true;
		}

		PinnedPanel top = state.pinnedStack.getLast();
		boolean shiftDown = client.hasShiftDown();

		if (top.rect.contains(mouseX, mouseY)) {
			int slotIdx = ContainerPanelLayout.slotIndexAt(top.rect, mouseX, mouseY);
			if (slotIdx < 0) {
				return false;
			}
			VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), top.locator, true);
			if (container == null) {
				return false;
			}
			ItemStack hoveredStack = container.getItem(slotIdx);
			if (hoveredStack.isEmpty()) {
				return false;
			}

			Vector2i wheelXY = state.scrollWheelHandler.onMouseScroll(scrollX, scrollY);
			int wheel = wheelXY.y == 0 ? -wheelXY.x : wheelXY.y;
			if (wheel == 0) {
				return false;
			}

			// Vanilla Bundle scroll selection inside pinned Shulker Box / Ender Chest!
			if (!shiftDown && hoveredStack.is(ItemTags.BUNDLES)) {
				int shown = BundleItem.getNumberOfItemsToShow(hoveredStack);
				if (shown > 0) {
					int current = BundleItem.getSelectedItemIndex(hoveredStack);
					int next = ScrollWheelHandler.getNextScrollWheelSelection(wheel, current, shown);
					if (next != current) {
						selectAndPredictBundleItem(screen, player, top.locator, slotIdx, next);
					}
					return false;
				}
			}

			Direction direction = QuickTransferPlanner.resolveScrollDirection(wheel, ModConfig.get().invertScrollDirection);
			if (direction == null) {
				return false;
			}
			if (shiftDown) {
				transferAllMatchingWithPanel(screen, player, top, hoveredStack.copy(), direction);
			} else {
				transferSingleItemsWithPanel(screen, player, top, slotIdx, hoveredStack.copy(), direction, Math.abs(wheel));
			}
			return false;
		}

		// When a panel is pinned and cursor is on a base player slot (main inv OR hotbar!), scroll transfers with the topmost pinned panel.
		if (!isOverPinnedPanel(screen, mouseX, mouseY)) {
			Slot baseSlot = findBaseSlotAt(screen, mouseX, mouseY);
			if (baseSlot != null && baseSlot.hasItem() && isEligiblePlayerTarget(baseSlot, true) && !isBackingSlotOf(top, baseSlot)) {
				ItemStack hoveredStack = baseSlot.getItem();
				if (!shiftDown && hoveredStack.is(ItemTags.BUNDLES) && BundleItem.getNumberOfItemsToShow(hoveredStack) > 0) {
					return true; // Preserve vanilla Bundle scroll on base inventory slot.
				}
				Vector2i wheelXY = state.scrollWheelHandler.onMouseScroll(scrollX, scrollY);
				int wheel = wheelXY.y;
				if (wheel == 0) {
					return false;
				}
				Direction direction = QuickTransferPlanner.resolveScrollDirection(wheel, ModConfig.get().invertScrollDirection);
				if (direction == null) {
					return false;
				}
				if (shiftDown) {
					transferAllMatchingWithPanel(screen, player, top, hoveredStack.copy(), direction);
				} else {
					transferSingleItemsFromPlayerSlot(screen, player, top, baseSlot, hoveredStack.copy(), direction, Math.abs(wheel));
				}
				return false;
			}
		}

		return true;
	}

	// ---- Mod Feature Integrations (Sort + Quick Transfer on Pinned Panels) ----

	private static boolean sortPinnedPanel(AbstractContainerScreen<?> screen, Player player, PinnedPanel panel) {
		if (!screen.getMenu().getCarried().isEmpty()) {
			return false;
		}
		VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
		if (container == null) {
			return false;
		}
		List<VirtualPanelSlot> slots = ContainerPanelProtocol.createPanelSlots(container, panel.locator, !panel.isEnderChest);
		int scratchHotbar = findCompatibleHotbarScratch(player, slots.getFirst());

		List<ItemStack> mergeReps = new ArrayList<>();
		List<@Nullable SlotEntry> entries = new ArrayList<>(slots.size());
		for (VirtualPanelSlot slot : slots) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				entries.add(null);
				continue;
			}
			int groupId = findOrAddMergeGroup(mergeReps, stack);
			String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
			String sortKey = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
			String mergeKey = itemId + "#" + groupId;
			String tieKey = String.format(Locale.ROOT, "%06d|%s", stack.getDamageValue(), stack.getComponentsPatch());
			int maxStack = Math.min(stack.getMaxStackSize(), slot.getMaxStackSize(stack));
			boolean noDirectSwap = stack.getItem() instanceof BundleItem;
			entries.add(new SlotEntry(sortKey, itemId, mergeKey, tieKey, stack.getCount(), maxStack, noDirectSwap));
		}

		List<Click> clicks = InventorySortPlanner.planClicks(entries, scratchHotbar);
		for (Click click : clicks) {
			if (click.isSwap()) {
				sendAndPredictClick(screen, player, panel.locator, click.slotIndex(), click.swapHotbar(), ContainerInput.SWAP);
			} else {
				sendAndPredictClick(screen, player, panel.locator, click.slotIndex(), 0, ContainerInput.PICKUP);
			}
		}
		return true;
	}

	private static void transferSingleItemsWithPanel(
			AbstractContainerScreen<?> screen,
			Player player,
			PinnedPanel panel,
			int hoveredPanelSlot,
			ItemStack reference,
			Direction direction,
			int steps
	) {
		ScreenAccess access = (ScreenAccess) screen;
		for (int step = 0; step < steps; step++) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				break;
			}
			if (direction == Direction.PULL_INTO_PLAYER) {
				VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
				if (container == null) {
					break;
				}
				ItemStack sourceStack = container.getItem(hoveredPanelSlot);
				if (sourceStack.isEmpty()) {
					break;
				}
				Slot playerTarget = findPlayerSlotFor(screen.getMenu(), sourceStack, true);
				if (playerTarget == null) {
					break;
				}
				boolean single = sourceStack.getCount() == 1;
				sendAndPredictClick(screen, player, panel.locator, hoveredPanelSlot, 0, ContainerInput.PICKUP);
				if (screen.getMenu().getCarried().isEmpty()) {
					break;
				}
				access.inventorytweaks$clickSlot(playerTarget, single ? 0 : 1, ContainerInput.PICKUP);
				if (!screen.getMenu().getCarried().isEmpty()) {
					sendAndPredictClick(screen, player, panel.locator, hoveredPanelSlot, 0, ContainerInput.PICKUP);
				}
			} else {
				// Push 1 matching item from player inventory into hovered panel slot (or panel).
				Slot playerSource = findSmallestMatchingPlayerSlot(screen.getMenu(), reference);
				if (playerSource == null) {
					break;
				}
				VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
				if (container == null) {
					break;
				}
				int panelTarget = findPanelSlotFor(container, !panel.isEnderChest, playerSource.getItem(), hoveredPanelSlot);
				if (panelTarget < 0) {
					break;
				}
				boolean single = playerSource.getItem().getCount() == 1;
				access.inventorytweaks$clickSlot(playerSource, 0, ContainerInput.PICKUP);
				if (screen.getMenu().getCarried().isEmpty()) {
					break;
				}
				sendAndPredictClick(screen, player, panel.locator, panelTarget, single ? 0 : 1, ContainerInput.PICKUP);
				if (!screen.getMenu().getCarried().isEmpty()) {
					access.inventorytweaks$clickSlot(playerSource, 0, ContainerInput.PICKUP);
				}
			}
		}
	}

	private static void transferSingleItemsFromPlayerSlot(
			AbstractContainerScreen<?> screen,
			Player player,
			PinnedPanel panel,
			Slot playerSlot,
			ItemStack reference,
			Direction direction,
			int steps
	) {
		ScreenAccess access = (ScreenAccess) screen;
		for (int step = 0; step < steps; step++) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				break;
			}
			if (direction == Direction.PUSH_TO_CONTAINER) {
				if (!playerSlot.hasItem() || isBackingSlotOf(panel, playerSlot)) {
					break;
				}
				VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
				if (container == null) {
					break;
				}
				ItemStack sourceStack = playerSlot.getItem();
				int panelTarget = findPanelSlotFor(container, !panel.isEnderChest, sourceStack, -1);
				if (panelTarget < 0) {
					break;
				}
				boolean single = sourceStack.getCount() == 1;
				access.inventorytweaks$clickSlot(playerSlot, 0, ContainerInput.PICKUP);
				if (screen.getMenu().getCarried().isEmpty()) {
					break;
				}
				sendAndPredictClick(screen, player, panel.locator, panelTarget, single ? 0 : 1, ContainerInput.PICKUP);
				if (!screen.getMenu().getCarried().isEmpty()) {
					access.inventorytweaks$clickSlot(playerSlot, 0, ContainerInput.PICKUP);
				}
			} else {
				// Pull 1 matching item from pinned panel into the hovered player slot (or player inventory).
				VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
				if (container == null) {
					break;
				}
				int panelSource = findSmallestMatchingPanelSlot(container, reference);
				if (panelSource < 0) {
					break;
				}
				ItemStack sourceStack = container.getItem(panelSource);
				Slot playerTarget = (playerSlot.hasItem()
						&& ItemStack.isSameItemSameComponents(playerSlot.getItem(), sourceStack)
						&& playerSlot.getItem().getCount() < Math.min(sourceStack.getMaxStackSize(), playerSlot.getMaxStackSize(sourceStack)))
						? playerSlot
						: findPlayerSlotFor(screen.getMenu(), sourceStack, true);
				if (playerTarget == null) {
					break;
				}
				boolean single = sourceStack.getCount() == 1;
				sendAndPredictClick(screen, player, panel.locator, panelSource, 0, ContainerInput.PICKUP);
				if (screen.getMenu().getCarried().isEmpty()) {
					break;
				}
				access.inventorytweaks$clickSlot(playerTarget, single ? 0 : 1, ContainerInput.PICKUP);
				if (!screen.getMenu().getCarried().isEmpty()) {
					sendAndPredictClick(screen, player, panel.locator, panelSource, 0, ContainerInput.PICKUP);
				}
			}
		}
	}

	private static void transferAllMatchingWithPanel(
			AbstractContainerScreen<?> screen,
			Player player,
			PinnedPanel panel,
			ItemStack reference,
			Direction direction
	) {
		if (direction == Direction.PULL_INTO_PLAYER) {
			for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
				if (!screen.getMenu().getCarried().isEmpty()) {
					break;
				}
				VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
				if (container == null) {
					break;
				}
				ItemStack stack = container.getItem(i);
				if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, reference)) {
					movePanelStackToPlayer(screen, player, panel, i, true);
				}
			}
		} else {
			for (Slot slot : screen.getMenu().slots) {
				if (!screen.getMenu().getCarried().isEmpty()) {
					break;
				}
				if (slot.isActive()
						&& slot.container instanceof Inventory
						&& slot.getContainerSlot() >= 0
						&& slot.getContainerSlot() < Inventory.INVENTORY_SIZE
						&& slot.hasItem()
						&& !isBackingSlotOf(panel, slot)
						&& ItemStack.isSameItemSameComponents(slot.getItem(), reference)) {
					movePlayerStackToPanel(screen, player, panel, slot);
				}
			}
		}
	}

	private static void transferPinnedPanelToMainInventory(AbstractContainerScreen<?> screen, Player player, PinnedPanel panel) {
		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				break;
			}
			VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
			if (container == null) {
				break;
			}
			if (!container.getItem(i).isEmpty()) {
				movePanelStackToPlayer(screen, player, panel, i, false);
			}
		}
	}

	private static void transferPlayerSectionToPinnedPanel(
			AbstractContainerScreen<?> screen,
			Player player,
			PinnedPanel panel,
			boolean hotbarOnly
	) {
		for (Slot slot : screen.getMenu().slots) {
			if (!screen.getMenu().getCarried().isEmpty()) {
				break;
			}
			if (slot.isActive()
					&& slot.container instanceof Inventory
					&& slot.hasItem()) {
				int cs = slot.getContainerSlot();
				boolean inSection = hotbarOnly
						? (cs >= 0 && cs < Inventory.SELECTION_SIZE)
						: (cs >= Inventory.SELECTION_SIZE && cs < Inventory.INVENTORY_SIZE);
				if (!inSection || isBackingSlotOf(panel, slot)) {
					continue;
				}
				movePlayerStackToPanel(screen, player, panel, slot);
			}
		}
	}

	private static void movePanelStackToPlayer(
			AbstractContainerScreen<?> screen,
			Player player,
			PinnedPanel panel,
			int panelSlotIdx,
			boolean includeHotbar
	) {
		VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
		if (container == null) {
			return;
		}
		ItemStack stack = container.getItem(panelSlotIdx);
		if (stack.isEmpty() || findPlayerSlotFor(screen.getMenu(), stack, includeHotbar) == null) {
			return;
		}
		ScreenAccess access = (ScreenAccess) screen;
		sendAndPredictClick(screen, player, panel.locator, panelSlotIdx, 0, ContainerInput.PICKUP);
		int safety = 40;
		while (!screen.getMenu().getCarried().isEmpty() && safety-- > 0) {
			int before = screen.getMenu().getCarried().getCount();
			Slot target = findPlayerSlotFor(screen.getMenu(), screen.getMenu().getCarried(), includeHotbar);
			if (target == null) {
				break;
			}
			access.inventorytweaks$clickSlot(target, 0, ContainerInput.PICKUP);
			if (!screen.getMenu().getCarried().isEmpty() && screen.getMenu().getCarried().getCount() >= before) {
				break;
			}
		}
		if (!screen.getMenu().getCarried().isEmpty()) {
			sendAndPredictClick(screen, player, panel.locator, panelSlotIdx, 0, ContainerInput.PICKUP);
		}
	}

	private static void movePlayerStackToPanel(
			AbstractContainerScreen<?> screen,
			Player player,
			PinnedPanel panel,
			Slot playerSlot
	) {
		VirtualPanelContainer container = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
		if (container == null || !playerSlot.hasItem()) {
			return;
		}
		if (findPanelSlotFor(container, !panel.isEnderChest, playerSlot.getItem(), -1) < 0) {
			return;
		}
		ScreenAccess access = (ScreenAccess) screen;
		access.inventorytweaks$clickSlot(playerSlot, 0, ContainerInput.PICKUP);
		int safety = 30;
		while (!screen.getMenu().getCarried().isEmpty() && safety-- > 0) {
			int before = screen.getMenu().getCarried().getCount();
			VirtualPanelContainer fresh = ContainerPanelProtocol.resolve(player, screen.getMenu(), panel.locator, true);
			if (fresh == null) {
				break;
			}
			int targetIdx = findPanelSlotFor(fresh, !panel.isEnderChest, screen.getMenu().getCarried(), -1);
			if (targetIdx < 0) {
				break;
			}
			sendAndPredictClick(screen, player, panel.locator, targetIdx, 0, ContainerInput.PICKUP);
			if (!screen.getMenu().getCarried().isEmpty() && screen.getMenu().getCarried().getCount() >= before) {
				break;
			}
		}
		if (!screen.getMenu().getCarried().isEmpty()) {
			access.inventorytweaks$clickSlot(playerSlot, 0, ContainerInput.PICKUP);
		}
	}

	// ---- Slot Search & Packet Helpers ----

	private static void sendAndPredictClick(
			AbstractContainerScreen<?> screen,
			Player player,
			ContainerLocator locator,
			int panelSlotIndex,
			int buttonNum,
			ContainerInput containerInput
	) {
		ContainerPanelProtocol.applyClick(player, screen.getMenu(), locator, panelSlotIndex, buttonNum, containerInput);
		ClientNetworking.sendPinnedContainerClick(
				screen.getMenu().containerId, locator, panelSlotIndex, buttonNum, containerInput
		);
	}

	private static void sendAndPredictQuickCraft(
			AbstractContainerScreen<?> screen,
			Player player,
			ContainerLocator locator,
			int quickCraftType,
			List<Integer> panelSlots
	) {
		ContainerPanelProtocol.applyQuickCraft(player, screen.getMenu(), locator, quickCraftType, panelSlots);
		ClientNetworking.sendPinnedContainerQuickCraft(
				screen.getMenu().containerId, locator, quickCraftType, panelSlots
		);
	}

	private static void selectAndPredictBundleItem(
			AbstractContainerScreen<?> screen,
			Player player,
			ContainerLocator locator,
			int panelSlotIndex,
			int selectedItemIndex
	) {
		ContainerPanelProtocol.selectBundleItem(player, screen.getMenu(), locator, panelSlotIndex, selectedItemIndex);
		ClientNetworking.sendPinnedBundleSelect(
				screen.getMenu().containerId, locator, panelSlotIndex, selectedItemIndex
		);
	}

	private static boolean isBackingSlotOf(PinnedPanel panel, Slot slot) {
		return panel.locator.type() == TargetType.MENU_SHULKER && slot.index == panel.locator.slotIndex();
	}

	private static int findSmallestMatchingPanelSlot(VirtualPanelContainer container, ItemStack reference) {
		int bestIdx = -1;
		int bestCount = Integer.MAX_VALUE;
		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			ItemStack stack = container.getItem(i);
			if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, reference) && stack.getCount() < bestCount) {
				bestIdx = i;
				bestCount = stack.getCount();
			}
		}
		return bestIdx;
	}

	private static @Nullable Slot findBaseSlotAt(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
		ContainerPos pos = (ContainerPos) screen;
		double relX = mouseX - pos.inventorytweaks$getLeftPos();
		double relY = mouseY - pos.inventorytweaks$getTopPos();
		for (Slot slot : screen.getMenu().slots) {
			if (slot.isActive()
					&& relX >= slot.x - 1 && relX < slot.x + 17
					&& relY >= slot.y - 1 && relY < slot.y + 17) {
				return slot;
			}
		}
		return null;
	}

	private static @Nullable Slot findPlayerSlotFor(AbstractContainerMenu menu, ItemStack moving, boolean includeHotbar) {
		// Pass 1: partial merge.
		if (moving.isStackable()) {
			for (Slot slot : menu.slots) {
				if (!isEligiblePlayerTarget(slot, includeHotbar)) {
					continue;
				}
				ItemStack existing = slot.getItem();
				if (!existing.isEmpty()
						&& ItemStack.isSameItemSameComponents(existing, moving)
						&& existing.getCount() < Math.min(moving.getMaxStackSize(), slot.getMaxStackSize(moving))) {
					return slot;
				}
			}
		}
		// Pass 2: empty slot.
		for (Slot slot : menu.slots) {
			if (isEligiblePlayerTarget(slot, includeHotbar) && !slot.hasItem() && slot.mayPlace(moving)) {
				return slot;
			}
		}
		return null;
	}

	private static boolean isEligiblePlayerTarget(Slot slot, boolean includeHotbar) {
		if (!slot.isActive() || !(slot.container instanceof Inventory)) {
			return false;
		}
		int cs = slot.getContainerSlot();
		if (cs < 0 || cs >= Inventory.INVENTORY_SIZE) {
			return false;
		}
		return includeHotbar || cs >= Inventory.SELECTION_SIZE;
	}

	private static boolean isNearPlayerSlots(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
		ContainerPos pos = (ContainerPos) screen;
		int left = pos.inventorytweaks$getLeftPos();
		int top = pos.inventorytweaks$getTopPos();
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		for (Slot slot : screen.getMenu().slots) {
			if (isEligiblePlayerTarget(slot, true)) {
				int sx = left + slot.x;
				int sy = top + slot.y;
				minX = Math.min(minX, sx);
				minY = Math.min(minY, sy);
				maxX = Math.max(maxX, sx + 16);
				maxY = Math.max(maxY, sy + 16);
			}
		}
		return minX <= maxX
				&& mouseX >= minX - 4 && mouseX <= maxX + 4
				&& mouseY >= minY - 4 && mouseY <= maxY + 4;
	}

	private static @Nullable Slot findSmallestMatchingPlayerSlot(AbstractContainerMenu menu, ItemStack reference) {
		Slot best = null;
		for (Slot slot : menu.slots) {
			if (!isEligiblePlayerTarget(slot, true) || !slot.hasItem()) {
				continue;
			}
			if (ItemStack.isSameItemSameComponents(slot.getItem(), reference)) {
				if (best == null || slot.getItem().getCount() < best.getItem().getCount()) {
					best = slot;
				}
			}
		}
		return best;
	}

	private static int findPanelSlotFor(VirtualPanelContainer container, boolean isShulker, ItemStack moving, int preferredIdx) {
		if (isShulker && !moving.getItem().canFitInsideContainerItems()) {
			return -1;
		}
		if (preferredIdx >= 0 && preferredIdx < ContainerPanelLayout.SLOT_COUNT) {
			ItemStack pref = container.getItem(preferredIdx);
			if (pref.isEmpty()
					|| (moving.isStackable() && ItemStack.isSameItemSameComponents(pref, moving) && pref.getCount() < moving.getMaxStackSize())) {
				return preferredIdx;
			}
		}
		if (moving.isStackable()) {
			for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
				ItemStack existing = container.getItem(i);
				if (!existing.isEmpty()
						&& ItemStack.isSameItemSameComponents(existing, moving)
						&& existing.getCount() < moving.getMaxStackSize()) {
					return i;
				}
			}
		}
		for (int i = 0; i < ContainerPanelLayout.SLOT_COUNT; i++) {
			if (container.getItem(i).isEmpty()) {
				return i;
			}
		}
		return -1;
	}

	private static int findCompatibleHotbarScratch(Player player, Slot sampleSlot) {
		Inventory inv = player.getInventory();
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
			if (inv.getItem(i).isEmpty()) {
				return i;
			}
		}
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
			ItemStack stack = inv.getItem(i);
			if (sampleSlot.mayPlace(stack) && stack.getCount() <= sampleSlot.getMaxStackSize(stack)) {
				return i;
			}
		}
		return -1;
	}

	private static int findOrAddMergeGroup(List<ItemStack> reps, ItemStack stack) {
		for (int i = 0; i < reps.size(); i++) {
			if (ItemStack.isSameItemSameComponents(reps.get(i), stack)) {
				return i;
			}
		}
		reps.add(stack);
		return reps.size() - 1;
	}

	private static boolean matchesPinKey(KeyEvent event) {
		if (pinContainerKey == null || pinContainerKey.isUnbound()) {
			return false;
		}
		if (pinContainerKey.matches(event)) {
			return true;
		}
		return pinContainerKey.isDefault() && event.key() == InputConstants.KEY_RALT;
	}

	private static boolean isTransferAllKeyDown() {
		KeyMapping key = QuickItemTransfer.transferAllKey();
		if (key.isUnbound()) {
			return false;
		}
		InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(key);
		return bound.getType() == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(bound.getValue());
	}

	// ---- Data models ----

	private record HoveredTarget(
			ContainerLocator locator,
			ItemStack stack,
			Component title,
			int tintColor,
			boolean isEnderChest,
			int slotScreenX,
			int slotScreenY
	) {
	}

	private record PreviewPanel(
			ContainerLocator locator,
			Rect rect,
			Component title,
			int tintColor,
			boolean isEnderChest
	) {
	}

	private record PinnedPanel(
			ContainerLocator locator,
			Rect rect,
			Component title,
			int tintColor,
			boolean isEnderChest
	) {
	}

	private static final class ScreenPanels {
		final List<PinnedPanel> pinnedStack = new ArrayList<>();
		@Nullable PreviewPanel hoverPreview;
		boolean pinKeyHeld;

		final ScrollWheelHandler scrollWheelHandler = new ScrollWheelHandler();
		boolean quickCrafting;
		int quickCraftButton;
		int quickCraftType;
		final Set<Integer> quickCraftSlots = new LinkedHashSet<>();
		boolean skipNextRelease;

		int lastClickSlot = -1;
		long lastClickTimeMs;

		boolean shiftDragActive;
		boolean shiftDragFromPlayer;
		final Set<Integer> shiftDragVisited = new HashSet<>();

		boolean rightDragPulling;
		boolean consumeNextRightRelease;
		final Set<Integer> rightDragVisited = new HashSet<>();

		void clearInteractionState() {
			this.quickCrafting = false;
			this.quickCraftSlots.clear();
			this.skipNextRelease = false;
			this.shiftDragActive = false;
			this.shiftDragVisited.clear();
			this.rightDragPulling = false;
			this.consumeNextRightRelease = false;
			this.rightDragVisited.clear();
		}
	}
}
