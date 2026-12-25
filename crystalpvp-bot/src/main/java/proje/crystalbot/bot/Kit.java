package proje.crystalbot.bot;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

/** Crystal PvP kiti. Hem bot hem de `/cbot kit` ile oyuncu aynı eşyaları alır. */
public final class Kit {
	public static final int SWORD = 0;
	public static final int CRYSTAL = 1;
	public static final int OBSIDIAN = 2;
	public static final int ANCHOR = 3;
	public static final int GLOWSTONE = 4;
	public static final int GAPPLE = 5;
	public static final int PEARL = 6;
	public static final int TOTEM = 7;
	public static final int PICKAXE = 8;

	private Kit() {
	}

	/** Oyuncuya kit verir. Eski eşyasından kitte olmayanlar çantasında kalır, sığmayan yere düşer; kalan varsa true. */
	public static boolean give(ServerPlayer player, int totems) {
		List<ItemStack> old = contents(player);
		equip(player, totems);
		List<ItemStack> fresh = contents(player);
		boolean kept = false;
		for (ItemStack stack : old) {
			// önceki kitten kalanlar birikmesin: yenisi verilen kadarı düşülür
			for (ItemStack same : fresh) {
				if (ItemStack.isSameItemSameComponents(repaired(stack), repaired(same))) {
					int count = Math.min(stack.getCount(), same.getCount());
					stack.shrink(count);
					same.shrink(count);
				}
			}
			kept |= !stack.isEmpty();
			player.getInventory().placeItemBackInInventory(stack);
		}
		return kept;
	}

	private static List<ItemStack> contents(ServerPlayer player) {
		List<ItemStack> list = new ArrayList<>();
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.isEmpty()) {
				list.add(stack.copy());
			}
		}
		return list;
	}

	private static ItemStack repaired(ItemStack stack) {
		ItemStack copy = stack.copyWithCount(1);
		if (copy.isDamageableItem()) {
			copy.setDamageValue(0);
		}
		return copy;
	}

	/** Çantayı boşaltıp kiti koyar. */
	public static void equip(ServerPlayer player, int totems) {
		HolderLookup.RegistryLookup<Enchantment> ench = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
		Inventory inv = player.getInventory();
		inv.clearContent();

		player.setItemSlot(EquipmentSlot.HEAD, armor(ench, Items.NETHERITE_HELMET, Enchantments.PROTECTION));
		player.setItemSlot(EquipmentSlot.CHEST, armor(ench, Items.NETHERITE_CHESTPLATE, Enchantments.PROTECTION));
		player.setItemSlot(EquipmentSlot.LEGS, armor(ench, Items.NETHERITE_LEGGINGS, Enchantments.BLAST_PROTECTION));
		ItemStack boots = armor(ench, Items.NETHERITE_BOOTS, Enchantments.PROTECTION);
		boots.enchant(ench.getOrThrow(Enchantments.FEATHER_FALLING), 4);
		player.setItemSlot(EquipmentSlot.FEET, boots);

		ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
		sword.enchant(ench.getOrThrow(Enchantments.SHARPNESS), 5);
		sword.enchant(ench.getOrThrow(Enchantments.UNBREAKING), 3);
		sword.enchant(ench.getOrThrow(Enchantments.MENDING), 1);
		ItemStack pickaxe = new ItemStack(Items.NETHERITE_PICKAXE);
		pickaxe.enchant(ench.getOrThrow(Enchantments.EFFICIENCY), 5);
		pickaxe.enchant(ench.getOrThrow(Enchantments.UNBREAKING), 3);
		pickaxe.enchant(ench.getOrThrow(Enchantments.MENDING), 1);

		inv.setItem(SWORD, sword);
		inv.setItem(CRYSTAL, new ItemStack(Items.END_CRYSTAL, 64));
		inv.setItem(OBSIDIAN, new ItemStack(Items.OBSIDIAN, 64));
		inv.setItem(ANCHOR, new ItemStack(Items.RESPAWN_ANCHOR, 64));
		inv.setItem(GLOWSTONE, new ItemStack(Items.GLOWSTONE, 64));
		inv.setItem(GAPPLE, new ItemStack(Items.GOLDEN_APPLE, 64));
		inv.setItem(PEARL, new ItemStack(Items.ENDER_PEARL, 16));
		inv.setItem(PICKAXE, pickaxe);

		int left = totems;
		if (left > 0) {
			player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
			left--;
		}
		if (left > 0) {
			inv.setItem(TOTEM, new ItemStack(Items.TOTEM_OF_UNDYING));
			left--;
		}
		int slot = 9;
		for (Item extra : new Item[] {Items.END_CRYSTAL, Items.END_CRYSTAL, Items.OBSIDIAN, Items.ENDER_PEARL, Items.EXPERIENCE_BOTTLE, Items.EXPERIENCE_BOTTLE}) {
			// totem çoksa yedeklerden kısılır
			if (slot + left < Inventory.INVENTORY_SIZE) {
				inv.setItem(slot++, new ItemStack(extra, extra.getDefaultMaxStackSize()));
			}
		}
		for (; left > 0 && slot < Inventory.INVENTORY_SIZE; left--) {
			inv.setItem(slot++, new ItemStack(Items.TOTEM_OF_UNDYING));
		}

		inv.setSelectedSlot(SWORD);
		player.removeAllEffects();
		player.setHealth(player.getMaxHealth());
		player.setAbsorptionAmount(0.0F);
		player.getFoodData().setFoodLevel(20);
		player.getFoodData().setSaturation(20.0F);
		player.clearFire();
	}

	private static ItemStack armor(HolderLookup.RegistryLookup<Enchantment> ench, Item item, ResourceKey<Enchantment> protection) {
		ItemStack stack = new ItemStack(item);
		stack.enchant(ench.getOrThrow(protection), 4);
		stack.enchant(ench.getOrThrow(Enchantments.UNBREAKING), 3);
		stack.enchant(ench.getOrThrow(Enchantments.MENDING), 1);
		return stack;
	}
}
