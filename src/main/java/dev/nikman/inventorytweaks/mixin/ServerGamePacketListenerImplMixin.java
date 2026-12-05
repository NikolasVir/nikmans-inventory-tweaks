package dev.nikman.inventorytweaks.mixin;

import dev.nikman.inventorytweaks.pickblock.RecursivePickBlock;
import dev.nikman.inventorytweaks.refill.AutoRefill;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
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
			AutoRefill.syncSnapshot(this.player);
			return;
		}
		if (RecursivePickBlock.tryPickFromNestedContainers(this.player, itemStack)) {
			this.player.connection.send(new ClientboundSetHeldSlotPacket(this.player.getInventory().getSelectedSlot()));
			this.player.inventoryMenu.broadcastChanges();
		}
		AutoRefill.syncSnapshot(this.player);
	}

	@Inject(method = "handleContainerClick", at = @At("TAIL"))
	private void inventorytweaks$syncAfterContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
		AutoRefill.syncSnapshot(this.player);
	}

	@Inject(method = "handleContainerClose", at = @At("TAIL"))
	private void inventorytweaks$syncAfterContainerClose(ServerboundContainerClosePacket packet, CallbackInfo ci) {
		AutoRefill.syncSnapshot(this.player);
	}

	@Inject(method = "handlePlaceRecipe", at = @At("TAIL"))
	private void inventorytweaks$syncAfterPlaceRecipe(ServerboundPlaceRecipePacket packet, CallbackInfo ci) {
		AutoRefill.syncSnapshot(this.player);
	}

	@Inject(method = "handleSetCarriedItem", at = @At("TAIL"))
	private void inventorytweaks$syncAfterHotbarChange(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
		AutoRefill.syncSnapshot(this.player);
	}

	@Inject(method = "handlePlayerAction", at = @At("RETURN"))
	private void inventorytweaks$syncAfterOffhandSwap(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
		if (packet.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
			AutoRefill.syncSnapshot(this.player);
		}
	}
}
