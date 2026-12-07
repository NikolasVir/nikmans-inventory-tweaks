package dev.nikman.inventorytweaks.workstation;

import dev.nikman.inventorytweaks.config.ModConfig;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI;
import dev.nikman.inventorytweaks.network.ClientNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class WorkstationStrip {
	public static final int BUTTON_SIZE = 18;
	private static final int ICON_OFFSET = (BUTTON_SIZE - 16) / 2;
	private static final int EDGE_GAP = 2;
	private static final Identifier BACK_ICON_SPRITE = Identifier.withDefaultNamespace("spectator/scroll_left");

	private static boolean pendingReturnToInventory;
	private static @Nullable Screen activeReturnScreen;

	private WorkstationStrip() {
	}

	public interface ContainerPos {
		int inventorytweaks$getLeftPos();

		int inventorytweaks$getTopPos();
	}

	public interface RecipeBookAccess {
		boolean inventorytweaks$isRecipeBookVisible();

		boolean inventorytweaks$isWidthTooNarrow();
	}

	private abstract static class StripButton extends AbstractButton {
		StripButton(Component label) {
			super(0, 0, BUTTON_SIZE, BUTTON_SIZE, label);
			this.setTooltip(Tooltip.create(label));
		}

		void setShown(boolean shown) {
			this.visible = shown;
			this.active = shown;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}

		@Override
		protected void extractTooltipForNextRenderPass(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
			Minecraft client = Minecraft.getInstance();
			if (client != null
					&& client.gui.screen() instanceof AbstractContainerScreen<?> containerScreen
					&& InInventoryContainerUI.isOverPinnedPanel(containerScreen, mouseX, mouseY)) {
				return;
			}
			super.extractTooltipForNextRenderPass(graphics, mouseX, mouseY);
		}
	}

	public static final class WorkstationButton extends StripButton {
		private final PortableWorkstation workstation;
		private final ItemStack icon;

		WorkstationButton(PortableWorkstation workstation) {
			super(workstation.displayName());
			this.workstation = workstation;
			this.icon = new ItemStack(workstation.item());
			this.setShown(false);
		}

		public PortableWorkstation workstation() {
			return this.workstation;
		}

		@Override
		public void onPress(InputWithModifiers input) {
			pendingReturnToInventory = true;
			ClientNetworking.requestOpenWorkstation(this.workstation);
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			this.extractDefaultSprite(graphics);
			graphics.fakeItem(this.icon, this.getX() + ICON_OFFSET, this.getY() + ICON_OFFSET);
		}
	}

	public static final class BackButton extends StripButton {
		BackButton() {
			super(Component.translatable("gui.back"));
		}

		@Override
		public void onPress(InputWithModifiers input) {
			Minecraft client = Minecraft.getInstance();
			if (client.player == null) {
				return;
			}
			activeReturnScreen = null;
			pendingReturnToInventory = false;
			client.player.connection.send(new ServerboundContainerClosePacket(client.player.containerMenu.containerId));
			client.player.containerMenu = client.player.inventoryMenu;
			client.gui.setScreen(new InventoryScreen(client.player));
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			this.extractDefaultSprite(graphics);
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACK_ICON_SPRITE, this.getX() + 4, this.getY() + 1, 16, 16);
		}
	}

	public static void register() {
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (!level.isClientSide() || player.isSpectator() || !ClientNetworking.isServerModPresent()) {
				return InteractionResult.PASS;
			}
			return PortableWorkstation.fromItem(player.getItemInHand(hand).getItem()) != null
					? InteractionResult.SUCCESS
					: InteractionResult.PASS;
		});

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) {
				pendingReturnToInventory = false;
				activeReturnScreen = null;
				attachWorkstationStrip(client, (AbstractContainerScreen<?>) screen);
			} else if (isWorkstationScreen(screen)) {
				if (pendingReturnToInventory || screen == activeReturnScreen) {
					pendingReturnToInventory = false;
					activeReturnScreen = screen;
					attachBackButton((AbstractContainerScreen<?>) screen);
				}
			} else {
				pendingReturnToInventory = false;
				activeReturnScreen = null;
			}
		});
	}

	private static void attachWorkstationStrip(Minecraft client, AbstractContainerScreen<?> screen) {
		if (!ModConfig.get().inventoryWorkstations || !ClientNetworking.isServerModPresent()) {
			return;
		}

		Map<PortableWorkstation, WorkstationButton> buttons = new EnumMap<>(PortableWorkstation.class);
		List<AbstractWidget> widgets = Screens.getWidgets(screen);
		for (PortableWorkstation workstation : PortableWorkstation.values()) {
			WorkstationButton button = new WorkstationButton(workstation);
			buttons.put(workstation, button);
			widgets.add(button);
		}

		Set<PortableWorkstation> available = EnumSet.noneOf(PortableWorkstation.class);
		refreshAvailable(client, available);
		updateStripLayout(screen, buttons, available);

		ScreenEvents.afterTick(screen).register(s -> {
			refreshAvailable(client, available);
			updateStripLayout(screen, buttons, available);
		});
		ScreenEvents.beforeExtract(screen).register((s, graphics, mouseX, mouseY, tickProgress) ->
				updateStripLayout(screen, buttons, available));
	}

	private static void attachBackButton(AbstractContainerScreen<?> screen) {
		BackButton backButton = new BackButton();
		Screens.getWidgets(screen).add(backButton);
		updateSingleButtonLayout(screen, backButton);

		ScreenEvents.beforeExtract(screen).register((s, graphics, mouseX, mouseY, tickProgress) ->
				updateSingleButtonLayout(screen, backButton));
		ScreenEvents.remove(screen).register(s -> {
			if (activeReturnScreen == s) {
				activeReturnScreen = null;
			}
		});
	}

	private static void refreshAvailable(Minecraft client, Set<PortableWorkstation> available) {
		available.clear();
		Player player = client.player;
		if (player != null && ModConfig.get().inventoryWorkstations && ClientNetworking.isServerModPresent()) {
			available.addAll(PortableWorkstation.findAvailable(player, ModConfig.get().toSearchOptions()));
		}
	}

	private static void updateStripLayout(
			AbstractContainerScreen<?> screen,
			Map<PortableWorkstation, WorkstationButton> buttons,
			Set<PortableWorkstation> available
	) {
		boolean recipeBookOpen = isRecipeBookVisible(screen);
		boolean hideAll = isHiddenByNarrowRecipeBook(screen, recipeBookOpen);
		ContainerPos pos = (ContainerPos) screen;

		int index = 0;
		for (PortableWorkstation workstation : PortableWorkstation.values()) {
			WorkstationButton button = buttons.get(workstation);
			if (button == null) {
				continue;
			}
			boolean show = !hideAll && available.contains(workstation);
			button.setShown(show);
			if (show) {
				positionSlotButton(button, pos, recipeBookOpen, index++);
			}
		}
	}

	private static void updateSingleButtonLayout(AbstractContainerScreen<?> screen, StripButton button) {
		boolean recipeBookOpen = isRecipeBookVisible(screen);
		boolean show = !isHiddenByNarrowRecipeBook(screen, recipeBookOpen);
		button.setShown(show);
		if (show) {
			positionSlotButton(button, (ContainerPos) screen, recipeBookOpen, 0);
		}
	}

	private static void positionSlotButton(StripButton button, ContainerPos pos, boolean horizontalTop, int index) {
		int leftPos = pos.inventorytweaks$getLeftPos();
		int topPos = pos.inventorytweaks$getTopPos();
		if (horizontalTop) {
			button.setPosition(
					leftPos + EDGE_GAP + index * BUTTON_SIZE,
					Math.max(EDGE_GAP, topPos - EDGE_GAP - BUTTON_SIZE)
			);
		} else {
			button.setPosition(
					Math.max(EDGE_GAP, leftPos - EDGE_GAP - BUTTON_SIZE),
					topPos + EDGE_GAP + index * BUTTON_SIZE
			);
		}
	}

	private static boolean isRecipeBookVisible(Screen screen) {
		return screen instanceof RecipeBookAccess recipeAccess && recipeAccess.inventorytweaks$isRecipeBookVisible();
	}

	private static boolean isHiddenByNarrowRecipeBook(Screen screen, boolean recipeBookOpen) {
		return recipeBookOpen && screen instanceof RecipeBookAccess recipeAccess && recipeAccess.inventorytweaks$isWidthTooNarrow();
	}

	private static boolean isWorkstationScreen(Screen screen) {
		return screen instanceof CraftingScreen
				|| screen instanceof StonecutterScreen
				|| screen instanceof LoomScreen
				|| screen instanceof SmithingScreen
				|| screen instanceof CartographyTableScreen
				|| screen instanceof GrindstoneScreen;
	}

	public static boolean isOverButton(Screen screen, double mouseX, double mouseY) {
		for (AbstractWidget widget : Screens.getWidgets(screen)) {
			if (widget instanceof StripButton button && button.isMouseOver(mouseX, mouseY)) {
				return true;
			}
		}
		return false;
	}
}
