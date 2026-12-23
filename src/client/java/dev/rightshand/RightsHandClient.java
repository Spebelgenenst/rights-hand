package dev.rightshand;

import com.mojang.blaze3d.platform.InputConstants;
import dev.rightshand.config.ConfigScreen;
import dev.rightshand.config.ModConfig;
import dev.rightshand.config.RegionStore;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Rights;
import dev.rightshand.render.AreaOverlay;
import dev.rightshand.render.GhostArmLayer;
import dev.rightshand.render.HandVisibility;
import java.util.List;
import java.util.regex.Pattern;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.GameType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Connects the region logic with the game: ticks, chat, keys and the server connection. */
public final class RightsHandClient implements ClientModInitializer {
	public static final String ID = "rightshand";
	public static final Logger LOGGER = LoggerFactory.getLogger("Rights Hand");

	private static final int SAVE_INTERVAL = 20 * 60;
	/** WorldGuard's default deny messages, from the deny-message flag and from build-permission-nodes. */
	private static final Pattern DENY_MESSAGE = Pattern.compile(
			"^(?:Hey! Sorry, but you can't .+ here\\.|Sorry, but you are not permitted to do that here\\.)$");
	/** The world name inside the click actions of WorldGuard's region info. */
	private static final Pattern WORLD_NAME = Pattern.compile("^/rg \\w+ -w \"([^\"]+)\" ");

	private static ModConfig config;
	private static RegionTracker tracker;
	private static RegionStore store;
	private static ClientLevel level;
	private static PlayerIdentity identity;
	/** Whether the server offers {@code /rg} to this player. */
	private static boolean commandListed;
	private static Rights rights = Rights.UNKNOWN;

	private static BlockPos lastPosition;
	private static int lastVersion;
	private static int ticks;

	@Override
	public void onInitializeClient() {
		config = ModConfig.load();
		tracker = new RegionTracker(RightsHandClient::send, RightsHandClient::storedWorld);

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "keys"));
		KeyMapping settingsKey = key("settings", InputConstants.KEY_K, category);
		KeyMapping toggleKey = key("toggle", InputConstants.UNKNOWN.getValue(), category);
		KeyMapping overlayKey = key("overlay", InputConstants.KEY_H, category);
		KeyMapping recheckKey = key("recheck", InputConstants.UNKNOWN.getValue(), category);

		ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
			while (settingsKey.consumeClick()) minecraft.gui.setScreen(new ConfigScreen(null));
			while (toggleKey.consumeClick()) toggle(minecraft);
			while (overlayKey.consumeClick()) toggleOverlay(minecraft);
			while (recheckKey.consumeClick()) recheck(minecraft);
			tick(minecraft);
			tickOverlay(minecraft);
		});
		ClientChunkEvents.CHUNK_LOAD.register((chunkLevel, chunk) -> AreaOverlay.chunkLoaded(chunk.getPos().x(), chunk.getPos().z()));
		ClientPlayConnectionEvents.JOIN.register((connection, packets, minecraft) -> join(minecraft));
		ClientLifecycleEvents.CLIENT_STOPPING.register(minecraft -> {
			leave();
			RegionStore.finishSaving();
		});
		ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> !receive(message));
		ClientSendMessageEvents.COMMAND.register(RightsHandClient::playerCommand);

		LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof AvatarRenderer<?> avatarRenderer) helper.register(new GhostArmLayer(avatarRenderer));
		});
	}

	private static KeyMapping key(String name, int code, KeyMapping.Category category) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping("key." + ID + "." + name, code, category));
	}

	public static ModConfig config() {
		return config;
	}

	/** Whether the player has rights where they stand, UNKNOWN outside of servers with WorldGuard. */
	public static Rights rights() {
		return rights;
	}

	public static RegionTracker tracker() {
		return tracker;
	}

	/** Back to the default settings. */
	public static void resetConfig() {
		config = new ModConfig();
	}

	public static void settingsChanged() {
		identity = null;
		lastPosition = null;
	}

	public static void setCommandListed(boolean listed) {
		commandListed = listed;
	}

	private static void join(Minecraft minecraft) {
		if (store != null) leave();
		ServerData server = minecraft.getCurrentServer();
		store = server == null || minecraft.hasSingleplayerServer() ? null : new RegionStore(server.ip);
		level = minecraft.level;
		tracker.changeServer(guessWorld());
		settingsChanged();
	}

	private static void leave() {
		if (store != null) store.saveIfChanged();
		store = null;
		level = null;
		commandListed = false;
		rights = Rights.UNKNOWN;
		tracker.changeServer(null);
	}

	private static void tick(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		// Not in the disconnect event: it can come from the network thread, and the game drops all queued tasks while leaving
		if (player == null && store != null) leave();
		if (player == null || store == null || !config.enabled) {
			rights = Rights.UNKNOWN;
			return;
		}
		if (minecraft.level != level) {
			level = minecraft.level;
			tracker.changeWorld(guessWorld());
			lastPosition = null;
		}

		BlockPos position = player.blockPosition();
		long now = now();
		RegionTracker.Settings settings = config.trackerSettings();
		if (player.isAlive() && commandListed) {
			tracker.tick(position.getX(), position.getY(), position.getZ(), now, settings);
		}

		// Nothing moved and nothing was learned: the answer is still the same. Once per second is for expiring deny messages.
		int version = tracker.map().version();
		if (!position.equals(lastPosition) || version != lastVersion || ticks % 20 == 0) {
			lastPosition = position;
			lastVersion = version;
			update(player, position, now, settings);
		}
		if (++ticks % SAVE_INTERVAL == 0) store.saveIfChanged();
	}

	private static PlayerIdentity identity(LocalPlayer player) {
		if (identity == null) {
			identity = PlayerIdentity.of(player.getGameProfile().name(), player.getUUID().toString(), config.groupList());
		}
		return identity;
	}

	private static void tickOverlay(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		if (player == null || store == null || !config.enabled || !config.overlay && !config.overlayOwn || !config.overlayInAdventure && isAdventure()) {
			AreaOverlay.clear();
		} else {
			AreaOverlay.tick(minecraft.level, player.blockPosition(), tracker.areas(), identity(player), config);
		}
	}

	private static void update(LocalPlayer player, BlockPos position, long now, RegionTracker.Settings settings) {
		Rights before = rights;
		rights = tracker.rights(position.getX(), position.getY(), position.getZ(), now, identity(player), config.right, settings);
		if (config.showNotice && before != rights && rights != Rights.UNKNOWN && (before != Rights.UNKNOWN || rights == Rights.DENIED)) {
			player.sendOverlayMessage(Component.translatable(rights == Rights.DENIED ? "rightshand.notice.denied" : "rightshand.notice.allowed"));
		}
	}

	/** @return true if the message is an answer to the mod and should not be shown */
	private static boolean receive(Component message) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || store == null || !config.enabled) return false;

		String text = message.getString();
		RegionTracker.Settings settings = config.trackerSettings();
		if (isDenyMessage(text)) {
			BlockPos position = player.blockPosition();
			tracker.denied(position.getX(), position.getY(), position.getZ(), now(), settings);
			lastPosition = null;
			return false;
		}
		List<String> lines = text.lines().toList();
		return !lines.isEmpty() && tracker.message(lines, worldName(message), now(), settings);
	}

	private static boolean isDenyMessage(String text) {
		if (DENY_MESSAGE.matcher(text.trim()).matches()) return true;
		for (String custom : config.denyMessageList()) {
			if (text.contains(custom)) return true;
		}
		return false;
	}

	private static String worldName(Component message) {
		if (message.getStyle().getClickEvent() instanceof ClickEvent.RunCommand(String command)) {
			var matcher = WORLD_NAME.matcher(command.startsWith("/") ? command : "/" + command);
			if (matcher.find()) return matcher.group(1);
		}
		for (Component part : message.getSiblings()) {
			String name = worldName(part);
			if (name != null) return name;
		}
		return null;
	}

	private static void playerCommand(String command) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || store == null || !config.enabled) return;
		BlockPos position = player.blockPosition();
		tracker.playerCommand(command, position.getX(), position.getY(), position.getZ(), now());
	}

	private static void send(String command) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) player.connection.send(new ServerboundChatCommandPacket(command));
	}

	private static RegionMap storedWorld(String name) {
		return store.world(name, level.dimension().identifier().toString());
	}

	private static RegionMap guessWorld() {
		return store == null || level == null ? null : store.guess(level.dimension().identifier().toString());
	}

	private static void toggle(Minecraft minecraft) {
		config.enabled = !config.enabled;
		config.save();
		settingsChanged();
		if (minecraft.player != null) {
			minecraft.player.sendOverlayMessage(Component.translatable(config.enabled ? "rightshand.notice.on" : "rightshand.notice.off"));
		}
	}

	private static void toggleOverlay(Minecraft minecraft) {
		// Everything, only areas without rights, only own regions, nothing
		int state = (config.overlay ? config.overlayOwn ? 0 : 1 : config.overlayOwn ? 2 : 3) + 1 & 3;
		config.overlay = state < 2;
		config.overlayOwn = state % 2 == 0;
		config.save();
		if (minecraft.player != null) {
			String name = config.overlay ? config.overlayOwn ? "all" : "denied" : config.overlayOwn ? "own" : "off";
			boolean hidden = !name.equals("off") && !config.overlayInAdventure && isAdventure();
			minecraft.player.sendOverlayMessage(Component.translatable("rightshand.notice.overlay_" + (hidden ? "hidden" : name)));
		}
	}

	private static void recheck(Minecraft minecraft) {
		if (minecraft.player == null) return;
		BlockPos position = minecraft.player.blockPosition();
		tracker.recheck(position.getX(), position.getY(), position.getZ(), config.trackerSettings());
		minecraft.player.sendOverlayMessage(Component.translatable("rightshand.notice.recheck"));
	}

	private static long now() {
		return System.nanoTime() / 1_000_000;
	}

	/** For the render thread, once per frame part. */
	public static float fade() {
		return HandVisibility.fade(rights == Rights.DENIED || hiddenByAdventure(), config.fadeMillis);
	}

	private static boolean hiddenByAdventure() {
		return config.enabled && config.hideInAdventure && isAdventure();
	}

	private static boolean isAdventure() {
		MultiPlayerGameMode gameMode = Minecraft.getInstance().gameMode;
		return gameMode != null && gameMode.getPlayerMode() == GameType.ADVENTURE;
	}
}
