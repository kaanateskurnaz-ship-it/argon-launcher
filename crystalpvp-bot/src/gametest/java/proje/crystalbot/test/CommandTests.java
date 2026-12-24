package proje.crystalbot.test;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;

/** Komutları gerçek bağlantılı bir oyuncu üzerinden dener. */
public final class CommandTests {
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void playerCallsBotAndIsAttacked(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		Vec3 at = arena.at(16.5, 1.0, 10.5);
		player.teleportTo(at.x, at.y, at.z);
		player.setYRot(0.0F);
		helper.runBeforeTestEnd(() -> helper.getLevel().getServer().getPlayerList().remove(player));

		this.run(player, "cbot kit");
		arena.check(player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && player.getItemBySlot(EquipmentSlot.CHEST).is(Items.NETHERITE_CHESTPLATE), "kit oyuncuya verilmeli");
		// Başka testlerin botlarıyla karışmasın diye bu oyuncuya ait botu bul
		this.run(player, "cbot baslat kolay");
		BotPlayer bot = BotManager.bots().stream().filter(b -> player.getUUID().equals(b.settings().opponent)).findFirst().orElse(null);
		arena.check(bot != null, "bot gelmeli");
		helper.runBeforeTestEnd(() -> BotManager.remove(bot.getGameProfile().name()));
		arena.check(bot.settings().skill == Skill.KOLAY, "seviye kolay olmalı");
		double distance = bot.distanceTo(player);
		arena.check(distance > 5.0 && distance < 9.0, "bot oyuncunun 7 blok önünde doğmalı: " + distance);
		helper.succeedWhen(() -> arena.check(player.getHealth() < 20.0F || player.getAbsorptionAmount() > 0.0F || !player.isAlive(), "bot saldırmalı"));
	}

	private void run(ServerPlayer player, String command) {
		CommandSourceStack source = player.createCommandSourceStack().withPermission(LevelBasedPermissionSet.OWNER);
		player.level().getServer().getCommands().performPrefixedCommand(source, command);
	}
}
