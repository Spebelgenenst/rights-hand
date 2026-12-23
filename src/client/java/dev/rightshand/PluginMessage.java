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
	private static final Type<PluginMessage> NUMBERS = type(ServerRegions.NUMBERS);
	private static final Type<PluginMessage> NAMES = type(ServerRegions.NAMES);
	private static final Type<PluginMessage> PEOPLE = type(ServerRegions.PEOPLE);

	interface Receiver {
		/** @param format the number of the channel */
		void accept(byte[] message, int format);
	}

	private static Type<PluginMessage> type(int format) {
		return new Type<>(Identifier.fromNamespaceAndPath(RightsHandClient.ID, "v" + format));
	}

	private static StreamCodec<RegistryFriendlyByteBuf, PluginMessage> codec(Type<PluginMessage> type) {
		return CustomPacketPayload.codec((message, buffer) -> buffer.writeBytes(message.data), buffer -> {
			byte[] data = new byte[buffer.readableBytes()];
			buffer.readBytes(data);
			return new PluginMessage(type, data);
		});
	}

	static void register(Receiver receiver) {
		listen(NUMBERS, ServerRegions.NUMBERS, receiver);
		listen(NAMES, ServerRegions.NAMES, receiver);
		listen(PEOPLE, ServerRegions.PEOPLE, receiver);
		PayloadTypeRegistry.serverboundPlay().register(NAMES, codec(NAMES));
		PayloadTypeRegistry.serverboundPlay().register(PEOPLE, codec(PEOPLE));
	}

	private static void listen(Type<PluginMessage> type, int format, Receiver receiver) {
		PayloadTypeRegistry.clientboundPlay().register(type, codec(type));
		ClientPlayNetworking.registerGlobalReceiver(type, (message, context) -> receiver.accept(message.data, format));
	}

	/** Whether the plugin listens, which it does since version 1.1. */
	static boolean canSend() {
		return ClientPlayNetworking.canSend(PEOPLE) || ClientPlayNetworking.canSend(NAMES);
	}

	static void send(byte[] data) {
		ClientPlayNetworking.send(new PluginMessage(ClientPlayNetworking.canSend(PEOPLE) ? PEOPLE : NAMES, data));
	}
}
