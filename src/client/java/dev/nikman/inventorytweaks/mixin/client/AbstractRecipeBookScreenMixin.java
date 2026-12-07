package dev.nikman.inventorytweaks.mixin.client;

import dev.nikman.inventorytweaks.container.InInventoryContainerUI;
import dev.nikman.inventorytweaks.workstation.WorkstationStrip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractRecipeBookScreen.class)
public class AbstractRecipeBookScreenMixin implements WorkstationStrip.RecipeBookAccess {
	@Shadow
	@Final
	private RecipeBookComponent<?> recipeBookComponent;

	@Shadow
	private boolean widthTooNarrow;

	@Override
	public boolean inventorytweaks$isRecipeBookVisible() {
		return this.recipeBookComponent.isVisible();
	}

	@Override
	public boolean inventorytweaks$isWidthTooNarrow() {
		return this.widthTooNarrow;
	}

	@Inject(method = "hasClickedOutside", at = @At("RETURN"), cancellable = true)
	private void inventorytweaks$checkWorkstationButtons(double mx, double my, int xo, int yo, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValue()
				&& (WorkstationStrip.isOverButton((Screen) (Object) this, mx, my)
				|| InInventoryContainerUI.isOverPinnedPanel((AbstractContainerScreen<?>) (Object) this, mx, my))) {
			cir.setReturnValue(false);
		}
	}
}
