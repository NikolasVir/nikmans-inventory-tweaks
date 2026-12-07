package dev.nikman.inventorytweaks.workstation;

import dev.nikman.inventorytweaks.container.ContainerSearch;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Predicate;

public enum PortableWorkstation {
	CRAFTING_TABLE(Items.CRAFTING_TABLE, "container.crafting", Stats.INTERACT_WITH_CRAFTING_TABLE,
			(id, inv, access, valid) -> new CraftingMenu(id, inv, access) {
				@Override
				public boolean stillValid(Player p) {
					return valid.test(p);
				}
			}),
	STONECUTTER(Items.STONECUTTER, "container.stonecutter", Stats.INTERACT_WITH_STONECUTTER,
			(id, inv, access, valid) -> new StonecutterMenu(id, inv, access) {
				@Override
				public boolean stillValid(Player p) {
					return valid.test(p);
				}
			}),
	LOOM(Items.LOOM, "container.loom", Stats.INTERACT_WITH_LOOM,
			(id, inv, access, valid) -> new LoomMenu(id, inv, access) {
				@Override
				public boolean stillValid(Player p) {
					return valid.test(p);
				}
			}),
	SMITHING_TABLE(Items.SMITHING_TABLE, "container.upgrade", Stats.INTERACT_WITH_SMITHING_TABLE,
			(id, inv, access, valid) -> new SmithingMenu(id, inv, access) {
				@Override
				public boolean stillValid(Player p) {
					return valid.test(p);
				}
			}),
	CARTOGRAPHY_TABLE(Items.CARTOGRAPHY_TABLE, "container.cartography_table", Stats.INTERACT_WITH_CARTOGRAPHY_TABLE,
			(id, inv, access, valid) -> new CartographyTableMenu(id, inv, access) {
				@Override
				public boolean stillValid(Player p) {
					return valid.test(p);
				}
			}),
	GRINDSTONE(Items.GRINDSTONE, "container.grindstone_title", Stats.INTERACT_WITH_GRINDSTONE,
			(id, inv, access, valid) -> new GrindstoneMenu(id, inv, access) {
				@Override
				public boolean stillValid(Player p) {
					return valid.test(p);
				}
			});

	private static final PortableWorkstation[] VALUES = values();

	public static final StreamCodec<ByteBuf, PortableWorkstation> STREAM_CODEC = ByteBufCodecs.idMapper(
			ordinal -> ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : CRAFTING_TABLE,
			PortableWorkstation::ordinal
	);

	private final Item item;
	private final Component containerTitle;
	private final Identifier interactionStat;
	private final MenuFactory menuFactory;

	@FunctionalInterface
	private interface MenuFactory {
		AbstractContainerMenu create(int containerId, Inventory inventory, ContainerLevelAccess access, Predicate<Player> stillValid);
	}

	PortableWorkstation(Item item, String titleKey, Identifier interactionStat, MenuFactory menuFactory) {
		this.item = item;
		this.containerTitle = Component.translatable(titleKey);
		this.interactionStat = interactionStat;
		this.menuFactory = menuFactory;
	}

	public static void registerUseHandler() {
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (level.isClientSide() || player.isSpectator() || !(player instanceof ServerPlayer serverPlayer)) {
				return InteractionResult.PASS;
			}
			PortableWorkstation workstation = fromItem(player.getItemInHand(hand).getItem());
			if (workstation == null) {
				return InteractionResult.PASS;
			}
			workstation.open(serverPlayer);
			return InteractionResult.SUCCESS;
		});
	}

	public Item item() {
		return this.item;
	}

	public Component displayName() {
		return this.item.getName(this.item.getDefaultInstance());
	}

	public void open(ServerPlayer player) {
		ContainerLevelAccess access = new ContainerLevelAccess() {
			@Override
			public <T> Optional<T> evaluate(BiFunction<Level, BlockPos, T> action) {
				return Optional.of(action.apply(player.level(), player.blockPosition()));
			}
		};
		Predicate<Player> stillValid = p -> p.isAlive()
				&& (ContainerSearch.containsItem(p, this.item, ContainerSearch.Options.ALL)
				|| ContainerSearch.containsItemInStack(p.containerMenu.getCarried(), this.item));
		player.openMenu(new SimpleMenuProvider(
				(containerId, inventory, p) -> this.menuFactory.create(containerId, inventory, access, stillValid),
				this.containerTitle
		));
		player.awardStat(this.interactionStat);
	}

	public static @Nullable PortableWorkstation fromItem(Item item) {
		for (PortableWorkstation workstation : VALUES) {
			if (workstation.item == item) {
				return workstation;
			}
		}
		return null;
	}

	public static List<PortableWorkstation> findAvailable(Player player, ContainerSearch.Options options) {
		EnumSet<PortableWorkstation> found = EnumSet.noneOf(PortableWorkstation.class);
		ContainerSearch.search(player, options, stack -> {
			PortableWorkstation workstation = fromItem(stack.typeHolder().value());
			if (workstation != null) {
				found.add(workstation);
				if (found.size() == VALUES.length) {
					return false;
				}
			}
			return true;
		});
		return found.isEmpty() ? List.of() : new ArrayList<>(found);
	}
}
