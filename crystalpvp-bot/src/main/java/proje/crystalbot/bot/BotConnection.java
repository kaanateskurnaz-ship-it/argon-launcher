package proje.crystalbot.bot;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import org.jspecify.annotations.Nullable;

/** Arkasında gerçek istemci olmayan bağlantı: giden her şeyi yutar, kopma isteğini uygular. */
public final class BotConnection extends Connection {
	private @Nullable PacketListener listener;
	private @Nullable DisconnectionDetails details;
	private boolean open = true;
	private boolean handled;

	public BotConnection() {
		super(PacketFlow.SERVERBOUND);
	}

	@Override
	public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocol, T packetListener) {
		this.listener = packetListener;
	}

	@Override
	public void setupOutboundProtocol(ProtocolInfo<?> protocol) {
	}

	@Override
	public void send(Packet<?> packet, @Nullable ChannelFutureListener sendListener, boolean flush) {
	}

	@Override
	public void flushChannel() {
	}

	@Override
	public void tick() {
	}

	@Override
	public boolean isConnected() {
		return this.open;
	}

	@Override
	public boolean isConnecting() {
		return false;
	}

	@Override
	public @Nullable PacketListener getPacketListener() {
		return this.listener;
	}

	@Override
	public void disconnect(Component reason) {
		this.disconnect(new DisconnectionDetails(reason));
	}

	@Override
	public void disconnect(DisconnectionDetails reason) {
		if (this.details == null) {
			this.details = reason;
		}
		this.open = false;
	}

	@Override
	public @Nullable DisconnectionDetails getDisconnectionDetails() {
		return this.details;
	}

	@Override
	public void setReadOnly() {
	}

	/** Oyuncu listesinden çıkarma burada olur (/kick, /cbot sil, sunucu kapanışı). */
	@Override
	public void handleDisconnection() {
		if (this.handled) {
			return;
		}
		this.handled = true;
		this.open = false;
		if (this.listener != null) {
			this.listener.onDisconnect(this.details != null ? this.details : new DisconnectionDetails(Component.literal("Bot kaldırıldı")));
		}
	}
}
