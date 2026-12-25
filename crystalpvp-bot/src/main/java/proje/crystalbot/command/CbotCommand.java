package proje.crystalbot.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.BotSettings;
import proje.crystalbot.bot.Kit;
import proje.crystalbot.bot.Spot;

/** {@code /cbot} komutu. Ayarlar tüm botlara uygulanır. */
public final class CbotCommand {
	private static final SuggestionProvider<CommandSourceStack> SKILLS = (context, builder) ->
		SharedSuggestionProvider.suggest(Arrays.stream(Skill.values()).map(s -> s.id), builder);

	private CbotCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(
			Commands.literal("cbot")
				.requires(CbotCommand::allowed)
				.executes(CbotCommand::help)
				.then(
					Commands.literal("baslat")
						.executes(c -> spawn(c, Skill.ORTA))
						.then(Commands.argument("seviye", StringArgumentType.word()).suggests(SKILLS).executes(c -> {
							Skill skill = skill(c);
							return skill == null ? 0 : spawn(c, skill);
						}))
				)
				.then(Commands.literal("sil").executes(CbotCommand::remove))
				.then(Commands.literal("seviye").then(Commands.argument("seviye", StringArgumentType.word()).suggests(SKILLS).executes(c -> {
					Skill skill = skill(c);
					return skill == null ? 0 : change(c, s -> s.skill = skill, "Seviye: " + skill.id);
				})))
				.then(Commands.literal("dur").executes(c -> change(c, s -> s.paused = true, "Bot durdu")))
				.then(Commands.literal("devam").executes(c -> change(c, s -> s.paused = false, "Bot dövüşe devam ediyor")))
				.then(Commands.literal("totem").then(Commands.argument("adet", IntegerArgumentType.integer(0, 24)).executes(c -> {
					int count = IntegerArgumentType.getInteger(c, "adet");
					return change(c, s -> s.totems = count, "Bot bir sonraki doğuşta " + count + " totem taşıyacak");
				})))
				.then(Commands.literal("canlanma").then(Commands.argument("acik", BoolArgumentType.bool()).executes(c -> {
					boolean on = BoolArgumentType.getBool(c, "acik");
					return change(c, s -> s.respawnTicks = on ? 60 : -1, on ? "Bot ölünce geri gelecek" : "Bot ölünce geri gelmeyecek");
				})))
				.then(Commands.literal("kit").executes(CbotCommand::kit))
		);
	}

	private static boolean allowed(CommandSourceStack source) {
		if (((PermissionCheck)Commands.LEVEL_GAMEMASTERS).check(source.permissions())) {
			return true;
		}
		ServerPlayer player = source.getPlayer();
		return player != null && source.getServer().isSingleplayerOwner(player.nameAndId());
	}

	private static int help(CommandContext<CommandSourceStack> c) {
		for (String line : List.of(
			"/cbot baslat [kolay|orta|zor|usta] - bot çağır",
			"/cbot kit - aynı kiti sen de al",
			"/cbot seviye <seviye> - zorluğu değiştir",
			"/cbot dur | devam - dövüşü duraklat / sürdür",
			"/cbot totem <adet> - botun totem sayısı",
			"/cbot canlanma <true|false> - ölünce geri gelsin mi",
			"/cbot sil - botları kaldır"
		)) {
			c.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.AQUA), false);
		}
		return 1;
	}

	private static Skill skill(CommandContext<CommandSourceStack> c) {
		String id = StringArgumentType.getString(c, "seviye");
		Skill skill = Skill.byId(id);
		if (skill == null) {
			c.getSource().sendFailure(Component.literal("Böyle bir seviye yok: " + id + " (kolay, orta, zor, usta)"));
		}
		return skill;
	}

	private static int spawn(CommandContext<CommandSourceStack> c, Skill skill) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		ServerLevel level = player.level();
		Vec3 at = Spot.before(player);
		if (at == null) {
			c.getSource().sendFailure(Component.literal("Bot çağrılamadı: önünde ya da altında basacağı yer yok"));
			return 0;
		}
		BotSettings settings = new BotSettings();
		settings.skill = skill;
		settings.opponent = player.getUUID();
		BotPlayer bot = BotManager.spawn(level, BotManager.freeName(level.getServer()), at, player.getYRot() + 180.0F, settings);
		if (bot == null) {
			c.getSource().sendFailure(Component.literal("Bot çağrılamadı"));
			return 0;
		}
		c.getSource().sendSuccess(() -> Component.literal(bot.getGameProfile().name() + " geldi. Seviye: " + skill.id).withStyle(ChatFormatting.GREEN), true);
		if (!level.isPvpAllowed()) {
			warn(c, "Bu dünyada PvP kapalı: kimse hasar almaz");
		}
		if (player.isCreative() || player.isSpectator()) {
			warn(c, "Bot sana saldırmaz, önce hayatta kalma kipine geç: /gamemode survival");
		}
		return 1;
	}

	private static void warn(CommandContext<CommandSourceStack> c, String text) {
		c.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.YELLOW), false);
	}

	private static int remove(CommandContext<CommandSourceStack> c) {
		int count = BotManager.removeAll();
		c.getSource().sendSuccess(() -> Component.literal(count == 0 ? "Silinecek bot yok" : count + " bot silindi"), true);
		return count;
	}

	private static int change(CommandContext<CommandSourceStack> c, Consumer<BotSettings> edit, String message) {
		List<BotPlayer> bots = BotManager.bots();
		if (bots.isEmpty()) {
			c.getSource().sendFailure(Component.literal("Önce bot çağır: /cbot baslat"));
			return 0;
		}
		bots.forEach(bot -> edit.accept(bot.settings()));
		c.getSource().sendSuccess(() -> Component.literal(message).withStyle(ChatFormatting.GREEN), true);
		return bots.size();
	}

	private static int kit(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		boolean kept = Kit.give(player, 10);
		String text = kept ? "Kit verildi. Eski eşyaların çantanda, sığmayan yere düştü" : "Kit verildi";
		c.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GREEN), false);
		return 1;
	}
}
