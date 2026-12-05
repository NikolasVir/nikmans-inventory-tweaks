package dev.nikman.inventorytweaks.mixin.client;

import dev.nikman.inventorytweaks.workstation.WorkstationStrip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public class AbstractContainerScreenMixin implements WorkstationStrip.ContainerPos {
	@Shadow
	protected int leftPos;

	@Shadow
	protected int topPos;

	@Override
	public int inventorytweaks$getLeftPos() {
		return this.leftPos;
	}

	@Override
	public int inventorytweaks$getTopPos() {
		return this.topPos;
	}

	@Inject(method = "hasClickedOutside", at = @At("RETURN"), cancellable = true)
	private void inventorytweaks$checkWorkstationButtons(double mx, double my, int xo, int yo, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValue() && WorkstationStrip.isOverButton((Screen) (Object) this, mx, my)) {
			cir.setReturnValue(false);
		}
	}
}
