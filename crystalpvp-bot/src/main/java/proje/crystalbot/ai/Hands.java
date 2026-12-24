package proje.crystalbot.ai;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.Kit;

/** Envanter işleri: slot seçme, totem yenileme, sarf malzemesini doldurma. */
final class Hands {
	private static final int[] SUPPLY_SLOTS = {Kit.CRYSTAL, Kit.OBSIDIAN, Kit.ANCHOR, Kit.GLOWSTONE, Kit.PEARL};
	private static final Item[] SUPPLIES = {Items.END_CRYSTAL, Items.OBSIDIAN, Items.RESPAWN_ANCHOR, Items.GLOWSTONE, Items.ENDER_PEARL};

	private final BotPlayer bot;
	private int totemTimer = -1;

	Hands(BotPlayer bot) {
		this.bot = bot;
	}

	void tick() {
		this.tickTotem();
		// Antrenman botu: totem ve elma sayılı, geri kalan sarf malzemesi bitmez.
		Inventory inv = this.bot.getInventory();
		for (int i = 0; i < SUPPLIES.length; i++) {
			ItemStack stack = inv.getItem(SUPPLY_SLOTS[i]);
			if (stack.isEmpty() || stack.is(SUPPLIES[i]) && stack.getCount() * 4 < stack.getMaxStackSize()) {
				inv.setItem(SUPPLY_SLOTS[i], new ItemStack(SUPPLIES[i], SUPPLIES[i].getDefaultMaxStackSize()));
			}
		}
	}

	private void tickTotem() {
		if (this.hasTotemInOffhand()) {
			this.totemTimer = -1;
			return;
		}
		int slot = this.findTotem();
		if (slot < 0) {
			this.totemTimer = -1;
			return;
		}
		if (this.totemTimer < 0) {
			int delay = this.bot.settings().skill.totemDelay;
			this.totemTimer = delay + this.bot.getRandom().nextInt(1 + delay / 3);
			return;
		}
		if (--this.totemTimer <= 0) {
			Inventory inv = this.bot.getInventory();
			ItemStack old = this.bot.getOffhandItem();
			this.bot.setItemSlot(EquipmentSlot.OFFHAND, inv.getItem(slot));
			inv.setItem(slot, old);
			this.totemTimer = -1;
		}
	}

	boolean hasTotemInOffhand() {
		return this.bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
	}

	/** Ölümcül hasar şu an totemle karşılanır mı. */
	boolean protectedByTotem() {
		return this.hasTotemInOffhand() || this.bot.getMainHandItem().is(Items.TOTEM_OF_UNDYING);
	}

	int totemsLeft() {
		int count = this.hasTotemInOffhand() ? this.bot.getOffhandItem().getCount() : 0;
		for (ItemStack stack : this.bot.getInventory().getNonEquipmentItems()) {
			if (stack.is(Items.TOTEM_OF_UNDYING)) {
				count += stack.getCount();
			}
		}
		return count;
	}

	private int findTotem() {
		Inventory inv = this.bot.getInventory();
		int hotbar = -1;
		for (int i = Inventory.INVENTORY_SIZE - 1; i >= 0; i--) {
			if (inv.getItem(i).is(Items.TOTEM_OF_UNDYING)) {
				if (i >= Inventory.getSelectionSize()) {
					return i;
				}
				hotbar = i;
			}
		}
		return hotbar;
	}

	/** Hotbar'daki eşyayı eline alır; yoksa false. */
	boolean hold(Item item) {
		Inventory inv = this.bot.getInventory();
		if (inv.getSelectedItem().is(item)) {
			return true;
		}
		for (int i = 0; i < Inventory.getSelectionSize(); i++) {
			if (inv.getItem(i).is(item)) {
				inv.setSelectedSlot(i);
				return true;
			}
		}
		return false;
	}

	boolean has(Item item) {
		Inventory inv = this.bot.getInventory();
		for (int i = 0; i < Inventory.getSelectionSize(); i++) {
			if (inv.getItem(i).is(item)) {
				return true;
			}
		}
		return false;
	}
}
