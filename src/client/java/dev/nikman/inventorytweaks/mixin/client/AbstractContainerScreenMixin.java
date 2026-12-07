package dev.nikman.inventorytweaks.mixin.client;

import dev.nikman.inventorytweaks.sort.InventorySorter;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin implements WorkstationStrip.ContainerPos, InventorySorter.ScreenAccess {
	@Shadow
	protected int leftPos;

	@Shadow
	protected int topPos;

	@Shadow
	protected @Nullable Slot hoveredSlot;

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

	@Inject(method = "hasClickedOutside", at = @At("RETURN"), cancellable = true)
	private void inventorytweaks$checkWorkstationButtons(double mx, double my, int xo, int yo, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValue() && WorkstationStrip.isOverButton((Screen) (Object) this, mx, my)) {
			cir.setReturnValue(false);
		}
	}
}
