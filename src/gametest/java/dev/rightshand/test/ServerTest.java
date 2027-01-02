package dev.rightshand.test;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import dev.rightshand.OtherPlayers;
import dev.rightshand.RightsHandClient;
import dev.rightshand.config.ConfigScreen;
import dev.rightshand.config.ModConfig;
import dev.rightshand.config.ServerList;
import dev.rightshand.map.MapAreas;
import dev.rightshand.map.MapMods;
import dev.rightshand.region.RegionColor;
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
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/** Plays on a real Paper server with WorldGuard, see docs/development.md. Skipped unless -PtestPort is given. */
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
		this.configure(config -> { });
		this.join(address);
		this.rcon.run("gamemode survival Tester");
		this.rcon.run("clear Tester");

		String plugin = System.getProperty("rightshand.plugin", "");
		if (!plugin.isEmpty() && !System.getProperty("rightshand.pictures", "").contains("only-others")) {
			this.checkPluginPull(plugin.equals("nearby"));
			this.checkHidden(plugin.equals("nearby"));
			if (!System.getProperty("rightshand.config", "").isEmpty()) this.checkSwitchedOff(address);
			this.checkOthers(true);
			this.checkPlugin(plugin.equals("nearby"));
			if (MapMods.isInstalled()) {
				this.leave();
				this.join(address);
				this.await("the plugin after joining again", RightsHandClient::hasServerPlugin);
				this.checkMaps(true);
				this.checkRegions();
			}
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("PLUGIN-PASSED");
			return;
		}
		if (System.getProperty("rightshand.pictures", "").contains("only-maps")) {
			this.visitRegions();
			this.checkServers(address);
			if (MapMods.isInstalled()) this.checkMaps(false);
			this.checkPull();
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("MAPS-PASSED");
			return;
		}
		if (System.getProperty("rightshand.pictures", "").contains("only-settings")) {
			this.visitRegions();
			this.checkGlobal();
			this.checkMergedSettings();
			this.checkSettings();
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("SETTINGS-PASSED");
			return;
		}
		if (System.getProperty("rightshand.pictures", "").contains("only-regions")) {
			this.visitRegions();
			this.checkRegions();
			this.takeArmorPictures();
			this.checkOthers(false);
			this.checkWalking(address);
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("REGIONS-PASSED");
			return;
		}
		if (System.getProperty("rightshand.pictures", "").contains("only-punchy")) {
			this.takePunchyPictures();
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("PUNCHY-PASSED");
			return;
		}
		if (System.getProperty("rightshand.pictures", "").contains("only-others")) {
			this.checkOthers(!plugin.isEmpty());
			this.leave();
			this.context.setScreen(TitleScreen::new);
			this.log("OTHERS-PASSED");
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

		this.checkServers(address);
		if (MapMods.isInstalled()) this.checkMaps(false);
		this.configure(config -> { });
		this.teleport(24, 0);
		this.pause(12);
		this.checkOverlay();
		this.checkCliffs();
		this.checkOverlaps();
		this.checkRegions();
		this.takeArmorPictures();
		this.checkOthers(false);
		this.checkWalking(address);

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

		this.checkSettings();

		// Bob's region was saved while its build flag was changed
		this.teleport(24, 0);
		this.recheck();
		this.await("fresh borders", () -> this.rights() == Rights.DENIED);
		this.pause(60);
		this.teleport(-6, 0);
		this.pause(10);

		this.leave();
		this.checkStored("mine", "bobs", "plot", "triangle");

		this.join(address);
		this.checkPull();
		this.leave();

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
	/** The region "far" is 5000 blocks away. */
	private void checkPluginPull(boolean nearby) {
		this.configure(config -> config.overlay = true);
		this.rcon.run("deop Tester");
		boolean luckPerms = this.rcon.run("plugins").contains("LuckPerms");
		this.log("LUCKPERMS " + luckPerms);
		String[] permission = luckPerms
				? new String[] {"lp user Tester permission set rightshand.pull true", "lp user Tester permission unset rightshand.pull"}
				: new String[] {"op Tester", "deop Tester"};
		this.rcon.run(permission[1]);
		this.await("the plugin", () -> RightsHandClient.hasServerPlugin() && RightsHandClient.serverRegions().covers(0, 0));
		this.pause(20);
		this.check("not everything is known yet", !this.knowsFar());
		int before = this.pluginRegions();
		this.pluginPull("refused");
		this.check("needs the permission", !this.knowsFar());

		this.rcon.run(permission[0]);
		this.pause(40);
		this.pluginPull("done");
		this.check("everything is known", this.knowsFar());
		this.check("regions nobody visited are in the overlay: " + before + ", " + this.pluginRegions(), this.pluginRegions() >= 9);
		// Other updates do not forget it again
		this.teleport(60, 12);
		this.pause(40);
		this.check("still known", this.knowsFar());
		if (MapMods.isInstalled()) this.await("far away on the map", () -> this.map(5005, 0) != 0);

		this.rcon.run(permission[1]);
		this.pause(60);
		this.check("as before without the permission: " + this.pluginRegions(), this.pluginRegions() >= 9 == nearby);
		this.rcon.run("tp Tester -6 -60 0");
		this.pause(20);
		this.log("PLUGIN-PULL");
	}

	private boolean knows(String id) {
		return this.context.computeOnClient(minecraft -> RightsHandClient.serverRegions().everSeen().stream().anyMatch(region -> region.region().id().equals(id) || region.region().parents().contains(id)));
	}

	private void checkHidden(boolean nearby) {
		this.configure(config -> {
			config.overlay = true;
			config.overlayOwn = true;
			config.showNotice = true;
		});
		for (int x : new int[] {24, 45}) {
			this.teleport(x, 0);
			this.pause(15);
			this.context.takeScreenshot("name_" + x);
		}
		this.teleport(54, 0);
		this.await("known by name", () -> this.knows("city") && this.knows("plot") && this.rights() == Rights.ALLOWED);
		this.pause(10);
		this.context.takeScreenshot("name_54");
		this.teleport(45, 0);
		this.await("the city", () -> this.rights() == Rights.DENIED);

		this.rcon.run("rg flag -w world city rightshand-hide true");
		this.await("hidden with its child", () -> !this.knows("city") && !this.knows("plot") && this.rights() == Rights.ALLOWED);
		this.check("but the server still protects it", !this.canReallyBreak(45, 1));
		this.pause(100);
		this.check("a refusal tells nothing", this.rights() == Rights.ALLOWED && !this.knows("city"));

		// The child may be seen, but not whose child it is
		this.rcon.run("rg flag -w world plot rightshand-hide false");
		this.await("only the child", () -> this.knows("plot") && !this.knows("city"));
		this.teleport(54, 0);
		this.await("rights in the child", () -> this.rights() == Rights.ALLOWED);

		// Operators are no exception
		this.rcon.run("op Tester");
		this.pause(40);
		this.pluginPull("hidden");
		this.check("not even when fetching everything", this.knowsFar() && !this.knows("city"));
		this.rcon.run("deop Tester");
		this.rcon.run("rg flag -w world plot rightshand-hide");
		this.rcon.run("rg flag -w world city rightshand-hide");
		this.teleport(45, 0);
		this.await("visible again", () -> this.knows("city") && this.rights() == Rights.DENIED);
		this.configure(config -> { });
		this.log("PLUGIN-HIDDEN");
	}

	/** Changes the config.yml of the plugin, and puts it back. */
	private void checkSwitchedOff(String address) {
		java.nio.file.Path file = java.nio.file.Path.of(System.getProperty("rightshand.config"));
		boolean luckPerms = this.rcon.run("plugins").contains("LuckPerms");
		String original;
		try {
			original = java.nio.file.Files.readString(file);
			String text = original.replaceAll("(?m)^(enabled|disabled-worlds):.*\\R?", "");
			this.configure(config -> {
				config.overlay = true;
				config.overlayOwn = true;
			});
			this.teleport(24, 0);
			this.await("the overlay", () -> AreaOverlay.size()[0] > 0);
			try {
				java.nio.file.Files.writeString(file, text + "\nenabled: maybe\n");
				this.log(this.rcon.run("rightshand-server reload"));
				this.pause(30);
				this.check("a broken file changes nothing", this.rights() == Rights.DENIED);

				java.nio.file.Files.writeString(file, text + "\ndisabled-worlds: [World, nowhere]\n");
				this.log(this.rcon.run("rightshand-server reload"));
				this.await("switched off", RightsHandClient::isOffByServer);
				this.pause(5);
				this.checkNothing("switched off");
				this.context.setScreen(() -> new ConfigScreen(null));
				this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -100));
				this.pause(5);
				this.context.takeScreenshot("settings_off");
				this.context.clickScreenButton("gui.done");
				this.pluginPull("off");

				this.rcon.run("execute in minecraft:the_nether run tp Tester 24 100 0");
				this.await("on in another world", () -> !RightsHandClient.isOffByServer() && RightsHandClient.hasServerPlugin() && this.rights() == Rights.ALLOWED);
				this.rcon.run("execute in minecraft:overworld run tp Tester 24.5 -60 0.5");
				this.await("off again", RightsHandClient::isOffByServer);

				this.rcon.run(luckPerms ? "lp user Tester permission set rightshand.bypass true" : "op Tester");
				this.await("bypass", () -> !RightsHandClient.isOffByServer() && this.rights() != Rights.UNKNOWN);
				this.rcon.run(luckPerms ? "lp user Tester permission unset rightshand.bypass" : "deop Tester");
				this.await("no bypass anymore", RightsHandClient::isOffByServer);

				// Whoever joins must not see or send anything before the server says no
				this.leave();
				this.log("OFF-JOIN");
				this.context.runOnClient(minecraft -> RightsHandClient.serverRegions().reset());
				this.join(address);
				for (int i = 0; i < 60; i++) {
					this.checkNothing("after joining");
					this.pause(1);
				}
				this.check("still off", this.context.computeOnClient(minecraft -> RightsHandClient.isOffByServer()));
				this.log("OFF-JOINED");
				java.nio.file.Files.writeString(file, text + "\nenabled: false\n");
				this.log(this.rcon.run("rightshand-server reload"));
				this.pause(30);
				this.checkNothing("whole server");
			} finally {
				java.nio.file.Files.writeString(file, original);
			}
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		this.log(this.rcon.run("rightshand-server reload"));
		this.await("on again", () -> !RightsHandClient.isOffByServer() && this.rights() == Rights.DENIED && AreaOverlay.size()[0] > 0);
		this.configure(config -> { });
		this.log("PLUGIN-OFF");
	}

	private void checkNothing(String when) {
		this.check(when + ": rights " + this.rights(), this.rights() == Rights.UNKNOWN);
		this.check(when + ": no overlay", this.overlaySize()[0] == 0 && this.overlaySize()[2] == 0);
		this.check(when + ": nothing on the maps", !MapMods.isInstalled() || this.map(24, 0) == 0);
		this.check(when + ": nothing asked", this.context.computeOnClient(minecraft -> RightsHandClient.tracker().map().regions().isEmpty()));
	}

	private boolean knowsFar() {
		return this.context.computeOnClient(minecraft -> RightsHandClient.serverRegions().everSeen().stream().anyMatch(region -> region.region().minX() == 5000));
	}

	private void pluginPull(String what) {
		this.context.runOnClient(minecraft -> minecraft.player.connection.sendCommand("rightshand pull"));
		this.pause(30);
		this.context.takeScreenshot("plugin_pull_" + what);
	}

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

	/** The server list works while playing, and hides everything but the hand in adventure mode. */
	private void checkServers(String address) {
		this.configure(config -> {
			config.overlay = true;
			config.overlayOwn = true;
		});
		this.teleport(24, 0);
		this.await("rights and overlay", () -> this.rights() == Rights.DENIED && this.overlaySize()[0] > 0);
		this.configure(config -> {
			config.overlay = true;
			config.serverMode = ServerList.Mode.ONLY;
			config.servers = "*.example.com";
		});
		this.pause(5);
		this.check("nothing on other servers", this.rights() == Rights.UNKNOWN && Arrays.equals(new int[4], this.overlaySize()));
		this.checkVisible("hand on other servers", 1, 1);
		this.log("SERVERS-OFF");
		this.teleport(45, 0);
		this.pause(60);
		this.log("SERVERS-ON");
		this.context.getInput().pressKey(InputConstants.KEY_H);
		this.pause(3);
		this.check("the key changes nothing here", RightsHandClient.config().overlay);
		this.context.takeScreenshot("server_not_listed");
		this.rcon.run("gamemode adventure Tester");
		this.pause(10);
		this.checkVisible("adventure on other servers", 0, 1);
		this.rcon.run("gamemode survival Tester");

		// The button in the settings
		this.context.setScreen(() -> new ConfigScreen(null));
		this.clickInList("rightshand.servers.add");
		this.pause(3);
		this.check("added: " + RightsHandClient.config().servers, RightsHandClient.config().servers.equals("*.example.com, " + address));
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -100));
		this.pause(3);
		this.context.takeScreenshot("settings_servers");
		this.context.clickScreenButton("gui.done");
		this.await("on again", () -> this.rights() == Rights.DENIED);
		this.context.setScreen(() -> new ConfigScreen(null));
		this.clickInList("rightshand.servers.remove");
		this.context.clickScreenButton("gui.done");
		this.pause(5);
		this.check("removed: " + RightsHandClient.config().servers, RightsHandClient.config().servers.equals("*.example.com") && this.rights() == Rights.UNKNOWN);
		this.configure(config -> {
			config.serverMode = ServerList.Mode.EXCEPT;
			config.servers = "127.0.0.*";
		});
		this.pause(5);
		this.check("except listed", this.rights() == Rights.UNKNOWN);
		this.configure(config -> { });
		this.await("all servers", () -> this.rights() == Rights.DENIED);
		this.log("SERVERS-OK");
	}

	/** @return opacity of the map at a place, 0 for nothing, negative where own regions are */
	private int map(int x, int z) {
		int[] colors = this.context.computeOnClient(minecraft -> MapAreas.colors("minecraft:overworld", x >> 4, z >> 4));
		int color = colors == null ? 0 : colors[(z & 15) << 4 | x & 15];
		return (color >> 8 & 0xFF) == 0xFF ? color & 0xFF : -(color & 0xFF);
	}

	/** With Xaero's maps. The pictures show whether they draw it, the rest is checked here. */
	private void checkMaps(boolean plugin) {
		this.configure(config -> {
			config.overlay = true;
			config.overlayOwn = true;
			config.overlayTint = 0;
			config.overlayLine = 0;
			config.ownTint = 0;
			config.ownLine = 0;
		});
		int tint = Math.round(255 * 0.35F);
		// Drawing needs the ground around to be loaded and explored
		this.teleport(60, 12);
		this.await("maps", () -> this.map(24, 0) == tint && this.map(5, 0) == -tint && this.map(16, 0) == 255 && this.map(15, 0) == -255);
		this.check("wilderness", this.map(-6, 0) == 0);
		this.check("plot in the city", this.map(54, 0) == -tint && this.map(45, 0) == tint);
		this.check("polygon " + this.map(103, 0), this.map(103, 0) == tint && this.map(129, 15) == 0);
		this.pause(200);
		this.context.takeScreenshot("map_minimap");
		this.mapPicture("map_world");

		// The overlay key
		String[] kinds = {"others", "own", "none"};
		for (int i = 0; i < 3; i++) {
			this.context.getInput().pressKey(InputConstants.KEY_H);
			this.pause(5);
			this.check(kinds[i] + " on the map", this.map(24, 0) == (i == 0 ? tint : 0) && this.map(5, 0) == (i == 1 ? -tint : 0));
			if (i < 2) this.mapPicture("map_world_" + kinds[i]);
		}
		this.context.getInput().pressKey(InputConstants.KEY_H);

		// Still there from far away
		this.rcon.run("gamemode creative Tester");
		this.rcon.run("tp Tester 3000 100 3000");
		this.pause(60);
		this.check("remembered", this.map(24, 0) == tint && this.map(5, 0) == -tint);
		this.rcon.run("execute in minecraft:the_nether run tp Tester 24 100 0");
		this.pause(60);
		this.check("remembered in another world", this.map(24, 0) == tint && this.map(5, 0) == -tint);
		// Also when the maps start again there
		this.configure(config -> {
			config.overlay = true;
			config.overlayOwn = true;
			config.maps = false;
		});
		this.pause(3);
		this.check("switched off", this.map(24, 0) == 0);
		this.configure(config -> {
			config.overlay = true;
			config.overlayOwn = true;
		});
		this.await("switched on in another world", () -> this.map(24, 0) == tint && this.map(5, 0) == -tint);
		this.rcon.run("execute in minecraft:overworld run tp Tester 60 -60 12");
		this.pause(40);
		this.rcon.run("gamemode survival Tester");

		String names = this.context.computeOnClient(minecraft -> {
			net.minecraft.network.chat.Component text = MapAreas.names("minecraft:overworld", 54, 0);
			return text == null ? "" : text.getString();
		});
		this.check("names: " + names, names.contains("plot, city"));

		this.configure(config -> {
			config.overlay = true;
			config.maps = false;
		});
		this.pause(5);
		this.check("switched off", this.map(24, 0) == 0);
		this.configure(config -> {
			config.overlay = true;
			config.mapTint = 0;
			config.mapLine = 50;
		});
		this.await("only lines", () -> this.map(16, 0) == 128 && this.map(24, 0) == 0);
		this.context.setScreen(() -> new ConfigScreen(null));
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -20));
		this.pause(3);
		this.context.takeScreenshot("settings_maps");
		this.context.clickScreenButton("gui.done");

		// Leaving and joining again
		if (plugin) {
			this.configure(config -> config.overlay = true);
			this.leave();
			this.check("nothing without a server", this.map(24, 0) == 0);
			this.join("127.0.0.1:" + Integer.getInteger("rightshand.port"));
			this.rcon.run("tp Tester 3000 100 3000");
			this.await("remembered after joining again", () -> this.map(24, 0) == tint);
			this.teleport(24, 0);
			this.await("the plugin again", () -> this.rights() == Rights.DENIED);
			this.rcon.run("rg flag -w world bobs build allow");
			this.await("changes arrive on the map", () -> this.map(24, 0) == 0);
			this.rcon.run("rg flag -w world bobs build");
			this.await("changes arrive on the map again", () -> this.map(24, 0) == tint);
		}
		this.log("MAPS-OK");
	}

	/** The command that fetches every region. */
	private void checkPull() {
		this.configure(config -> config.overlay = true);
		this.rcon.run("deop Tester");
		this.pause(20);
		this.pullUntil("not permitted");

		for (int i = 0; i < 12; i++) {
			this.rcon.run("rg define -w world -g pull" + i);
		}
		boolean luckPerms = this.rcon.run("plugins").contains("LuckPerms");
		this.log("LUCKPERMS " + luckPerms);
		this.rcon.run(luckPerms ? "lp user Tester permission set worldguard.region.list true" : "op Tester");
		this.pause(20);
		this.context.runOnClient(minecraft -> RightsHandClient.tracker().changeWorld(new dev.rightshand.region.RegionMap()));
		this.teleport(-6, 0);
		this.pullUntil("everything");
		String ids = this.context.computeOnClient(minecraft -> RightsHandClient.tracker().map().regions().stream().map(dev.rightshand.region.Region::id).sorted().toList().toString());
		this.log("PULLED " + ids);
		for (String id : new String[] {"mine", "bobs", "city", "plot", "triangle", "pull11", "__global__"}) this.check(id + " is known", ids.contains(id));

		this.log("PULL-WALK");
		for (int x : new int[] {5, 24, 45, 54, -6}) {
			this.teleport(x, 0);
			this.pause(10);
			this.check("known at " + x, this.rights() == (x == 24 || x == 45 ? Rights.DENIED : Rights.ALLOWED));
		}
		this.log("PULL-WALKED");
		for (int i = 0; i < 12; i++) this.rcon.run("rg remove -w world pull" + i);
		this.rcon.run(luckPerms ? "lp user Tester permission unset worldguard.region.list" : "deop Tester");
		this.pause(20);
		this.configure(config -> { });
		this.log("PULL-OK");
	}

	private void pullUntil(String what) {
		this.context.runOnClient(minecraft -> minecraft.player.connection.sendCommand("rightshand pull"));
		for (int i = 0; i < 1500 && this.context.computeOnClient(minecraft -> RightsHandClient.tracker().isPulling()); i++) {
			this.pause(1);
			if (i == 150) this.context.takeScreenshot("pull_progress");
		}
		this.pause(5);
		this.context.takeScreenshot("pull_" + what.replace(' ', '_'));
	}

	private void clickInList(String key) {
		String text = net.minecraft.network.chat.Component.translatable(key).getString();
		this.context.runOnClient(minecraft -> {
			java.util.Deque<net.minecraft.client.gui.components.events.GuiEventListener> open = new java.util.ArrayDeque<>(minecraft.gui.screen().children());
			while (!open.isEmpty()) {
				var next = open.pop();
				if (next instanceof net.minecraft.client.gui.components.events.ContainerEventHandler parent) open.addAll(parent.children());
				if (next instanceof net.minecraft.client.gui.components.Button button && button.getMessage().getString().equals(text)) {
					this.check(key + " can be pressed", button.active);
					button.onPress(null);
					return;
				}
			}
			throw new AssertionError("No button " + text);
		});
	}

	private void mapPicture(String name) {
		this.context.getInput().pressKey(InputConstants.KEY_M);
		this.pause(60);
		String screen = this.context.computeOnClient(minecraft -> String.valueOf(minecraft.gui.screen()));
		this.check("the world map is open, but " + screen, screen.contains("GuiMap"));
		// Over the own plot in the city
		this.context.getInput().setCursorPos(this.context.computeOnClient(minecraft -> minecraft.getWindow().getScreenWidth() / 2.0 - 12),
				this.context.computeOnClient(minecraft -> minecraft.getWindow().getScreenHeight() / 2.0 - 30));
		this.pause(10);
		this.context.takeScreenshot(name);
		this.context.setScreen(() -> null);
		this.pause(5);
	}

	private void leave() {
		this.context.runOnClient(minecraft -> minecraft.player.connection.getConnection().disconnect(net.minecraft.network.chat.Component.literal("done")));
		this.pause(20);
	}

	private java.util.List<java.nio.file.Path> storedFiles() throws java.io.IOException {
		try (var files = java.nio.file.Files.list(ModConfig.directory().resolve("regions"))) {
			return files.filter(file -> file.toString().matches(".*[0-9]\\.json")).toList();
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
		this.checkGlobal();
		this.configure(config -> { });
		this.teleport(24, 0);
		this.pause(12);
		this.log("OVERLAPS-OK");
	}

	private void visitRegions() {
		this.configure(config -> { });
		for (int x : new int[] {24, 5, 45, 54, 103}) {
			this.teleport(x, 0);
			this.await("region at " + x, () -> this.rights() != Rights.UNKNOWN);
			this.pause(60);
		}
		this.teleport(129, 15);
		this.await("outside of the polygon", () -> this.rights() == Rights.ALLOWED);
		this.pause(60);
	}

	/** The grid, a color for each region, and their names. */
	private void checkRegions() {
		this.rcon.run("gamemode spectator Tester");
		Consumer<ModConfig> grid = config -> {
			config.overlayOwn = true;
			config.overlayTint = 0;
			config.ownTint = 0;
			config.overlayGrid = 80;
			config.ownGrid = 80;
			config.overlayRange = 64;
		};
		this.view("grid", 5, -50, 14, -120, 20, grid);
		int regions = this.shownRegions();
		this.check("regions with a grid: " + regions, regions >= 4);
		for (boolean improved : new boolean[] {true, false}) {
			this.context.runOnClient(minecraft -> minecraft.options.improvedTransparency().set(improved));
			String suffix = improved ? "" : "_plain";
			this.view("grid_city" + suffix, 34, -50, 14, -120, 20, grid);
			this.view("grid_only" + suffix, 34, -50, 14, -120, 20, grid.andThen(config -> config.overlayLine = config.ownLine = 0));
			// From below the ground everything is hidden, but still there
			this.view("grid_hidden" + suffix, 20, -62.5, 0, -90, -10, grid);
			this.view("grid_far" + suffix, 60, 20, 60, 180, 45, grid.andThen(config -> config.overlayRange = 0));
			this.view("colors" + suffix, 34, -50, 14, -120, 25, config -> {
				config.overlayColors = ModConfig.Colors.REGIONS;
				config.regionsTint = 40;
			});
		}
		this.view("grid_polygon", 100, -45, 30, -160, 35, grid);
		this.view("colors_grid", 34, -50, 14, -120, 20, grid.andThen(config -> {
			config.overlayColors = ModConfig.Colors.REGIONS;
			config.regionsGrid = 80;
			// Do not count
			config.overlay = config.overlayOwn = false;
		}));
		this.check("own shaders", this.context.computeOnClient(minecraft -> dev.rightshand.render.GridOverlay.usesOwnShaders()) != Boolean.getBoolean("rightshand.simpleOverlay"));
		int[] all = this.overlaySize();
		this.check("colored " + Arrays.toString(all), all[0] > 0 && all[1] > 0 && all[2] > 0 && all[3] > 0);
		this.context.getInput().pressKey(InputConstants.KEY_H);
		this.pause(5);
		this.check("nothing", !RightsHandClient.config().overlayRegions && this.shownRegions() == 0 && Arrays.equals(new int[4], this.overlaySize()));
		this.context.getInput().pressKey(InputConstants.KEY_H);
		this.pause(40);
		this.check("everything again " + Arrays.toString(this.overlaySize()), Arrays.equals(all, this.overlaySize()) && this.shownRegions() >= regions);
		this.check("the other settings stay", !RightsHandClient.config().overlay && !RightsHandClient.config().overlayOwn);

		if (MapMods.hasWaypoints()) this.checkNames();
		this.checkMergedSettings();
		this.context.clickScreenButton("gui.done");
		this.rcon.run("gamemode survival Tester");
		this.log("REGIONS-OK");
	}

	/** Any button that shows this text at its start. */
	private net.minecraft.client.gui.components.AbstractButton find(net.minecraft.client.Minecraft minecraft, String key) {
		String text = net.minecraft.network.chat.Component.translatable(key).getString();
		java.util.Deque<net.minecraft.client.gui.components.events.GuiEventListener> open = new java.util.ArrayDeque<>(minecraft.gui.screen().children());
		while (!open.isEmpty()) {
			var next = open.pop();
			if (next instanceof net.minecraft.client.gui.components.events.ContainerEventHandler parent) open.addAll(parent.children());
			if (next instanceof net.minecraft.client.gui.components.AbstractButton button && button.getMessage().getString().startsWith(text)) return button;
		}
		throw new AssertionError("No button " + text);
	}

	/** Joins again and runs through overlapping regions. What is known must never disappear, not even for a moment. */
	private void checkWalking(String address) {
		this.leave();
		this.configure(config -> {
			config.secondsBetweenCommands = 30;
			config.blocksBetweenChecks = 32;
			config.overlay = config.overlayOwn = true;
		});
		this.rcon.run("gamemode survival Tester");
		this.join(address);
		this.rcon.run("effect give Tester speed 60 3 true");
		int[][] ways = {{-6, 0, -90}, {80, 0, 90}, {0, 52, -90}, {40, 52, 90}};
		for (int[] way : ways) {
			this.rcon.run("tp Tester " + (way[0] + 0.5) + " -60 " + (way[1] + 0.5) + " " + way[2] + " 0");
			this.pause(20);
			int before = this.known();
			this.context.getInput().holdKey(options -> options.keyUp);
			for (int i = 0; i < 100; i++) {
				this.pause(1);
				int now = this.known();
				this.check("a region is gone at " + this.context.computeOnClient(minecraft -> minecraft.player.position()) + ", " + now + " of " + before, now >= before);
				before = now;
			}
			this.context.getInput().releaseKey(options -> options.keyUp);
			this.log("WALKED to " + this.context.computeOnClient(minecraft -> minecraft.player.blockPosition().toShortString()) + ", regions " + before);
		}
		this.rcon.run("effect clear Tester");
		this.configure(config -> { });
		this.teleport(24, 0);
		this.pause(12);
		this.log("WALKING-OK");
	}

	private int known() {
		return this.context.computeOnClient(minecraft -> RightsHandClient.tracker().areas().regions().size());
	}

	/** The arms disappear, the armor on them does not. */
	private void takeArmorPictures() {
		this.configure(config -> { });
		this.teleport(24, 0);
		this.await("no rights", () -> this.rights() == Rights.DENIED);
		String[] armor = {"head with diamond_helmet", "chest with diamond_chestplate", "legs with diamond_leggings", "feet with diamond_boots"};
		for (String piece : armor) this.rcon.run("item replace entity Tester armor." + piece);
		this.rcon.run("item replace entity Tester weapon.mainhand with diamond_sword");
		this.pause(20);
		this.camera(CameraType.THIRD_PERSON_FRONT);
		int[] opacities = {100, 50, 0};
		for (int opacity : opacities) {
			this.configure(config -> {
				config.hands = ModConfig.Hands.BOTH;
				config.thirdPerson.handOpacity = opacity;
				config.thirdPerson.itemOpacity = opacity;
			});
			this.pause(10);
			this.context.takeScreenshot("armor_" + opacity);
		}
		this.rcon.run("item replace entity Tester armor.chest with air");
		this.pause(10);
		this.context.takeScreenshot("armor_none");
		this.camera(CameraType.FIRST_PERSON);
		this.rcon.run("clear Tester");
		this.configure(config -> { });
		this.log("ARMOR-OK");
	}

	/** Other players only exist on this side, the server does not know them. @return the player */
	private RemotePlayer other(String name, double x, double z, GameType mode) {
		return this.context.computeOnClient(minecraft -> {
			java.util.UUID id = java.util.UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
			GameProfile profile = new GameProfile(id, name);
			RemotePlayer player = new RemotePlayer(minecraft.level, profile);
			player.setId(-1000 - name.hashCode() % 500);
			player.snapTo(x, -60, z, 180, 0);
			player.setYHeadRot(180);
			player.setYBodyRot(180);
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
			player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TORCH));
			minecraft.level.addEntity(player);
			if (mode == null) return player;
			try {
				PlayerInfo info = new PlayerInfo(profile, false);
				var setMode = PlayerInfo.class.getDeclaredMethod("setGameMode", GameType.class);
				setMode.setAccessible(true);
				setMode.invoke(info, mode);
				var infos = net.minecraft.client.multiplayer.ClientPacketListener.class.getDeclaredField("playerInfoMap");
				infos.setAccessible(true);
				@SuppressWarnings("unchecked")
				var map = (java.util.Map<java.util.UUID, PlayerInfo>) infos.get(minecraft.getConnection());
				map.put(id, info);
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
			return player;
		});
	}

	private boolean hides(RemotePlayer player) {
		return this.context.computeOnClient(minecraft -> OtherPlayers.fade(player)) == 1;
	}

	/** Other players lose their hands where they have no rights, but only if that is certain. */
	private void checkOthers(boolean plugin) {
		this.configure(config -> { });
		this.teleport(54, 0);
		this.pause(40);
		this.teleport(45, 1);
		this.await("no rights", () -> this.rights() == Rights.DENIED);
		this.pause(60);
		RemotePlayer stranger = this.other("Stranger", 44.5, 2.5, GameType.SURVIVAL);
		RemotePlayer bob = this.other("Bob", 46.5, 2.5, GameType.SURVIVAL);
		RemotePlayer guest = this.other("Guest", 54.5, 0.5, GameType.SURVIVAL);
		RemotePlayer npc = this.other("Shop", 45.5, -5.5, null);
		RemotePlayer adventurer = this.other("Adventurer", 5.5, 3.5, GameType.ADVENTURE);
		RemotePlayer wanderer = this.other("Wanderer", -6.5, 3.5, GameType.SURVIVAL);
		this.await("a stranger in the city", () -> this.hides(stranger));
		this.check("Bob in his region", !this.hides(bob));
		this.check("a stranger in the plot of the player", this.hides(guest));
		this.check("no real player", !this.hides(npc));
		this.check("in adventure mode", this.hides(adventurer));
		this.check("outside of regions", !this.hides(wanderer));
		this.configure(config -> config.hideInAdventure = false);
		this.pause(20);
		if (plugin) {
			// With "visited" nobody tells about this region before it was entered
			this.check("adventure setting off, but not in their region", this.hides(adventurer) == RightsHandClient.serverRegions().map().regions()
					.stream().anyMatch(region -> region.id().equals("mine")));
			this.teleport(5, 0);
			this.await("not in their region, which is known now", () -> this.hides(adventurer));
			this.teleport(45, 1);
			this.await("no rights again", () -> this.rights() == Rights.DENIED);
		}

		this.rcon.run("tp Tester 45.5 -60 -1.5 0 10");
		this.pause(10);
		for (int opacity : new int[] {0, 50}) {
			this.configure(config -> {
				config.hands = ModConfig.Hands.BOTH;
				config.thirdPerson.handOpacity = opacity;
				config.thirdPerson.itemOpacity = opacity;
			});
			this.pause(10);
			this.context.takeScreenshot("others_" + opacity);
		}
		this.camera(CameraType.THIRD_PERSON_BACK);
		this.configure(config -> config.hands = ModConfig.Hands.BOTH);
		this.pause(10);
		this.context.takeScreenshot("others_and_me");
		this.camera(CameraType.FIRST_PERSON);
		this.configure(config -> config.otherPlayers = false);
		this.check("setting off", !this.hides(stranger) && !this.hides(adventurer));
		this.pause(5);
		this.context.takeScreenshot("others_off");
		this.configure(config -> { });

		// Walking over the border counts at once
		this.context.runOnClient(minecraft -> stranger.snapTo(-6.5, -60, 2.5, 180, 0));
		this.check("left the region", !this.hides(stranger));
		this.context.runOnClient(minecraft -> stranger.snapTo(44.5, -60, 2.5, 180, 0));
		this.check("entered the region", this.hides(stranger));

		if (plugin) {
			this.context.runOnClient(minecraft -> stranger.snapTo(24.5, -60, 2.5, 180, 0));
			this.check("could be in the group that is a member", !this.hides(stranger));
			this.context.runOnClient(minecraft -> stranger.snapTo(44.5, -60, 2.5, 180, 0));
			for (String who : new String[] {stranger.getUUID().toString(), "g:nobody"}) {
				this.rcon.run("rg addmember -w world city " + who);
				this.await("member " + who, () -> !this.hides(stranger));
				this.rcon.run("rg removemember -w world city " + who);
				this.await("no member anymore " + who, () -> this.hides(stranger));
			}
			this.check("known by name", this.context.computeOnClient(minecraft -> RightsHandClient.serverRegions().map().regions().stream()
					.anyMatch(region -> region.id().equals("city") && region.owners().players().contains("bob"))));
			this.rcon.run("op Tester");
			this.await("rights as operator", () -> this.rights() == Rights.ALLOWED);
			this.pause(15);
			this.check("others have none because of that", this.hides(stranger) && !this.hides(bob));
			this.rcon.run("deop Tester");
			this.await("no operator anymore", () -> this.rights() == Rights.DENIED);
		}
		this.context.runOnClient(minecraft -> {
			for (RemotePlayer player : new RemotePlayer[] {stranger, bob, guest, npc, adventurer, wanderer}) {
				minecraft.level.removeEntity(player.getId(), net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
				minecraft.getConnection().handlePlayerInfoRemove(new net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket(java.util.List.of(player.getUUID())));
			}
		});
		this.log("OTHERS-OK");
	}

	/** Land without a region is only marked if the setting says so, in every game mode. */
	private void checkGlobal() {
		this.rcon.run("rg flag -w world __global__ passthrough deny");
		// Bob's region with land around it, seen from outside
		this.configure(config -> config.overlay = config.overlayOwn = true);
		this.teleport(-6, 0);
		this.recheck();
		this.await("locked land", () -> this.rights() == Rights.DENIED);
		// To stand on for the pictures
		this.rcon.run("setblock 24 -51 24 barrier");
		for (String mode : new String[] {"adventure", "survival"}) {
			this.rcon.run("gamemode " + mode + " Tester");
			this.configure(config -> config.overlay = config.overlayOwn = true);
			this.teleport(-6, 0);
			this.pause(60);
			int[] regions = this.overlaySize();
			this.check("regions in " + mode + " " + Arrays.toString(regions), regions[0] > 0);
			if (MapMods.isInstalled()) this.await("map without locked land in " + mode, () -> this.map(-6, 0) == 0 && this.map(24, 0) != 0);
			this.view("global_off_" + mode, 24.5, -50, 24.5, 180, 35, config -> config.overlay = config.overlayOwn = true);
			this.view("global_on_" + mode, 24.5, -50, 24.5, 180, 35, config -> config.overlay = config.overlayOwn = config.overlayGlobal = true);
			this.teleport(-6, 0);
			this.pause(60);
			int[] all = this.overlaySize();
			this.check("everything in " + mode + " " + Arrays.toString(all), all[0] > 0 && !Arrays.equals(all, regions));
			if (MapMods.isInstalled()) this.await("map with locked land in " + mode, () -> this.map(-6, 0) != 0 && this.map(24, 0) != 0);
		}
		this.rcon.run("rg flag -w world __global__ passthrough");
		this.rcon.run("setblock 24 -51 24 air");
		this.configure(config -> { });
		this.recheck();
		this.await("open land again", () -> this.rights() == Rights.ALLOWED);
		// The game mode alone changes nothing, building is allowed here
		this.configure(config -> config.overlay = config.overlayOwn = config.overlayGlobal = true);
		this.pause(60);
		int[] survival = this.overlaySize();
		this.rcon.run("gamemode adventure Tester");
		this.pause(60);
		this.check("same in adventure " + Arrays.toString(survival) + " " + Arrays.toString(this.overlaySize()), survival[0] > 0 && Arrays.equals(survival, this.overlaySize()));
		if (MapMods.isInstalled()) this.check("open land on the map in adventure", this.map(-6, 0) == 0 && this.map(24, 0) != 0);
		this.rcon.run("gamemode survival Tester");
		this.configure(config -> { });
		this.pause(10);
		this.log("GLOBAL-OK");
	}

	/** Everything on the settings screen, and both profiles. */
	private void checkSettings() {
		this.context.setScreen(() -> new ConfigScreen(null));
		this.pause(5);
		this.context.takeScreenshot("settings");
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -20));
		this.pause(5);
		this.context.takeScreenshot("settings_middle");
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -100));
		this.pause(5);
		this.context.takeScreenshot("settings_bottom");

		// Both profiles, then done
		for (String profile : new String[] {"info", "default"}) {
			this.context.runOnClient(minecraft -> {
				RightsHandClient.config().firstPerson.handOpacity = 55;
				RightsHandClient.config().hands = ModConfig.Hands.BOTH;
				RightsHandClient.config().myGroups = "vip";
			});
			this.context.clickScreenButton("rightshand.profile." + profile);
			this.pause(3);
			this.context.runOnClient(minecraft -> {
				boolean info = profile.equals("info");
				for (ModConfig config : new ModConfig[] {RightsHandClient.config(), ModConfig.load()}) {
					this.check(profile, config.firstPerson.handOpacity == 50 && config.hands == ModConfig.Hands.OFF && config.myGroups.isEmpty());
					this.check(profile + " overlay", config.shownKinds() == 0 && config.waypoints == info
							&& config.overlayColors == (info ? ModConfig.Colors.REGIONS : ModConfig.Colors.RIGHTS));
				}
				this.check("still in the settings", minecraft.gui.screen() instanceof ConfigScreen);
				minecraft.gui.screen().mouseScrolled(400, 200, 0, -20);
			});
			this.pause(5);
			this.context.takeScreenshot("settings_profile_" + profile);
		}
		this.context.clickScreenButton("gui.done");
		this.pause(3);
		this.check("done closes", this.context.computeOnClient(minecraft -> minecraft.gui.screen() == null));
		this.log("RESET-OK");
	}

	private void checkMergedSettings() {
		this.configure(config -> { });
		this.context.setScreen(() -> new ConfigScreen(null));
		this.context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(400, 200, 0, -24));
		this.pause(3);
		this.context.takeScreenshot("settings_regions");
		// Another section, at the same place
		double[] place = this.context.computeOnClient(minecraft -> {
			var button = this.find(minecraft, "rightshand.option.overlay_colors");
			double scale = (double) minecraft.getWindow().getScreenWidth() / minecraft.getWindow().getGuiScaledWidth();
			return new double[] {(button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale};
		});
		this.context.getInput().setCursorPos(place[0], place[1]);
		this.context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		this.pause(3);
		this.check("each region", RightsHandClient.config().overlayColors == ModConfig.Colors.REGIONS);
		this.context.takeScreenshot("settings_regions_merged");
	}

	private void checkNames() {
		this.context.runOnClient(minecraft -> {
			try {
				var find = Class.forName("xaero.hud.minimap.waypoint.WaypointColor").getMethod("fromIndex", int.class);
				for (int color = 1; color <= RegionColor.COUNT; color++) {
					Object waypointColor = find.invoke(null, color - 1);
					int rgb = (int) waypointColor.getClass().getMethod("getHex").invoke(waypointColor) & 0xFFFFFF;
					this.check(waypointColor + " is " + Integer.toHexString(rgb), rgb == RegionColor.rgb(color));
				}
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
		Consumer<ModConfig> names = config -> {
			config.overlayOwn = true;
			config.waypoints = true;
			config.overlayRange = 64;
		};
		this.check("no names yet", this.shownNames().isEmpty());
		this.view("names", 34, -50, 14, -120, 20, names);
		this.check("names " + this.shownNames(), this.shownNames().containsAll(java.util.List.of("bobs", "city", "plot")) && !this.shownNames().contains("poly"));
		this.view("names_colors", 34, -50, 14, -120, 20, names.andThen(config -> config.overlayColors = ModConfig.Colors.REGIONS));
		this.mapPicture("map_world_names");
		// Xaero's list of waypoints
		this.context.getInput().pressKey(InputConstants.KEY_U);
		this.pause(20);
		String screen = this.context.computeOnClient(minecraft -> String.valueOf(minecraft.gui.screen()));
		this.check("the list of waypoints is open, but " + screen, screen.contains("GuiWaypoints"));
		this.context.takeScreenshot("waypoint_list");
		this.context.setScreen(() -> null);
		this.pause(5);
		this.context.getInput().pressKey(InputConstants.KEY_H);
		this.pause(5);
		this.check("no names without regions", this.shownNames().isEmpty());
		this.view("names", 34, -50, 14, -120, 20, names);
		this.context.getInput().pressKey(InputConstants.KEY_H);
		this.pause(5);
		this.check("only other names " + this.shownNames(), this.shownNames().contains("city") && !this.shownNames().contains("plot"));
		this.context.getInput().pressKey(InputConstants.KEY_H);
		this.context.getInput().pressKey(InputConstants.KEY_H);
		this.pause(5);
		this.check("no names without overlay", this.shownNames().isEmpty());
		this.log("NAMES-OK");
	}

	private java.util.List<String> shownNames() {
		return this.context.computeOnClient(minecraft -> MapMods.shownNames());
	}

	private int shownRegions() {
		return this.context.computeOnClient(minecraft -> dev.rightshand.render.RegionShapes.size());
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

	/** Punchy draws its own hands, so each way to fade them is different there. */
	private void takePunchyPictures() {
		var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
		this.check("Punchy is installed, use -PwithPunchy or -PwithPunchyLite", loader.isModLoaded("punchy") || loader.isModLoaded("punchy_lite"));
		this.configure(config -> { });
		this.teleport(25, 1);
		this.await("no rights", () -> this.rights() == Rights.DENIED);
		this.camera(CameraType.FIRST_PERSON);
		String[] items = {"air", "diamond_sword[enchantments={sharpness:1}]", "grass_block", "shield", "chest", "filled_map[map_id=0]"};
		for (int i = 0; i < items.length; i++) {
			this.rcon.run("item replace entity Tester weapon.mainhand with " + items[i]);
			this.rcon.run("item replace entity Tester weapon.offhand with " + (i == 5 ? "air" : "torch"));
			this.pause(40);
			this.punchyShots(i + "_" + items[i].replaceAll("\\W.*", ""), ModConfig.Hands.BOTH);
		}
		this.rcon.run("item replace entity Tester armor.chest with iron_chestplate");
		this.rcon.run("item replace entity Tester weapon.mainhand with diamond_sword");
		this.rcon.run("item replace entity Tester weapon.offhand with torch");
		this.pause(40);
		this.punchyShots("6_armor", ModConfig.Hands.BOTH);
		this.punchyShots("7_main", ModConfig.Hands.MAIN);
		this.punchyShots("8_off", ModConfig.Hands.OFF);
		this.punchyParts("a_parts", ModConfig.Hands.BOTH, new int[] {0, 50}, new int[] {50, 0}, new int[] {30, 80}, new int[] {80, 30});
		this.punchyParts("a_parts_more", ModConfig.Hands.MAIN, new int[] {30, 100}, new int[] {100, 30}, new int[] {0, 100}, new int[] {100, 0});
		this.punchySwing("b_swing", ModConfig.Hands.OFF);
		this.punchySwing("c_swing", ModConfig.Hands.MAIN);
		this.rcon.run("item replace entity Tester weapon.offhand with air");
		this.pause(40);
		this.punchyShots("9_off_empty", ModConfig.Hands.OFF);
		this.punchySwing("d_swing_empty", ModConfig.Hands.OFF);
		this.rcon.run("item replace entity Tester weapon.offhand with torch");
		this.punchyArm(net.minecraft.world.entity.HumanoidArm.LEFT);
		this.punchyShots("e_left_main", ModConfig.Hands.MAIN);
		this.punchyShots("f_left_off", ModConfig.Hands.OFF);
		this.punchyArm(net.minecraft.world.entity.HumanoidArm.RIGHT);
		if (loader.isModLoaded("punchy")) this.checkPunchyApi();
		this.rcon.run("clear Tester");
	}

	private void punchyArm(net.minecraft.world.entity.HumanoidArm arm) {
		this.context.runOnClient(minecraft -> {
			minecraft.options.mainHand().set(arm);
			minecraft.options.broadcastOptions();
		});
		this.pause(40);
	}

	/** Different opacity for hand and item. */
	private void punchyParts(String name, ModConfig.Hands hands, int[]... parts) {
		int[] order = {100, 99, 50, 0};
		for (int i = 0; i < parts.length; i++) {
			int[] part = parts[i];
			this.configure(config -> {
				config.hands = hands;
				config.firstPerson.handOpacity = part[0];
				config.firstPerson.itemOpacity = part[1];
			});
			this.pause(4);
			this.context.takeScreenshot("punchy_" + name + "_" + order[i]);
		}
	}

	/** While the main hand hits. */
	private void punchySwing(String name, ModConfig.Hands hands) {
		this.configure(config -> {
			config.hands = hands;
			config.firstPerson.handOpacity = 0;
			config.firstPerson.itemOpacity = 50;
		});
		this.pause(20);
		for (int step : new int[] {100, 99, 50, 0}) {
			if (step == 100) this.context.getInput().pressKey(options -> options.keyAttack);
			this.pause(1);
			this.context.takeScreenshot("punchy_" + name + "_" + step);
		}
		this.pause(20);
	}

	private void checkPunchyApi() {
		var registrations = this.context.computeOnClient(minecraft -> punchy.api.PunchyApi.registrations("rightshand"));
		this.log("PUNCHY " + registrations);
		this.check("Punchy uses all of it", registrations.size() == 3 && registrations.stream().noneMatch(line -> line.contains("dropped") || line.contains("slow")));
	}

	private void punchyShots(String name, ModConfig.Hands hands) {
		for (int opacity : new int[] {100, 99, 50, 0}) {
			this.configure(config -> {
				config.hands = hands;
				config.firstPerson.handOpacity = opacity;
				config.firstPerson.itemOpacity = opacity;
			});
			this.pause(4);
			this.context.takeScreenshot("punchy_" + name + "_" + opacity);
		}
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
			config.firstPerson.itemOpacity = 0;
			config.thirdPerson.itemOpacity = 0;
			config.showNotice = false;
			config.showNames = true;
			config.minutesUntilRecheck = 10;
			config.denyMessageSeconds = 30;
			config.secondsBetweenCommands = 2;
			config.blocksBetweenChecks = 4;
			config.detection = RegionTracker.Mode.COMBINED;
			config.fadeMillis = 0;
			config.hands = ModConfig.Hands.MAIN;
			config.hideInAdventure = true;
			config.otherPlayers = true;
			config.overlay = false;
			config.overlayColor = 0xFF0000;
			config.overlayTint = 25;
			config.overlayLine = 100;
			config.ownTint = 25;
			config.ownLine = 100;
			config.maps = true;
			config.mapTint = 35;
			config.mapLine = 100;
			config.serverMode = ServerList.Mode.ALL;
			config.servers = "";
			config.overlayRange = 48;
			config.overlayOwn = false;
			config.ownColor = 0x30E050;
			config.overlayGlobal = false;
			config.overlayColors = ModConfig.Colors.RIGHTS;
			config.overlayGrid = 0;
			config.ownGrid = 0;
			config.overlayRegions = true;
			config.regionsTint = 25;
			config.regionsLine = 100;
			config.regionsGrid = 0;
			config.waypoints = false;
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
