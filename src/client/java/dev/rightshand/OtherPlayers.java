package dev.rightshand;

import dev.rightshand.config.ModConfig;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.render.HandVisibility;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;

/** Which other players lose their hands. Only looks at those that are drawn, and never asks the server about them. */
public final class OtherPlayers {
	/** Regions change rarely, so somebody who stands still is not looked at in every frame. In ms. */
	private static final long REFRESH = 500;
	/** Then those that were not drawn for a while are forgotten. */
	private static final int MANY = 256;
	/** Citizens and similar plugins use this version for the UUIDs of their NPCs. */
	private static final int NPC = 2;

	private static final Map<UUID, Other> PLAYERS = new HashMap<>();

	private static final class Other {
		private final HandVisibility.Fade fade = new HandVisibility.Fade();
		private BlockPos position;
		private long looked;
		private boolean hide;
	}

	private OtherPlayers() { }

	/** For the render thread. @return how far the hands of a player have disappeared, 0 is visible */
	public static float fade(RemotePlayer player) {
		ModConfig config = RightsHandClient.config();
		if (!config.enabled || !config.otherPlayers) return 0;
		long now = System.nanoTime() / 1_000_000;
		if (PLAYERS.size() > MANY) PLAYERS.values().removeIf(other -> now - other.looked > 10 * REFRESH);
		Other other = PLAYERS.computeIfAbsent(player.getUUID(), id -> new Other());
		BlockPos position = player.blockPosition();
		if (!position.equals(other.position) || now - other.looked >= REFRESH) {
			other.position = position;
			other.looked = now;
			other.hide = hides(player, position, config);
		}
		return other.fade.move(other.hide, config.fadeMillis);
	}

	private static boolean hides(RemotePlayer player, BlockPos position, ModConfig config) {
		UUID id = player.getUUID();
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		PlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
		// Not a real player, so there are no rights either
		if (info == null || id.version() == NPC) return false;
		if (config.hideInAdventure && info.getGameMode() == GameType.ADVENTURE) return true;
		return RightsHandClient.hasNoRights(PlayerIdentity.of(player.getGameProfile().name(), id.toString(), List.of()), position);
	}

	/** Another world or server. */
	static void clear() {
		PLAYERS.clear();
	}
}
