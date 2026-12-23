package dev.rightshand;

import dev.rightshand.region.ServerRegions;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * A message of the optional server plugin, see {@link ServerRegions}. Listening is all it takes: Fabric tells the server
 * which messages the client understands. The mod only sends one if the player wants to have all regions.
 */
record PluginMessage(Type<PluginMessage> type, byte[] data) implements CustomPacketPayload {
	private static final Type<PluginMessage> OLD = type(ServerRegions.OLD_CHANNEL);
	private static final Type<PluginMessage> CURRENT = type(ServerRegions.CHANNEL);

	interface Receiver {
		/** @param names whether the message has names of regions instead of numbers */
		void accept(byte[] message, boolean names);
	}

	private static Type<PluginMessage> type(String channel) {
		return new Type<>(Identifier.fromNamespaceAndPath(RightsHandClient.ID, channel));
	}

	private static StreamCodec<RegistryFriendlyByteBuf, PluginMessage> codec(Type<PluginMessage> type) {
		return CustomPacketPayload.codec((message, buffer) -> buffer.writeBytes(message.data), buffer -> {
			byte[] data = new byte[buffer.readableBytes()];
			buffer.readBytes(data);
			return new PluginMessage(type, data);
		});
	}

	static void register(Receiver receiver) {
		PayloadTypeRegistry.clientboundPlay().register(OLD, codec(OLD));
		PayloadTypeRegistry.clientboundPlay().register(CURRENT, codec(CURRENT));
		PayloadTypeRegistry.serverboundPlay().register(CURRENT, codec(CURRENT));
		ClientPlayNetworking.registerGlobalReceiver(OLD, (message, context) -> receiver.accept(message.data, false));
		ClientPlayNetworking.registerGlobalReceiver(CURRENT, (message, context) -> receiver.accept(message.data, true));
	}

	/** Whether the plugin listens, which it does since version 1.1. */
	static boolean canSend() {
		return ClientPlayNetworking.canSend(CURRENT);
	}

	static void send(byte[] data) {
		ClientPlayNetworking.send(new PluginMessage(CURRENT, data));
	}
}
