package dev.nikman.inventorytweaks.network;

import dev.nikman.inventorytweaks.NikmansInventoryTweaks;
import dev.nikman.inventorytweaks.container.ContainerSearch;
import dev.nikman.inventorytweaks.workstation.PortableWorkstation;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ClientboundPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class ModNetworking {
	private ModNetworking() {
	}

	public interface DirtyTrackable {
		void inventorytweaks$markDirty();

		boolean inventorytweaks$consumeDirty();
	}

	public record SyncEnderChestPayload(List<ItemStack> items) implements CustomPacketPayload {
		public static final Type<SyncEnderChestPayload> TYPE = new Type<>(
				Identifier.fromNamespaceAndPath(NikmansInventoryTweaks.MOD_ID, "sync_ender_chest")
		);
		public static final StreamCodec<RegistryFriendlyByteBuf, SyncEnderChestPayload> STREAM_CODEC = StreamCodec.composite(
				ItemStack.OPTIONAL_LIST_STREAM_CODEC,
				SyncEnderChestPayload::items,
				SyncEnderChestPayload::new
		);

		static SyncEnderChestPayload fromPlayer(ServerPlayer player) {
			PlayerEnderChestContainer container = player.getEnderChestInventory();
			List<ItemStack> copies = new ArrayList<>(container.getContainerSize());
			for (int i = 0; i < container.getContainerSize(); i++) {
				copies.add(container.getItem(i).copy());
			}
			return new SyncEnderChestPayload(copies);
		}

		@Override
		public Type<SyncEnderChestPayload> type() {
			return TYPE;
		}
	}

	public record OpenWorkstationPayload(PortableWorkstation workstation) implements CustomPacketPayload {
		public static final Type<OpenWorkstationPayload> TYPE = new Type<>(
				Identifier.fromNamespaceAndPath(NikmansInventoryTweaks.MOD_ID, "open_workstation")
		);
		public static final StreamCodec<ByteBuf, OpenWorkstationPayload> STREAM_CODEC = StreamCodec.composite(
				PortableWorkstation.STREAM_CODEC,
				OpenWorkstationPayload::workstation,
				OpenWorkstationPayload::new
		);

		@Override
		public Type<OpenWorkstationPayload> type() {
			return TYPE;
		}
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(SyncEnderChestPayload.TYPE, SyncEnderChestPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(OpenWorkstationPayload.TYPE, OpenWorkstationPayload.STREAM_CODEC);

		ServerPlayNetworking.registerGlobalReceiver(OpenWorkstationPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (player.isSpectator() || !player.isAlive()) {
				return;
			}
			PortableWorkstation workstation = payload.workstation();
			if (ContainerSearch.containsItem(player, workstation.item(), ContainerSearch.Options.ALL)) {
				workstation.open(player);
			}
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> markEnderChestDirty(handler.player));
		ClientboundPlayChannelEvents.REGISTER.register((handler, sender, server, channels) -> {
			if (channels.contains(SyncEnderChestPayload.TYPE.id())) {
				markEnderChestDirty(handler.player);
			}
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> markEnderChestDirty(newPlayer));

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (!ServerPlayNetworking.canSend(player, SyncEnderChestPayload.TYPE)) {
					continue;
				}
				if (((DirtyTrackable) player.getEnderChestInventory()).inventorytweaks$consumeDirty()) {
					ServerPlayNetworking.send(player, SyncEnderChestPayload.fromPlayer(player));
				}
			}
		});
	}

	private static void markEnderChestDirty(ServerPlayer player) {
		((DirtyTrackable) player.getEnderChestInventory()).inventorytweaks$markDirty();
	}
}
