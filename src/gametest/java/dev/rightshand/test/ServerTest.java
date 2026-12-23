package dev.rightshand.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.rightshand.RightsHandClient;
import dev.rightshand.config.ConfigScreen;
import dev.rightshand.config.ModConfig;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Rights;
import dev.rightshand.render.AreaOverlay;
import dev.rightshand.render.HandVisibility;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Plays on a real Paper server with WorldGuard, see README.md. Skipped unless -PtestPort is given. */
public final class ServerTest implements FabricClientGameTest {
	private ClientGameTestContext context;
	private Rcon rcon;

	@Override
	public void runTest(ClientGameTestContext context) {
		int port = Integer.getInteger("rightshand.port", 0);
		if (port == 0) return;
		this.context = context;
		try (Rcon rcon = new Rcon(port + 10, "test")) {
			this.rcon = rcon;
			this.run("127.0.0.1:" + port);
		} catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private void run(String address) {
		for (String rule : new String[] {"time set 6000", "weather clear", "forceload add -12 -24 134 24",
				// Leftovers of an interrupted run, at most 32768 blocks at once
				"fill 40 -63 -20 80 -62 20 dirt", "fill -12 -61 -24 134 -61 24 grass_block", "fill 48 -48 0 63 0 15 air",
				"fill -12 -60 -24 134 -57 24 air", "fill -12 -56 -24 134 -53 24 air", "fill -12 -52 -24 134 -49 24 air", "forceload remove all",
				"rg flag -w world __global__ passthrough", "rg flag -w world bobs build", "kill @e[type=!player]"}) {
			this.rcon.run(rule);
		}
		this.check("Mod Menu opens the settings", net.fabricmc.loader.api.FabricLoader.getInstance()
				.getEntrypointContainers("modmenu", com.terraformersmc.modmenu.api.ModMenuApi.class).stream()
				.filter(entry -> entry.getProvider().getMetadata().getId().equals(RightsHandClient.ID))
				.anyMatch(entry -> this.context.computeOnClient(minecraft -> entry.getEntrypoint().getModConfigScreenFactory().create(new TitleScreen()) instanceof ConfigScreen)));
		this.log("MODMENU-OK");
		this.join(address);
		this.rcon.run("gamemode survival Tester");
		this.rcon.run("clear Tester");

		String plugin = System.getProperty("rightshand.plugin", "");
		if (!plugin.isEmpty()) {
			this.checkPlugin(plugin.equals("nearby"));
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("PLUGIN-PASSED");
			return;
		}
		if (System.getProperty("rightshand.pictures", "").contains("only-overlay")) {
			this.takeWaterPictures();
			this.takeOverlayPictures();
			this.checkOverlay();
			this.checkCliffs();
			this.checkOverlaps();
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("OVERLAY-PASSED");
			return;
		}

		// Detection
		this.expect("wilderness", -6, Rights.ALLOWED);
		this.expect("own region", 5, Rights.ALLOWED);
		this.expect("Bob's region", 24, Rights.DENIED);
		this.expect("city", 45, Rights.DENIED);
		this.expect("own plot inside the city", 54, Rights.ALLOWED);
		this.expect("inside the polygon", 103, Rights.DENIED);
		this.expect("in its bounding box, but outside", 129, 15, Rights.ALLOWED);
		this.log("DETECTION-DONE");

		// Known borders are exact and instant: no waiting for the server
		for (int x : new int[] {15, 16, 31, 5, 24}) {
			this.teleport(x, 0);
			this.pause(4);
			this.check("border at " + x, this.rights() == (x >= 16 && x <= 31 ? Rights.DENIED : Rights.ALLOWED));
		}

		this.teleport(24, 0);
		this.pause(12);
		String pictures = System.getProperty("rightshand.pictures", "");
		if (pictures.contains("items")) this.takePictures();
		if (pictures.contains("overlay")) {
			this.takeWaterPictures();
			this.takeOverlayPictures();
		}
		if (pictures.contains("hands")) this.takeHandPictures();
		if (pictures.contains("extra")) this.takeExtraPictures();
		this.configure(config -> { });

		this.checkOverlay();
		this.checkCliffs();
		this.checkOverlaps();

		// The chosen hands
		this.checkHands("main", ModConfig.Hands.MAIN, 0, 1);
		this.checkHands("off", ModConfig.Hands.OFF, 1, 0);
		this.checkHands("both", ModConfig.Hands.BOTH, 0, 0);

		// Adventure mode hides them even in the own region
		this.teleport(5, 0);
		this.pause(5);
		this.checkHands("survival in own region", ModConfig.Hands.BOTH, 1, 1);
		this.rcon.run("gamemode adventure Tester");
		this.pause(10);
		this.checkHands("adventure in own region", ModConfig.Hands.MAIN, 0, 1);
		this.context.runOnClient(minecraft -> RightsHandClient.config().hideInAdventure = false);
		this.checkVisible("adventure setting off", 1, 1);
		this.configure(config -> config.enabled = false);
		this.checkVisible("mod off in adventure", 1, 1);
		this.configure(config -> config.enabled = true);
		this.rcon.run("gamemode survival Tester");
		this.pause(10);
		this.checkVisible("back in survival", 1, 1);
		this.configure(config -> { });
		this.teleport(24, 0);
		this.pause(5);
		this.log("HANDS-OK");

		// The old answer stays while the server is asked again
		for (int x : new int[] {24, 54, 103, -6}) {
			this.teleport(x, 0);
			this.pause(80);
			Rights before = this.rights();
			this.check("known at " + x, before != Rights.UNKNOWN);
			this.recheck();
			for (int i = 0; i < 60; i++) {
				this.check("no flicker at " + x + ", tick " + i, this.rights() == before);
				this.pause(1);
			}
		}
		this.teleport(24, 0);
		this.pause(10);
		this.log("RECHECK-OK");

		// Flag changes reach us through the recheck
		this.rcon.run("rg flag -w world bobs build allow");
		this.recheck();
		this.await("build flag", () -> this.rights() == Rights.ALLOWED);
		this.rcon.run("rg flag -w world bobs build");
		this.rcon.run("rg flag -w world __global__ passthrough deny");
		this.context.runOnClient(minecraft -> RightsHandClient.tracker().changeWorld());
		this.log("DENY-ONLY-START");

		// Deny messages only: nothing is sent, breaking a block teaches us
		this.configure(config -> config.detection = RegionTracker.Mode.DENY_MESSAGES);
		this.teleport(24, 0);
		this.pause(20);
		this.context.runOnClient(minecraft -> {
			RightsHandClient.tracker().changeWorld();
			minecraft.player.setXRot(80);
		});
		this.pause(30);
		this.check("nothing known yet", this.rights() == Rights.UNKNOWN);
		this.rcon.run("setblock 24 -60 1 short_grass");
		this.pause(10);
		this.context.runOnClient(minecraft -> minecraft.gameMode.startDestroyBlock(new net.minecraft.core.BlockPos(24, -60, 1), net.minecraft.core.Direction.UP));
		this.await("deny message", () -> this.rights() == Rights.DENIED);
		this.pause(10);
		this.context.takeScreenshot("deny_message");
		this.log("DENY-ONLY-END");

		// The wilderness follows the global flags
		this.configure(config -> { });
		this.expect("protected wilderness", -6, Rights.DENIED);
		this.rcon.run("rg flag -w world __global__ passthrough");

		this.context.setScreen(() -> new ConfigScreen(null));
		this.pause(5);
		this.context.takeScreenshot("settings");
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -20));
		this.pause(5);
		this.context.takeScreenshot("settings_middle");
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -100));
		this.pause(5);
		this.context.takeScreenshot("settings_bottom");

		// Reset, then done
		this.context.runOnClient(minecraft -> {
			RightsHandClient.config().firstPerson.handOpacity = 55;
			RightsHandClient.config().hands = ModConfig.Hands.BOTH;
			RightsHandClient.config().myGroups = "vip";
		});
		this.context.clickScreenButton("controls.reset");
		this.pause(3);
		this.context.runOnClient(minecraft -> {
			ModConfig stored = ModConfig.load();
			for (ModConfig config : new ModConfig[] {RightsHandClient.config(), stored}) {
				this.check("reset", config.firstPerson.handOpacity == 0 && config.hands == ModConfig.Hands.MAIN && config.myGroups.isEmpty());
			}
			this.check("still in the settings", minecraft.gui.screen() instanceof ConfigScreen);
		});
		this.context.clickScreenButton("gui.done");
		this.pause(3);
		this.check("done closes", this.context.computeOnClient(minecraft -> minecraft.gui.screen() == null));
		this.log("RESET-OK");

		// Bob's region was saved while its build flag was changed
		this.teleport(24, 0);
		this.recheck();
		this.await("fresh borders", () -> this.rights() == Rights.DENIED);
		this.pause(60);
		this.teleport(-6, 0);
		this.pause(10);

		this.leave();
		this.checkStored("mine", "bobs", "plot", "triangle");

		// Joining again brings back regions we are not even near
		this.join(address);
		this.teleport(24, 0);
		this.pause(3);
		this.check("saved borders count right after joining, but " + this.rights(), this.rights() == Rights.DENIED);
		this.expect("Bob's region after joining again", 24, Rights.DENIED);
		this.check("the plot is restored", this.context.computeOnClient(minecraft -> RightsHandClient.tracker().map().regions().stream()
				.anyMatch(region -> region.id().equals("plot"))));

		// Quitting the game while still on the server
		try {
			for (java.nio.file.Path file : this.storedFiles()) java.nio.file.Files.delete(file);
		} catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
		this.context.runOnClient(minecraft -> net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.invoker().onClientStopping(minecraft));
		this.checkStored("mine", "bobs", "plot", "triangle");
		this.leave();
		this.context.setScreen(TitleScreen::new);
		this.log("ALL-PASSED");
	}

	/** With the optional plugin on the server. @param nearby whether it tells about regions the player has not been in */
	private void checkPlugin(boolean nearby) {
		this.configure(config -> { });
		this.rcon.run("deop Tester");
		this.await("the plugin", () -> RightsHandClient.hasServerPlugin() && RightsHandClient.serverRegions().covers(0, 0));

		// Everything around is known before going there
		this.check("the city is known: " + this.pluginRegions(), this.pluginRegions() >= 9 == nearby);
		if (nearby) {
			this.rcon.run("gamemode spectator Tester");
			this.view("plugin_polygon", 115, -20, 0, 0, 89, config -> config.overlayRange = 0);
			this.rcon.run("gamemode survival Tester");
			this.configure(config -> { });
		}

		int[][] spots = {{-6, 0, 1}, {5, 0, 1}, {24, 0, 0}, {45, 0, 0}, {54, 0, 1}, {103, 0, 0}, {129, 15, 1}, {106, 10, 0}, {108, 10, 1},
				{12, 52, 0}, {17, 57, 1}, {22, 52, 0}, {27, 52, 0}, {27, 56, 1}, {5, 45, 1}};
		for (int[] spot : spots) {
			Rights expected = spot[2] == 1 ? Rights.ALLOWED : Rights.DENIED;
			this.teleport(spot[0], spot[1]);
			// Visited regions are sent when entering them
			this.pause(nearby ? 2 : 8);
			this.check("at once at " + Arrays.toString(spot) + " but is " + this.rights(), this.rights() == expected);
			this.check("the server agrees at " + Arrays.toString(spot), this.canReallyBreak(spot[0], spot[1] + 1) == (spot[2] == 1));
		}
		this.check("every visited region is known", this.pluginRegions() >= 9);
		this.log("PLUGIN-SPOTS");

		// Changes arrive by themselves
		this.teleport(24, 0);
		this.pushed("rg flag -w world bobs build allow", Rights.ALLOWED);
		this.pushed("rg flag -w world bobs build", Rights.DENIED);
		String uuid = this.context.computeOnClient(minecraft -> minecraft.player.getUUID().toString());
		this.pushed("rg addmember -w world bobs " + uuid, Rights.ALLOWED);
		this.pushed("rg removemember -w world bobs " + uuid, Rights.DENIED);
		this.pushed("op Tester", Rights.ALLOWED);
		this.check("operators can really build", this.canReallyBreak(24, 1));
		this.pushed("deop Tester", Rights.DENIED);
		this.teleport(-6, 0);
		this.pushed("rg flag -w world __global__ passthrough deny", Rights.DENIED);
		this.pushed("rg flag -w world __global__ passthrough", Rights.ALLOWED);
		this.log("PLUGIN-CHANGES");

		// The overlay follows, too
		this.teleport(24, 0);
		this.configure(config -> {
			config.overlay = true;
			config.overlayOwn = true;
		});
		this.await("overlay", () -> AreaOverlay.size()[0] > 0 && AreaOverlay.size()[2] > 0);
		this.rcon.run("op Tester");
		this.await("no red overlay for operators", () -> AreaOverlay.size()[0] == 0 && AreaOverlay.size()[2] > 0);
		this.rcon.run("deop Tester");
		this.await("overlay again", () -> AreaOverlay.size()[0] > 0);
		this.log("PLUGIN-OVERLAY");

		// Other worlds, far away, and back
		this.rcon.run("execute in minecraft:the_nether run tp Tester 24 100 0");
		this.await("no regions in the nether", () -> this.rights() == Rights.ALLOWED && RightsHandClient.serverRegions().covers(24, 0));
		this.check("only the global region", this.pluginRegions() == 1);
		this.check("no overlay", this.overlaySize()[0] == 0);
		this.rcon.run("execute in minecraft:overworld run tp Tester 24.5 -60 0.5");
		this.await("back", () -> this.rights() == Rights.DENIED);
		this.rcon.run("tp Tester 3000 100 3000");
		this.await("far away", () -> this.rights() == Rights.ALLOWED);
		this.check("forgets what is far away", this.pluginRegions() == 1);
		this.teleport(24, 0);
		this.await("back again", () -> this.rights() == Rights.DENIED);
		this.await("overlay is back", () -> AreaOverlay.size()[0] > 0);
		this.rcon.run("kill Tester");
		this.pause(10);
		this.context.runOnClient(minecraft -> minecraft.player.respawn());
		this.await("respawned", () -> this.context.computeOnClient(minecraft -> minecraft.player != null && minecraft.player.isAlive()));
		this.teleport(24, 0);
		this.await("rights after dying", () -> this.rights() == Rights.DENIED);
		this.log("PLUGIN-WORLDS");

		this.context.setScreen(() -> new ConfigScreen(null));
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -100));
		this.pause(5);
		this.context.takeScreenshot("settings_plugin");
		this.context.clickScreenButton("gui.done");
		this.configure(config -> { });
		this.pause(5);

		// The plugin starts while players are online
		this.rcon.run("reload confirm");
		this.await("the plugin after a reload", () -> RightsHandClient.hasServerPlugin() && RightsHandClient.serverRegions().covers(24, 0)
				&& this.pluginRegions() >= 9 && this.rights() == Rights.DENIED);
		this.log("PLUGIN-RELOAD");

		// Without news from the plugin the mod asks by itself
		this.check("no command was needed", this.context.computeOnClient(minecraft -> RightsHandClient.tracker().map().regions().isEmpty()));
		this.context.runOnClient(minecraft -> RightsHandClient.serverRegions().reset());
		this.check("nothing known by commands", this.pluginRegions() == 0);
		this.await("asks with commands", () -> RightsHandClient.tracker().map().regions().stream().anyMatch(region -> region.id().equals("bobs")));
		this.await("rights by commands", () -> this.rights() == Rights.DENIED);
		this.log("PLUGIN-FALLBACK");
	}

	private int pluginRegions() {
		return this.context.computeOnClient(minecraft -> RightsHandClient.serverRegions().map().regions().size());
	}

	/** The plugin looks for changes once per second, and WorldGuard itself remembers permissions for a moment. */
	private void pushed(String command, Rights expected) {
		this.pause(5);
		this.check("different before " + command, this.rights() != Rights.UNKNOWN && this.rights() != expected);
		this.rcon.run(command);
		long start = System.nanoTime();
		this.await(command, () -> this.rights() == expected);
		this.log(command + " -> " + expected + " after " + (System.nanoTime() - start) / 1_000_000 + " ms");
	}

	private void join(String address) {
		this.context.runOnClient(minecraft -> ConnectScreen.startConnecting(new TitleScreen(), minecraft, ServerAddress.parseString(address),
				new ServerData("test", address, ServerData.Type.OTHER), false, null));
		this.await("joined", () -> this.context.computeOnClient(minecraft -> minecraft.player != null && minecraft.gui.screen() == null));
	}

	private void leave() {
		this.context.runOnClient(minecraft -> minecraft.player.connection.getConnection().disconnect(net.minecraft.network.chat.Component.literal("done")));
		this.pause(20);
	}

	private java.util.List<java.nio.file.Path> storedFiles() throws java.io.IOException {
		try (var files = java.nio.file.Files.list(ModConfig.directory().resolve("regions"))) {
			return files.toList();
		}
	}

	private void checkStored(String... ids) {
		try {
			String stored = java.nio.file.Files.readString(this.storedFiles().getFirst());
			for (String id : ids) this.check(id + " is stored", stored.contains("\"" + id + "\""));
		} catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
		this.log("STORED");
	}

	private void recheck() {
		this.context.runOnClient(minecraft -> RightsHandClient.tracker().recheck(minecraft.player.getBlockX(), minecraft.player.getBlockY(),
				minecraft.player.getBlockZ(), RightsHandClient.config().trackerSettings()));
	}

	/** The overlay appears in time, follows blocks, and the key turns it on and off. */
	private void checkOverlay() {
		this.teleport(12, 0);
		this.pause(40);
		this.check("overlay is off", Arrays.equals(new int[4], this.overlaySize()));
		this.context.getInput().pressKey(InputConstants.KEY_H);
		long start = System.nanoTime();
		this.await("overlay", () -> AreaOverlay.size()[1] > 0);
		this.pause(40);
		int[] before = this.overlaySize();
		this.log("OVERLAY " + before[0] + " quads, " + before[1] + " lines, first after " + (System.nanoTime() - start) / 1_000_000 + " ms incl. 40 ticks");
		this.check("key turned everything on", RightsHandClient.config().overlay && RightsHandClient.config().overlayOwn);
		this.check("own region is marked", before[2] > 0 && before[3] > 0);

		// A block inside Bob's region adds faces, one outside does not
		this.rcon.run("setblock 14 -60 5 stone");
		this.pause(15);
		int[] inOwnRegion = this.overlaySize();
		this.check("only more of the own region", inOwnRegion[0] == before[0] && inOwnRegion[1] == before[1] && inOwnRegion[2] > before[2]);
		this.rcon.run("setblock 20 -60 5 stone");
		this.pause(15);
		int[] after = this.overlaySize();
		this.check("faces of the new block", after[0] > before[0] && after[1] == before[1]);
		this.rcon.run("setblock 16 -60 6 stone");
		this.pause(15);
		this.check("border on the new block", this.overlaySize()[1] > before[1]);
		this.rcon.run("fill 14 -60 5 20 -60 6 air");
		this.pause(15);
		this.check("back to normal", Arrays.equals(before, this.overlaySize()));

		boolean[][] states = {{true, false}, {false, true}, {false, false}};
		for (boolean[] state : states) {
			this.context.getInput().pressKey(InputConstants.KEY_H);
			this.pause(3);
			this.check("key switches on", RightsHandClient.config().overlay == state[0] && RightsHandClient.config().overlayOwn == state[1]);
		}
		this.check("everything is off", Arrays.equals(new int[4], this.overlaySize()));
		this.teleport(24, 0);
		this.pause(12);
		this.log("OVERLAY-OK");
	}

	/** A tower that fills a whole chunk, seen from far away: its walls go down to the ground. */
	private void checkCliffs() {
		this.configure(config -> {
			config.overlay = true;
			config.overlayRange = 0;
		});
		int[] added = new int[2];
		for (int i = 0; i < 2; i++) {
			this.rcon.run("fill 48 -60 0 63 0 15 stone");
			this.teleport(i == 0 ? -10 : 45, 5);
			this.pause(60);
			added[i] = this.overlaySize()[0];
			this.rcon.run("fill 48 -60 0 63 0 15 air");
			this.pause(40);
			added[i] -= this.overlaySize()[0];
		}
		this.check("same from far away: " + Arrays.toString(added), added[0] > 0 && added[0] == added[1]);
		this.configure(config -> { });
		this.log("CLIFFS-OK");
	}

	/** Five regions on top of each other. */
	private void checkOverlaps() {
		for (int[] spot : new int[][] {{12, 52}, {17, 57}, {22, 52}, {27, 52}}) {
			this.teleport(spot[0], spot[1]);
			this.pause(50);
		}
		this.teleport(-20, 52);
		this.await("all five regions", () -> RightsHandClient.tracker().map().knows(java.util.List.of("o_a", "o_b", "o_c", "o_d", "o_e")));
		this.log("OVERLAPS known");
		this.expect("mine and Bob's", 12, 52, Rights.DENIED);
		this.expect("mine on top", 17, 57, Rights.ALLOWED);
		this.expect("Bob's on Bob's", 22, 52, Rights.DENIED);
		this.expect("same priority", 27, 52, Rights.DENIED);
		this.expect("mine above Bob's", 27, 56, Rights.ALLOWED);
		this.expect("only mine", 5, 45, Rights.ALLOWED);

		this.configure(config -> config.overlay = true);
		this.pause(40);
		this.check("overlay", this.overlaySize()[0] > 0);
		this.rcon.run("gamemode adventure Tester");
		this.pause(10);
		this.check("also in adventure mode", this.overlaySize()[0] > 0);
		this.configure(config -> {
			config.overlay = true;
			config.overlayInAdventure = false;
		});
		this.pause(10);
		this.check("not in adventure mode", this.overlaySize()[0] == 0);
		this.rcon.run("gamemode survival Tester");
		this.pause(40);
		this.check("back in survival mode", this.overlaySize()[0] > 0);
		this.configure(config -> { });
		this.teleport(24, 0);
		this.pause(12);
		this.log("OVERLAPS-OK");
	}

	private int[] overlaySize() {
		return this.context.computeOnClient(minecraft -> AreaOverlay.size());
	}

	private void view(String name, double x, double y, double z, int yaw, int pitch, Consumer<ModConfig> change) {
		this.configure(config -> {
			config.overlay = true;
			change.accept(config);
		});
		this.rcon.run("tp Tester " + x + " " + y + " " + z + " " + yaw + " " + pitch);
		this.pause(30);
		this.context.takeScreenshot("overlay_" + name);
	}

	/** With "Improved Transparency", which is picky about several see-through layers. */
	private void takeWaterPictures() {
		this.configure(config -> { });
		this.teleport(45, 0);
		this.pause(60);
		this.rcon.run("gamemode spectator Tester");
		this.rcon.run("fill 41 -63 -19 79 -58 19 water");
		this.rcon.run("fill 40 -60 -20 40 -58 20 stone");
		this.rcon.run("fill 41 -58 -19 50 -58 -10 ice");
		for (boolean improved : new boolean[] {true, false}) {
			this.context.runOnClient(minecraft -> minecraft.options.improvedTransparency().set(improved));
			String suffix = improved ? "" : "_plain";
			this.view("deep_0_16" + suffix, 38, -54, 0.5, -90, 10, config -> config.overlayRange = 16);
			this.view("deep_0_0" + suffix, 38, -54, 0.5, -90, 10, config -> config.overlay = false);
			this.view("deep_1_32" + suffix, 42, -45, 0.5, -90, 40, config -> config.overlayRange = 32);
			this.view("deep_1_0" + suffix, 42, -45, 0.5, -90, 40, config -> config.overlay = false);
			this.view("deep_ice" + suffix, 38, -52, 0.5, -120, 30, config -> config.overlayRange = 0);
			this.view("deep_dive" + suffix, 44, -60, 0.5, -90, 10, config -> config.overlayRange = 0);
		}
		this.rcon.run("fill 40 -60 -20 80 -58 20 air");
		this.rcon.run("fill 41 -63 -19 79 -62 19 dirt");
		this.rcon.run("fill 41 -61 -19 79 -61 19 grass_block");
	}

	private void takeOverlayPictures() {
		String[] scene = {"fill 18 -60 -6 21 -58 -4 stone", "fill 16 -60 3 17 -60 6 grass_block", "fill 16 -59 4 16 -59 6 grass_block", "setblock 19 -60 1 oak_stairs",
				"setblock 20 -60 1 oak_slab", "setblock 21 -60 1 oak_fence", "setblock 19 -60 3 snow", "setblock 20 -60 3 red_carpet", "setblock 21 -60 3 short_grass",
				"setblock 22 -60 3 oak_leaves", "setblock 22 -60 1 glass", "fill 23 -61 -3 26 -61 3 water", "fill 12 -60 -7 15 -59 -5 stone"};
		for (String command : scene) this.rcon.run(command);
		this.rcon.run("gamemode spectator Tester");
		for (int x : new int[] {5, 24, 45, 54}) {
			this.rcon.run("tp Tester " + x + " -58 0");
			this.pause(40);
		}
		this.view("own", 4.5, -54, 12.5, -115, 30, config -> config.overlayOwn = true);
		this.view("own_city", 38, -48, 12.5, -115, 35, config -> config.overlayOwn = true);
		this.view("only_own", 38, -48, 12.5, -115, 35, config -> {
			config.overlay = false;
			config.overlayOwn = true;
		});
		this.view("border", 10.5, -57, 0.5, -90, 25, config -> { });
		this.view("blocks", 21, -57, 6.5, 180, 40, config -> { });
		this.view("above", 24, -35, 0.5, -90, 89, config -> { });
		this.view("city", 38, -48, 12.5, -115, 35, config -> { });
		for (int[] spot : new int[][] {{12, 52}, {17, 57}, {22, 52}, {27, 52}}) {
			this.rcon.run("tp Tester " + spot[0] + " -58 " + spot[1]);
			this.pause(40);
		}
		this.view("overlaps", 20, -33, 55, 0, 89, config -> config.overlayOwn = true);
		this.rcon.run("tp Tester 103 -58 0");
		this.pause(40);
		this.view("polygon_first", 115, -20, 0, 0, 89, config -> config.overlayRange = 0);
		for (int z = -18; z <= 18; z += 6) {
			for (int x = 102; x <= 128; x += 6) {
				this.rcon.run("tp Tester " + x + " -58 " + z);
				this.pause(12);
			}
			this.pause(40);
		}
		this.view("polygon", 115, -20, 0, 0, 89, config -> config.overlayRange = 0);
		this.roughTerrain();
		this.view("blue", 10.5, -57, 0.5, -90, 25, config -> {
			config.overlayColor = 0x3060FF;
			config.overlayTint = 50;
		});
		this.view("line_only", 10.5, -57, 0.5, -90, 25, config -> config.overlayTint = 0);
		this.context.runOnClient(minecraft -> minecraft.options.improvedTransparency().set(true));
		this.view("border_oit", 10.5, -57, 0.5, -90, 25, config -> { });
		this.context.runOnClient(minecraft -> minecraft.options.improvedTransparency().set(false));
		this.rcon.run("gamemode survival Tester");
		this.rcon.run("fill 10 -60 -8 30 -56 8 air");
		this.rcon.run("fill 23 -61 -3 26 -61 3 grass_block");
		this.configure(config -> { });
		this.teleport(24, 0);
		this.pause(12);
	}

	/** Many small faces, the worst case for the overlay. */
	private void roughTerrain() {
		for (int i = 0; i < 20; i++) this.rcon.run("fill " + (41 + i * 2) + " -60 -20 " + (41 + i * 2) + " " + (-60 + i * 7 % 4) + " 20 stone");
		for (int i = 0; i < 20; i++) this.rcon.run("fill 41 -60 " + (-19 + i * 2) + " 80 " + (-60 + i * 5 % 4) + " " + (-19 + i * 2) + " stone");
		this.view("rough", 45, -50, 0.5, -90, 30, config -> { });
		this.log("ROUGH " + Arrays.toString(this.overlaySize()));
		this.rcon.run("fill 40 -60 -20 80 -56 20 air");
	}

	private void checkHands(String what, ModConfig.Hands hands, float main, float off) {
		this.configure(config -> config.hands = hands);
		this.checkVisible(what, main, off);
	}

	private void checkVisible(String what, float main, float off) {
		this.pause(3);
		this.context.runOnClient(minecraft -> {
			var mainArm = minecraft.player.getMainArm();
			for (HandVisibility view : new HandVisibility[] {HandVisibility.firstPerson(mainArm), HandVisibility.thirdPerson(mainArm)}) {
				this.check(what + " but is " + view, view.arm(mainArm) == main && view.item(mainArm) == main
						&& view.arm(mainArm.getOpposite()) == off && view.item(mainArm.getOpposite()) == off);
			}
		});
	}

	private void takeHandPictures() {
		this.rcon.run("clear Tester");
		this.rcon.run("item replace entity Tester weapon.mainhand with diamond_sword");
		this.rcon.run("item replace entity Tester weapon.offhand with torch");
		this.pause(12);
		for (CameraType camera : new CameraType[] {CameraType.FIRST_PERSON, CameraType.THIRD_PERSON_FRONT}) {
			this.camera(camera);
			for (ModConfig.Hands hands : ModConfig.Hands.values()) {
				this.configure(config -> config.hands = hands);
				this.pause(3);
				this.context.takeScreenshot("hands_" + hands + "_" + (camera == CameraType.FIRST_PERSON ? "first" : "third"));
			}
		}
		this.camera(CameraType.FIRST_PERSON);
		// The game draws maps in another way: large in both hands, small when the other hand holds something
		this.rcon.run("clear Tester");
		this.rcon.run("item replace entity Tester weapon.mainhand with filled_map[map_id=0]");
		this.pause(12);
		this.shots("map_large", "first", CameraType.FIRST_PERSON);
		this.rcon.run("item replace entity Tester weapon.offhand with filled_map[map_id=0]");
		this.pause(12);
		this.shots("map_small", "first", CameraType.FIRST_PERSON);
		this.rcon.run("clear Tester");
	}

	/** Every kind of item at every opacity, to look at. */
	private void takePictures() {
		String[] items = {"air", "diamond_sword", "diamond_sword[enchantments={sharpness:1}]", "grass_block", "shield", "trident", "chest", "filled_map", "player_head"};
		for (int i = 0; i < items.length; i++) {
			this.rcon.run("item replace entity Tester weapon.mainhand with " + items[i]);
			this.pause(12);
			String name = i + "_" + items[i].replaceAll("\\W.*", "");
			this.shots(name, "first", CameraType.FIRST_PERSON);
			this.shots(name, "third", CameraType.THIRD_PERSON_FRONT);
		}
		this.rcon.run("item replace entity Tester armor.chest with iron_chestplate");
		this.rcon.run("item replace entity Tester weapon.offhand with torch");
		this.rcon.run("item replace entity Tester weapon.mainhand with diamond_sword");
		this.pause(12);
		this.shots("9_armor", "third", CameraType.THIRD_PERSON_FRONT);
		this.shots("9_armor", "first", CameraType.FIRST_PERSON);
		this.camera(CameraType.FIRST_PERSON);
	}

	/** Left-handed players, and the graphics option that sorts transparent things differently. */
	private void takeExtraPictures() {
		this.rcon.run("clear Tester");
		this.rcon.run("item replace entity Tester weapon.mainhand with diamond_sword");
		this.extraShots("0_right_oit", net.minecraft.world.entity.HumanoidArm.RIGHT, true);
		this.extraShots("1_left", net.minecraft.world.entity.HumanoidArm.LEFT, false);
		this.rcon.run("clear Tester");
		this.extraShots("2_left_empty", net.minecraft.world.entity.HumanoidArm.LEFT, false);
		this.extraShots("3_right_empty_oit", net.minecraft.world.entity.HumanoidArm.RIGHT, true);
		this.extraShots("4_right_empty", net.minecraft.world.entity.HumanoidArm.RIGHT, false);
		this.camera(CameraType.FIRST_PERSON);
	}

	private void extraShots(String name, net.minecraft.world.entity.HumanoidArm arm, boolean improvedTransparency) {
		this.context.runOnClient(minecraft -> {
			minecraft.options.mainHand().set(arm);
			minecraft.options.improvedTransparency().set(improvedTransparency);
			minecraft.options.broadcastOptions();
		});
		this.pause(20);
		this.shots(name, "first", CameraType.FIRST_PERSON);
		this.shots(name, "third", CameraType.THIRD_PERSON_FRONT);
	}

	private void shots(String name, String view, CameraType camera) {
		this.camera(camera);
		for (int opacity : new int[] {100, 40, 0}) {
			this.configure(config -> {
				for (ModConfig.View settings : new ModConfig.View[] {config.firstPerson, config.thirdPerson}) {
					settings.handOpacity = opacity;
					settings.itemOpacity = opacity;
				}
			});
			this.pause(3);
			this.context.takeScreenshot(view + "_" + name + "_" + opacity);
		}
	}

	private void camera(CameraType camera) {
		this.context.runOnClient(minecraft -> minecraft.options.setCameraType(camera));
	}

	/** Starts from the defaults, without fading so that pictures are the same every time. */
	private void configure(Consumer<ModConfig> change) {
		this.context.runOnClient(minecraft -> {
			ModConfig config = RightsHandClient.config();
			config.firstPerson = new ModConfig.View();
			config.thirdPerson = new ModConfig.View();
			config.detection = RegionTracker.Mode.COMBINED;
			config.fadeMillis = 0;
			config.hands = ModConfig.Hands.MAIN;
			config.hideInAdventure = true;
			config.overlay = false;
			config.overlayColor = 0xFF0000;
			config.overlayTint = 25;
			config.overlayRange = 48;
			config.overlayOwn = false;
			config.ownColor = 0x30E050;
			config.overlayInAdventure = true;
			change.accept(config);
			RightsHandClient.settingsChanged();
		});
	}

	private void expect(String place, int x, Rights expected) {
		this.expect(place, x, 0, expected);
	}

	private void expect(String place, int x, int z, Rights expected) {
		this.teleport(x, z);
		long start = System.nanoTime();
		this.await(place, () -> this.rights() == expected);
		this.log(place + " -> " + expected + " after " + (System.nanoTime() - start) / 1_000_000 + " ms");
		// Must stay that way once all answers arrived
		this.pause(60);
		this.check(place + " stays " + expected + " but is " + this.rights(), this.rights() == expected);
		this.check(place + ": the server agrees with " + expected, this.canReallyBreak(x, z + 1) == (expected == Rights.ALLOWED));
	}

	/** Breaks a plant and lets the server tell whether it is gone. */
	private boolean canReallyBreak(int x, int z) {
		String position = x + " -60 " + z;
		this.rcon.run("setblock " + position + " short_grass");
		this.pause(10);
		this.context.runOnClient(minecraft -> minecraft.gameMode.startDestroyBlock(new net.minecraft.core.BlockPos(x, -60, z), net.minecraft.core.Direction.UP));
		this.pause(10);
		boolean broken = this.rcon.run("execute if block " + position + " air").contains("passed");
		boolean intact = this.rcon.run("execute if block " + position + " short_grass").contains("passed");
		this.check("either broken or intact", broken != intact);
		this.rcon.run("setblock " + position + " air");
		return broken;
	}

	private void teleport(int x, int z) {
		this.rcon.run("tp Tester " + (x + 0.5) + " -60 " + (z + 0.5) + " 0 10");
		this.await("teleport", () -> this.context.computeOnClient(minecraft -> minecraft.player.getBlockX() == x && minecraft.player.getBlockZ() == z));
	}

	private Rights rights() {
		return this.context.computeOnClient(minecraft -> RightsHandClient.rights());
	}

	private void check(String what, boolean passed) {
		if (!passed) throw new AssertionError(what);
	}

	private void await(String what, BooleanSupplier condition) {
		for (int i = 0; i < 400; i++) {
			if (condition.getAsBoolean()) return;
			this.pause(1);
		}
		throw new AssertionError("Timed out: " + what + ", rights are " + this.rights());
	}

	/** Ticks in real time, because the server does too. */
	private void pause(int ticks) {
		for (int i = 0; i < ticks; i++) {
			this.context.waitTick();
			try {
				Thread.sleep(30);
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private void log(String text) {
		RightsHandClient.LOGGER.info("[TEST] {}", text);
	}
}
