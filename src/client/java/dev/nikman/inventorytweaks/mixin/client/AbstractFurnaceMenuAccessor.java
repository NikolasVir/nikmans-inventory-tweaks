package dev.nikman.inventorytweaks.mixin.client;

import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractFurnaceMenu.class)
public interface AbstractFurnaceMenuAccessor {
	@Invoker("canSmelt")
	boolean inventorytweaks$canSmelt(ItemStack stack);
}
