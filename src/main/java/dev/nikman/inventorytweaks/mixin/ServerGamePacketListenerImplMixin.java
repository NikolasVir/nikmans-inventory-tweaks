package dev.nikman.inventorytweaks.mixin;

import dev.nikman.inventorytweaks.pickblock.RecursivePickBlock;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
	@Shadow
	public ServerPlayer player;

	@Inject(method = "tryPickItem", at = @At("TAIL"))
	private void inventorytweaks$recursivePickBlock(ItemStack itemStack, CallbackInfo ci) {
		if (!itemStack.isItemEnabled(this.player.level().enabledFeatures())
				|| this.player.hasInfiniteMaterials()
				|| this.player.getInventory().findSlotMatchingItem(itemStack) != -1) {
			return;
		}
		if (RecursivePickBlock.tryPickFromNestedContainers(this.player, itemStack)) {
			this.player.connection.send(new ClientboundSetHeldSlotPacket(this.player.getInventory().getSelectedSlot()));
			this.player.inventoryMenu.broadcastChanges();
		}
	}
}
