package proje.crystalbot;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.command.CbotCommand;

public final class CrystalBotMod implements ModInitializer {
	@Override
	public void onInitialize() {
		BotManager.init();
		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> CbotCommand.register(dispatcher));
	}
}
