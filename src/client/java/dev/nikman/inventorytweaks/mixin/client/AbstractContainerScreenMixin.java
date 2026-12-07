package dev.nikman.inventorytweaks.mixin.client;

import dev.nikman.inventorytweaks.container.ContainerIndicatorOverlay;
import dev.nikman.inventorytweaks.container.InInventoryContainerUI;
import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin implements WorkstationStrip.ContainerPos, InventorySorter.ScreenAccess {
	@Shadow
	protected int leftPos;

	@Shadow
	protected int topPos;

	@Shadow
	protected @Nullable Slot hoveredSlot;

	@Shadow
	protected boolean isQuickCrafting;

	@Shadow
	protected Set<Slot> quickCraftSlots;

	@Shadow
	protected abstract void slotClicked(Slot slot, int slotId, int buttonNum, ContainerInput containerInput);

	@Shadow
	private @Nullable Slot getHoveredSlot(double x, double y) {
		throw new AssertionError();
	}

	@Override
	public int inventorytweaks$getLeftPos() {
		return this.leftPos;
	}

	@Override
	public int inventorytweaks$getTopPos() {
		return this.topPos;
	}

	@Override
	public @Nullable Slot inventorytweaks$getHoveredSlot() {
		return this.hoveredSlot;
	}

	@Override
	public @Nullable Slot inventorytweaks$getSlotAt(double mouseX, double mouseY) {
		return this.getHoveredSlot(mouseX, mouseY);
	}

	@Override
	public void inventorytweaks$clickSlot(Slot slot, int buttonNum, ContainerInput containerInput) {
		this.slotClicked(slot, slot.index, buttonNum, containerInput);
	}

	@Override
	public void inventorytweaks$cancelQuickCraft() {
		this.isQuickCrafting = false;
		this.quickCraftSlots.clear();
	}

	@Inject(method = "hasClickedOutside", at = @At("RETURN"), cancellable = true)
	private void inventorytweaks$checkWorkstationButtons(double mx, double my, int xo, int yo, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValue()
				&& (WorkstationStrip.isOverButton((Screen) (Object) this, mx, my)
				|| InInventoryContainerUI.isOverPinnedPanel((AbstractContainerScreen<?>) (Object) this, mx, my))) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "getHoveredSlot", at = @At("HEAD"), cancellable = true)
	private void inventorytweaks$blockBaseHoverBehindPinnedPanel(double x, double y, CallbackInfoReturnable<@Nullable Slot> cir) {
		if (InInventoryContainerUI.isOverPinnedPanel((AbstractContainerScreen<?>) (Object) this, x, y)) {
			cir.setReturnValue(null);
		}
	}

	@Inject(method = "extractCarriedItem", at = @At("HEAD"))
	private void inventorytweaks$renderContainerPanels(
			GuiGraphicsExtractor graphics,
			int mouseX,
			int mouseY,
			CallbackInfo ci
	) {
		InInventoryContainerUI.renderPanels((AbstractContainerScreen<?>) (Object) this, graphics, mouseX, mouseY);
	}

	@Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
	private void inventorytweaks$extractPinnedPanelTooltip(
			GuiGraphicsExtractor graphics,
			int mouseX,
			int mouseY,
			CallbackInfo ci
	) {
		if (InInventoryContainerUI.extractTooltip((AbstractContainerScreen<?>) (Object) this, graphics, mouseX, mouseY)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractSlot", at = @At("TAIL"))
	private void inventorytweaks$renderContainerIndicator(
			GuiGraphicsExtractor graphics,
			Slot slot,
			int mouseX,
			int mouseY,
			CallbackInfo ci
	) {
		ContainerIndicatorOverlay.renderSlotIndicator((AbstractContainerScreen<?>) (Object) this, graphics, slot);
	}
}
