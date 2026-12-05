package dev.nikman.inventorytweaks.mixin;

import dev.nikman.inventorytweaks.network.ModNetworking;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SimpleContainer.class)
public class SimpleContainerMixin implements ModNetworking.DirtyTrackable {
	@Unique
	private boolean inventorytweaks$dirty = true;

	@Inject(method = "setChanged", at = @At("TAIL"))
	private void inventorytweaks$onSetChanged(CallbackInfo ci) {
		this.inventorytweaks$dirty = true;
	}

	@Inject(method = "removeItemNoUpdate", at = @At("RETURN"))
	private void inventorytweaks$onRemoveItemNoUpdate(int slot, CallbackInfoReturnable<ItemStack> cir) {
		if (!cir.getReturnValue().isEmpty()) {
			this.inventorytweaks$dirty = true;
		}
	}

	@Override
	public void inventorytweaks$markDirty() {
		this.inventorytweaks$dirty = true;
	}

	@Override
	public boolean inventorytweaks$consumeDirty() {
		if (!this.inventorytweaks$dirty) {
			return false;
		}
		this.inventorytweaks$dirty = false;
		return true;
	}
}
