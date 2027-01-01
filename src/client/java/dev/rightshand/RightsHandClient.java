package dev.rightshand;

import com.mojang.blaze3d.platform.InputConstants;
import dev.rightshand.config.ConfigScreen;
import dev.rightshand.config.ModConfig;
import dev.rightshand.config.RegionStore;
import dev.rightshand.config.ServerList;
import dev.rightshand.map.MapAreas;
import dev.rightshand.map.MapMods;
import dev.rightshand.region.PlayerIdentity;
import dev.rightshand.region.RegionMap;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Right;
import dev.rightshand.region.Rights;
import dev.rightshand.region.SeenRegions;
import dev.rightshand.region.ServerRegions;
import dev.rightshand.region.TopView;
import dev.rightshand.render.AreaOverlay;
import dev.rightshand.render.GhostArmLayer;
import dev.rightshand.render.HandVisibility;
import dev.rightshand.render.PunchyHands;
import dev.rightshand.render.RegionShapes;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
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
import net.minecraft.world.level.border.WorldBorder;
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

	/** How long to wait for the server plugin before asking with commands instead, in ms. */
	private static final long PLUGIN_TIMEOUT = 3_000;

	/** How long the server plugin may take to answer after joining, before the first command is sent in ms. */
	private static final long PLUGIN_GREETING = 500;
	private static final ServerRegions PLUGIN = new ServerRegions();

	private static ModConfig config;
	private static RegionTracker tracker;
	/** The world the plugin talks about. */
	private static ClientLevel pluginLevel;
	/** When the plugin last knew the place of the player. */
	private static long pluginKnew;
	private static long joined;
	/** Whether the player waits for the plugin to send all regions. */
	private static boolean pluginPulls;
	private static RegionStore store;
	private static ClientLevel level;
	private static PlayerIdentity identity;
	/** The address of the server, or null. */
	private static String server;
	/** Whether the server list in the settings lets the mod work here. */
	private static boolean serverAllowed;
	/** Whether the other dimensions are on the maps already. */
	private static boolean mapsPrepared;
	/** Whether the server offers {@code /rg} to this player. */
	private static boolean commandListed;
	private static Rights rights = Rights.UNKNOWN;
	/** The most important region at the player, or null. */
	private static String regionName;

	private static final HandVisibility.Fade FADE = new HandVisibility.Fade();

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
		KeyMapping colorsKey = key("colors", InputConstants.UNKNOWN.getValue(), category);
		KeyMapping waypointsKey = key("waypoints", InputConstants.UNKNOWN.getValue(), category);
		KeyMapping recheckKey = key("recheck", InputConstants.UNKNOWN.getValue(), category);

		ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
			while (settingsKey.consumeClick()) minecraft.gui.setScreen(new ConfigScreen(null));
			while (toggleKey.consumeClick()) toggle(minecraft);
			while (overlayKey.consumeClick()) toggleOverlay(minecraft);
			while (colorsKey.consumeClick()) toggleColors(minecraft);
			while (waypointsKey.consumeClick()) toggleWaypoints(minecraft);
			while (recheckKey.consumeClick()) recheck(minecraft);
			tick(minecraft);
			tickOverlay(minecraft);
			tickMaps(minecraft);
		});
		ClientChunkEvents.CHUNK_LOAD.register((chunkLevel, chunk) -> AreaOverlay.chunkLoaded(chunk.getPos().x(), chunk.getPos().z()));
		PluginMessage.register(RightsHandClient::pluginMessage);
		PunchyHands.register();
		ClientPlayConnectionEvents.JOIN.register((connection, packets, minecraft) -> join(minecraft));
		ClientLifecycleEvents.CLIENT_STOPPING.register(minecraft -> {
			leave();
			RegionStore.finishSaving();
		});
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(ClientCommands.literal(ID)
				.then(ClientCommands.literal("pull").executes(command -> pull(command.getSource()::sendFeedback, command.getSource()::sendError)))
				.then(ClientCommands.literal("stop").executes(command -> stopPull(command.getSource()::sendError)))));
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

	/** The most important region where the player stands, or null. */
	static String regionName() {
		return regionName;
	}

	public static RegionTracker tracker() {
		return tracker;
	}

	/** Leaving the settings screen saves them. */
	public static void replaceConfig(ModConfig settings) {
		config = settings;
	}

	/** Whether the server has the plugin that tells everything by itself. */
	public static boolean hasServerPlugin() {
		return PLUGIN.isActive();
	}

	public static ServerRegions serverRegions() {
		return PLUGIN;
	}

	/** The address of the server the player is on, or null. */
	public static String server() {
		return server;
	}

	/** Whether the mod looks for rights here. Hiding the hand in adventure mode does not depend on it. */
	static boolean isActive() {
		return config.enabled && store != null && isAllowedHere() && store.isReady();
	}

	/** Neither the player's list of servers nor the server itself is against it. */
	private static boolean isAllowedHere() {
		return serverAllowed && !PLUGIN.isOff();
	}

	/** Whether the server plugin switched the mod off here. */
	public static boolean isOffByServer() {
		return PLUGIN.isOff();
	}

	public static void settingsChanged() {
		serverAllowed = server != null && ServerList.allows(config.serverMode, config.servers, server);
		identity = null;
		lastPosition = null;
	}

	public static void setCommandListed(boolean listed) {
		commandListed = listed;
	}

	private static void join(Minecraft minecraft) {
		if (store != null) leave();
		ServerData data = minecraft.getCurrentServer();
		server = data == null || minecraft.hasSingleplayerServer() ? null : data.ip;
		store = server == null ? null : new RegionStore(server);
		// The first tick after the regions were read enters the world
		level = null;
		tracker.changeServer(null);
		PLUGIN.reset();
		pluginPulls = false;
		joined = now();
		settingsChanged();
	}

	private static void pluginMessage(byte[] message, int format) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null || store == null) return;
		try {
			if (PLUGIN.accept(message, format, minecraft.player.getUUID().toString(), now())) {
				// Can come before the next tick notices the new world
				pluginLevel = minecraft.level;
				pluginKnew = now();
				PLUGIN.remember(store.ready().seen(pluginLevel.dimension().identifier().toString()));
			}
		} catch (IOException e) {
			LOGGER.warn("Could not read what the server plugin sent, using commands instead", e);
			PLUGIN.reset();
		}
		lastPosition = null;
	}

	private static boolean pluginKnows(BlockPos position) {
		return pluginLevel == level && PLUGIN.covers(position.getX(), position.getZ());
	}

	/** After a teleport the plugin needs a moment. If it takes longer, the mod helps itself. */
	private static boolean waitsForPlugin(long now) {
		if (PLUGIN.isActive()) return now - pluginKnew < PLUGIN_TIMEOUT;
		// Before its first message, which can also be that the mod is not welcome
		return pluginLevel == null && !PLUGIN.isOff() && now - joined < PLUGIN_TIMEOUT && PluginMessage.canSend();
	}

	private static void leave() {
		PLUGIN.reset();
		MapAreas.clear();
		OtherPlayers.clear();
		mapsPrepared = false;
		if (store != null) store.saveIfChanged(now());
		store = null;
		server = null;
		level = null;
		commandListed = false;
		pluginLevel = null;
		rights = Rights.UNKNOWN;
		tracker.changeServer(null);
	}

	private static void tick(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		// Not in the disconnect event: it can come from the network thread, and the game drops all queued tasks while leaving
		if (player == null && store != null) leave();
		if (player == null || !isActive()) {
			rights = Rights.UNKNOWN;
			regionName = null;
			return;
		}
		noticeWorld(minecraft);
		BlockPos position = player.blockPosition();
		long now = now();
		RegionTracker.Settings settings = config.trackerSettings();
		boolean known = pluginKnows(position);
		if (known) pluginKnew = now;
		if (!known && player.isAlive() && (!player.isSpectator() || tracker.isPulling()) && commandListed && now - joined > PLUGIN_GREETING && !waitsForPlugin(now)) {
			tracker.tick(position.getX(), position.getY(), position.getZ(), now, settings);
		}

		if (ticks % 20 == 0 || pluginPulls || !tracker.isPulling()) showPull(player);

		// Nothing moved and nothing was learned: the answer is still the same. Once per second is for expiring deny messages.
		int version = known ? PLUGIN.map().version() : tracker.map().version();
		if (!position.equals(lastPosition) || version != lastVersion || ticks % 20 == 0) {
			lastPosition = position;
			lastVersion = version;
			update(player, position, now, settings);
		}
		if (++ticks % SAVE_INTERVAL == 0) store.saveIfChanged(now());
	}

	/** Has to happen before any answer is read, otherwise it would count for the world before. */
	private static void noticeWorld(Minecraft minecraft) {
		if (minecraft.level == level) return;
		level = minecraft.level;
		tracker.changeWorld(guessWorld());
		OtherPlayers.clear();
		lastPosition = null;
	}

	private static PlayerIdentity identity(LocalPlayer player) {
		if (identity == null) {
			identity = PlayerIdentity.of(player.getGameProfile().name(), player.getUUID().toString(), config.groupList());
		}
		return identity;
	}

	private static void tickOverlay(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		boolean wait = waitsForPlugin(now());
		boolean shown = player != null && isActive() && config.shownKinds() != 0
				&& (!wait || pluginLevel == minecraft.level);
		RegionMap areas = !shown ? null : wait ? PLUGIN.map() : tracker.areas();
		if (shown && config.showsGround()) {
			AreaOverlay.tick(minecraft.level, player.blockPosition(), areas, identity(player), config);
		} else {
			AreaOverlay.clear();
		}
		boolean names = config.waypoints && MapMods.hasWaypoints();
		if (shown && (names || config.showsGrid())) {
			RegionShapes.tick(player.blockPosition(), areas, identity(player), config);
		} else {
			RegionShapes.clear();
		}
		MapMods.showNames(names ? RegionShapes.labels(config) : List.of());
	}

	/** Once per second is enough for the maps. */
	private static void tickMaps(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		if (!MapMods.isInstalled() || ticks % 20 != 1 && isActive() && config.maps) return;
		if (player == null || !isActive() || !config.maps) {
			MapAreas.clear();
			mapsPrepared = false;
			return;
		}
		if (now() - joined < PLUGIN_GREETING || minecraft.level != level || !PLUGIN.isActive() && waitsForPlugin(now())) return;
		MapAreas.style(config);
		String here = level.dimension().identifier().toString();
		PlayerIdentity identity = identity(player);
		Right right = config.right;
		if (PLUGIN.isActive()) {
			if (pluginLevel == level && PLUGIN.isReady()) {
				MapAreas.show(here, PLUGIN, PLUGIN.seenVersion(), identity, config, () -> {
					var regions = PLUGIN.everSeen();
					boolean bypass = PLUGIN.bypass();
					return () -> TopView.of(regions, bypass, identity, right);
				});
			}
		} else {
			RegionMap areas = tracker.areas();
			MapAreas.show(here, areas, areas.areaVersion(), identity, config, () -> TopView.prepare(areas, identity, right));
		}
		if (mapsPrepared) return;
		mapsPrepared = true;
		for (String dimension : store.dimensions()) {
			if (dimension.equals(here)) continue;
			SeenRegions seen = store.seen(dimension);
			RegionMap stored = store.guess(dimension);
			if (!seen.all().isEmpty()) {
				MapAreas.show(dimension, seen, seen.version(), identity, config, () -> {
					var regions = seen.all();
					return () -> TopView.of(regions, false, identity, right);
				});
			} else if (stored != null) {
				MapAreas.show(dimension, stored, stored.areaVersion(), identity, config, () -> TopView.prepare(stored, identity, right));
			}
		}
	}

	private static void update(LocalPlayer player, BlockPos position, long now, RegionTracker.Settings settings) {
		Rights before = rights;
		boolean plugin = pluginKnows(position);
		if (plugin) {
			rights = PLUGIN.rights(position.getX(), position.getY(), position.getZ(), identity(player), config.right);
		} else if (waitsForPlugin(now)) {
			return;
		} else {
			rights = tracker.rights(position.getX(), position.getY(), position.getZ(), now, identity(player), config.right, settings);
		}
		String nameBefore = regionName;
		regionName = (plugin ? PLUGIN.map() : tracker.map()).name(position.getX(), position.getY(), position.getZ());
		if (!config.showNotice || rights == Rights.UNKNOWN) return;
		String key = rights == Rights.DENIED ? "rightshand.notice.denied" : "rightshand.notice.allowed";
		boolean changed = before != rights && (before != Rights.UNKNOWN || rights == Rights.DENIED);
		if (config.showNames && regionName != null) {
			if (changed || !regionName.equals(nameBefore)) player.sendOverlayMessage(Component.translatable(key + "_in", regionName));
		} else if (changed) {
			player.sendOverlayMessage(Component.translatable(key));
		}
	}

	/** @return true if the message is an answer to the mod and should not be shown */
	private static boolean receive(Component message) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || !isActive()) return false;
		noticeWorld(Minecraft.getInstance());

		String text = message.getString();
		RegionTracker.Settings settings = config.trackerSettings();
		if (isDenyMessage(text)) {
			BlockPos position = player.blockPosition();
			tracker.denied(position.getX(), position.getY(), position.getZ(), rights == Rights.DENIED, now(), settings);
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
		if (player == null || !isActive()) return;
		BlockPos position = player.blockPosition();
		tracker.playerCommand(command, position.getX(), position.getY(), position.getZ(), now());
	}

	private static void send(String command) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) player.connection.send(new ServerboundChatCommandPacket(command));
	}

	private static RegionMap storedWorld(String name) {
		// Servers behind the same address often use the same names, but hardly ever the same spawn and border
		var spawn = level.getRespawnData();
		WorldBorder border = level.getWorldBorder();
		String looks = spawn.pos().toShortString() + "|" + Math.round(spawn.yaw()) + "|" + Math.round(border.getCenterX()) + "," + Math.round(border.getCenterZ())
				+ "," + Math.round(border.getSize());
		return store.world(name, level.dimension().identifier().toString(), looks, now());
	}

	private static RegionMap guessWorld() {
		return store == null || level == null ? null : store.guess(level.dimension().identifier().toString());
	}

	/** {@code /rightshand pull} */
	private static int pull(Consumer<Component> feedback, Consumer<Component> error) {
		String problem = server == null ? "no_server"
				: !config.enabled ? "off"
				: !isAllowedHere() ? "not_listed"
				: tracker.isPulling() || pluginPulls ? "running"
				: PLUGIN.isActive() ? PluginMessage.canSend() ? null : "old_plugin"
				: !commandListed ? "no_command" : null;
		if (problem != null) {
			error.accept(Component.translatable("rightshand.pull." + problem));
			return 0;
		}
		if (PLUGIN.isActive()) {
			// Takes no longer than a moment, so there is nothing to say about stopping
			pluginPulls = true;
			PluginMessage.send(PLUGIN.startPull(now()));
			return 1;
		}
		tracker.startPull();
		feedback.accept(Component.translatable("rightshand.pull.start"));
		return 1;
	}

	/** {@code /rightshand stop} */
	private static int stopPull(Consumer<Component> error) {
		if (tracker.stopPull()) return 1;
		error.accept(Component.translatable("rightshand.pull.nothing"));
		return 0;
	}

	/** Starts or stops fetching all regions, like the two commands. */
	static void togglePull(Minecraft minecraft) {
		if (tracker.isPulling()) {
			stopPull(minecraft.player::sendOverlayMessage);
		} else {
			pull(minecraft.player::sendOverlayMessage, minecraft.player::sendOverlayMessage);
		}
	}

	private static void showPull(LocalPlayer player) {
		if (pluginPulls) {
			ServerRegions.Pull pull = PLUGIN.pull(now());
			pluginPulls = pull == ServerRegions.Pull.RUNNING;
			switch (pull) {
				case RUNNING, NONE -> { }
				case DONE -> player.sendSystemMessage(Component.translatable("rightshand.pull.done",
						store.seen(level.dimension().identifier().toString()).all().stream().filter(region -> !region.region().isGlobal()).count()));
				case REFUSED -> player.sendSystemMessage(Component.translatable("rightshand.pull.refused_by_plugin"));
				case FAILED -> player.sendSystemMessage(Component.translatable("rightshand.pull.plugin_failed"));
			}
		}
		RegionTracker.PullProgress progress = tracker.pullProgress();
		if (progress == null) return;
		String key = "rightshand.pull." + progress.state().name().toLowerCase(java.util.Locale.ROOT);
		switch (progress.state()) {
			case LISTING -> player.sendOverlayMessage(Component.translatable(key));
			case LOOKING_UP -> player.sendOverlayMessage(Component.translatable(key, progress.done(), progress.total(), (progress.millis() + 59_999) / 60_000));
			default -> player.sendSystemMessage(Component.translatable(key, tracker.map().regions().size(), progress.done()));
		}
	}

	static void toggle(Minecraft minecraft) {
		config.enabled = !config.enabled;
		config.save();
		settingsChanged();
		if (minecraft.player != null) {
			String notice = !config.enabled ? "off" : server != null && !isAllowedHere() ? "server" : "on";
			minecraft.player.sendOverlayMessage(Component.translatable("rightshand.notice." + notice));
		}
	}

	static void toggleOverlay(Minecraft minecraft) {
		if (minecraft.player != null && server != null && !isAllowedHere()) {
			// Would switch something nobody can see here
			minecraft.player.sendOverlayMessage(Component.translatable("rightshand.notice.server"));
			return;
		}
		if (config.overlayColors == ModConfig.Colors.REGIONS) {
			config.overlayRegions = !config.overlayRegions;
		} else {
			// Everything, only areas without rights, only own regions, nothing
			int state = (config.overlay ? config.overlayOwn ? 0 : 1 : config.overlayOwn ? 2 : 3) + 1 & 3;
			config.overlay = state < 2;
			config.overlayOwn = state % 2 == 0;
		}
		config.save();
		MapAreas.style(config);
		notice(minecraft, "overlay_" + overlayState());
	}

	/** What the overlay shows, as in the name of its translation. */
	static String overlayState() {
		if (config.overlayColors == ModConfig.Colors.REGIONS) return config.overlayRegions ? "on" : "off";
		return config.overlay ? config.overlayOwn ? "all" : "denied" : config.overlayOwn ? "own" : "off";
	}

	static void toggleColors(Minecraft minecraft) {
		config.overlayColors = config.overlayColors == ModConfig.Colors.RIGHTS ? ModConfig.Colors.REGIONS : ModConfig.Colors.RIGHTS;
		config.save();
		MapAreas.style(config);
		notice(minecraft, "colors_" + colorsState());
	}

	static String colorsState() {
		return config.overlayColors.name().toLowerCase(java.util.Locale.ROOT);
	}

	static void toggleWaypoints(Minecraft minecraft) {
		if (!MapMods.hasWaypoints()) {
			notice(minecraft, "waypoints_missing");
			return;
		}
		config.waypoints = !config.waypoints;
		config.save();
		notice(minecraft, config.waypoints ? "waypoints_on" : "waypoints_off");
	}

	private static void notice(Minecraft minecraft, String name) {
		if (minecraft.player != null) minecraft.player.sendOverlayMessage(Component.translatable("rightshand.notice." + name));
	}

	static void recheck(Minecraft minecraft) {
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
		return FADE.move(rights == Rights.DENIED || hiddenByAdventure(), config.fadeMillis);
	}

	/** Whether another player surely has no rights where they stand. */
	static boolean hasNoRights(PlayerIdentity other, BlockPos position) {
		if (!isActive() || Minecraft.getInstance().level != level) return false;
		if (PLUGIN.isActive()) return pluginLevel == level && PLUGIN.denies(position.getX(), position.getY(), position.getZ(), other, config.right);
		return tracker.denies(position.getX(), position.getY(), position.getZ(), now(), other, config.right, config.trackerSettings());
	}

	private static boolean hiddenByAdventure() {
		return config.enabled && config.hideInAdventure && isAdventure();
	}

	private static boolean isAdventure() {
		MultiPlayerGameMode gameMode = Minecraft.getInstance().gameMode;
		return gameMode != null && gameMode.getPlayerMode() == GameType.ADVENTURE;
	}
}
