package dev.rightshand;

import dev.rightshand.region.ServerRegions;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * A message of the optional server plugin, see {@link ServerRegions}. Listening is all it takes: Fabric tells the server
 * which messages the client understands, and the mod never sends one itself.
 */
record PluginMessage(byte[] data) implements CustomPacketPayload {
	private static final Type<PluginMessage> TYPE = new Type<>(Identifier.fromNamespaceAndPath(RightsHandClient.ID, ServerRegions.CHANNEL));
	private static final StreamCodec<RegistryFriendlyByteBuf, PluginMessage> CODEC = CustomPacketPayload.codec(
			(message, buffer) -> buffer.writeBytes(message.data), buffer -> {
				byte[] data = new byte[buffer.readableBytes()];
				buffer.readBytes(data);
				return new PluginMessage(data);
			});

	static void register(Consumer<byte[]> receiver) {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
		ClientPlayNetworking.registerGlobalReceiver(TYPE, (message, context) -> receiver.accept(message.data));
	}

	@Override
	public Type<PluginMessage> type() {
		return TYPE;
	}
}
