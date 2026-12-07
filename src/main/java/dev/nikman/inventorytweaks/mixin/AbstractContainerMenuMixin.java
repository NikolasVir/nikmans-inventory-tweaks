package dev.nikman.inventorytweaks.mixin;

import dev.nikman.inventorytweaks.container.ContainerInsert;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin {
	@Shadow
	protected abstract SlotAccess createCarriedSlotAccess();

	@Inject(method = "tryItemClickBehaviourOverride", at = @At("HEAD"), cancellable = true)
	private void inventorytweaks$quickContainerInsert(
			Player player,
			ClickAction clickAction,
			Slot slot,
			ItemStack clicked,
			ItemStack carried,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (clickAction != ClickAction.SECONDARY || clicked.isEmpty() || carried.isEmpty()) {
			return;
		}
		if (ContainerInsert.tryRightClickInsert(
				player,
				slot,
				clicked,
				carried,
				this.createCarriedSlotAccess(),
				(AbstractContainerMenu) (Object) this
		)) {
			cir.setReturnValue(true);
		}
	}
}
