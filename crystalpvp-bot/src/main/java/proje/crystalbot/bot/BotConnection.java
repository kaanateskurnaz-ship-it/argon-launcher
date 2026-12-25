package proje.crystalbot.bot;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import org.jspecify.annotations.Nullable;

/**
 * Arkasında gerçek istemci olmayan bağlantı: giden her şeyi yutar. Açılış ve kopma vanilla yolundan geçer ki Fabric ve
 * diğer modlar botun çıktığını görsün, onu bellekte tutmasın.
 */
public final class BotConnection extends Connection {
	public BotConnection() {
		super(PacketFlow.SERVERBOUND);
		// kanal açılırken kendini Connection'a tanıtır
		new EmbeddedChannel(this);
	}

	/** İstemcinin yapacağı tek iş: "bağlantın kesildi" (/kick, /cbot sil, sunucu kapanışı) gelince kanalı kapatmak. */
	@Override
	public void send(Packet<?> packet, @Nullable ChannelFutureListener sendListener, boolean flush) {
		if (packet instanceof ClientboundDisconnectPacket kick) {
			this.disconnect(kick.reason());
		}
	}
}
