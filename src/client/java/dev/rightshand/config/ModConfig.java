package dev.rightshand.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import dev.rightshand.RightsHandClient;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Right;
import dev.rightshand.region.RightsGrid;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/** All settings, stored in {@code config/rightshand/config.json}. */
public final class ModConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** What happens to hand and item in one perspective. Opacity is in percent, 0 is invisible. */
	public static final class View {
		public boolean removeHand = true;
		public int handOpacity = 0;
		public boolean removeItem = true;
		public int itemOpacity = 50;

		public View() { }

		private View(int handOpacity) {
			this.handOpacity = handOpacity;
		}
	}

	/** Which hands disappear. */
	public enum Hands {
		MAIN, OFF, BOTH;

		public boolean includes(boolean mainHand) {
			return this == BOTH || this == (mainHand ? MAIN : OFF);
		}
	}

	/** What the colors of the overlay tell. */
	public enum Colors {
		/** One color for missing rights and one for own regions. */
		RIGHTS,
		/** Each region has its own. */
		REGIONS
	}

	public boolean enabled = true;
	public Hands hands = Hands.OFF;
	public View firstPerson = new View(50);
	public View thirdPerson = new View();
	public int fadeMillis = 200;
	public boolean showNotice = true;
	/** Whether the message also says the name of the region. */
	public boolean showNames = false;

	public boolean overlay = false;
	/** Red, green and blue as one number. */
	public int overlayColor = 0xFF0000;
	/** Opacity of the tinted ground and of the border line in percent, separate for other and own regions. */
	public int overlayTint = 25;
	public int overlayLine = 100;
	/** The same for the grid around the whole region. */
	public int overlayGrid = 0;
	/** In blocks, 0 means as far as the world is loaded. */
	public int overlayRange = 64;
	/** Whether land without a region is marked as well where rights are missing. */
	public boolean overlayGlobal = false;
	public Colors overlayColors = Colors.RIGHTS;
	/** The settings for all regions together, used while each has its own color. */
	public boolean overlayRegions = true;
	public int regionsTint = 25;
	public int regionsLine = 100;
	public int regionsGrid = 0;
	/** Whether Xaero's Minimap shows the names of the regions as waypoints. */
	public boolean waypoints = false;
	/** Regions where you are owner or member. */
	public boolean overlayOwn = false;
	public int ownColor = 0x00FF00;
	public int ownTint = 25;
	public int ownLine = 100;
	public int ownGrid = 0;

	/** Whether Xaero's maps show the same regions as the overlay. */
	public boolean maps = true;
	public int mapTint = 25;
	public int mapLine = 100;

	public ServerList.Mode serverMode = ServerList.Mode.ALL;
	/** Addresses of servers, comma separated. */
	public String servers = "";

	public RegionTracker.Mode detection = RegionTracker.Mode.COMBINED;
	public Right right = Right.BUILD;
	public int secondsBetweenCommands = 30;
	public int blocksBetweenChecks = 32;
	public int minutesUntilRecheck = 120;
	public int denyMessageSeconds = 60;
	/** Other players look like the own one in third person. */
	public boolean otherPlayers = true;
	/** Hides the hands in adventure mode as well, no matter what the regions say. */
	public boolean hideInAdventure = true;
	/** Your permission groups, comma separated. The client cannot find them out by itself. */
	public String myGroups = "";
	/** Extra texts that count as deny message, separated by {@code |}. */
	public String denyMessages = "";

	/** The other profile: made to see which regions there are, once the overlay is switched on. */
	public static ModConfig info() {
		ModConfig config = new ModConfig();
		config.showNames = true;
		config.overlay = true;
		config.overlayOwn = true;
		config.overlayRange = 0;
		config.overlayColors = Colors.REGIONS;
		config.overlayRegions = false;
		config.regionsGrid = 50;
		config.waypoints = true;
		return config;
	}

	public static Path directory() {
		return FabricLoader.getInstance().getConfigDir().resolve(RightsHandClient.ID);
	}

	private static Path file() {
		return directory().resolve("config.json");
	}

	public static ModConfig load() {
		if (Files.exists(file())) {
			try {
				return parse(Files.readString(file()));
			} catch (IOException | JsonParseException e) {
				RightsHandClient.LOGGER.warn("Could not read {}, using the default settings", file(), e);
			}
		}
		return new ModConfig();
	}

	static ModConfig parse(String text) {
		JsonObject json = GSON.fromJson(text, JsonObject.class);
		if (json == null) return new ModConfig();
		// Until 1.5 both kinds of regions had the same opacity
		if (json.has("overlayTint") && !json.has("ownTint")) json.add("ownTint", json.get("overlayTint"));
		if (json.has("overlayLine") && !json.has("ownLine")) json.add("ownLine", json.get("overlayLine"));
		// The first versions with a color for each region had no settings of their own for that
		for (String name : List.of("Tint", "Line", "Grid")) {
			if (json.has("overlay" + name) && !json.has("regions" + name)) json.add("regions" + name, json.get("overlay" + name));
		}
		return GSON.fromJson(json, ModConfig.class).repaired();
	}

	/** Replaces values that a hand-edited file left out or got wrong. */
	private ModConfig repaired() {
		if (this.firstPerson == null) this.firstPerson = new View(50);
		if (this.thirdPerson == null) this.thirdPerson = new View();
		if (this.hands == null) this.hands = Hands.OFF;
		if (this.detection == null) this.detection = RegionTracker.Mode.COMBINED;
		if (this.right == null) this.right = Right.BUILD;
		if (this.myGroups == null) this.myGroups = "";
		if (this.denyMessages == null) this.denyMessages = "";
		for (View view : List.of(this.firstPerson, this.thirdPerson)) {
			view.handOpacity = Math.clamp(view.handOpacity, 0, 100);
			view.itemOpacity = Math.clamp(view.itemOpacity, 0, 100);
		}
		this.fadeMillis = Math.clamp(this.fadeMillis, 0, 1000);
		this.overlayColor &= 0xFFFFFF;
		this.overlayTint = Math.clamp(this.overlayTint, 0, 100);
		this.overlayLine = Math.clamp(this.overlayLine, 0, 100);
		this.overlayRange = Math.clamp(this.overlayRange, 0, 512);
		this.overlayGrid = Math.clamp(this.overlayGrid, 0, 100);
		if (this.overlayColors == null) this.overlayColors = Colors.RIGHTS;
		this.regionsTint = Math.clamp(this.regionsTint, 0, 100);
		this.regionsLine = Math.clamp(this.regionsLine, 0, 100);
		this.regionsGrid = Math.clamp(this.regionsGrid, 0, 100);
		this.ownColor &= 0xFFFFFF;
		this.ownTint = Math.clamp(this.ownTint, 0, 100);
		this.ownLine = Math.clamp(this.ownLine, 0, 100);
		this.ownGrid = Math.clamp(this.ownGrid, 0, 100);
		this.mapTint = Math.clamp(this.mapTint, 0, 100);
		this.mapLine = Math.clamp(this.mapLine, 0, 100);
		if (this.serverMode == null) this.serverMode = ServerList.Mode.ALL;
		if (this.servers == null) this.servers = "";
		this.secondsBetweenCommands = Math.clamp(this.secondsBetweenCommands, 1, 30);
		this.blocksBetweenChecks = Math.clamp(this.blocksBetweenChecks, 1, 32);
		this.minutesUntilRecheck = Math.clamp(this.minutesUntilRecheck, 1, 120);
		this.denyMessageSeconds = Math.clamp(this.denyMessageSeconds, 5, 300);
		return this;
	}

	public void save() {
		try {
			Files.createDirectories(directory());
			Files.writeString(file(), GSON.toJson(this));
		} catch (IOException e) {
			RightsHandClient.LOGGER.warn("Could not save {}", file(), e);
		}
	}

	/** The kinds of regions that are shown, see {@link RightsGrid}. */
	public int shownKinds() {
		if (this.overlayColors == Colors.REGIONS) return this.overlayRegions ? RightsGrid.OTHER | RightsGrid.OWN : 0;
		return (this.overlay ? RightsGrid.OTHER : 0) | (this.overlayOwn ? RightsGrid.OWN : 0);
	}

	/** The kinds of regions that are shown in their own color, 0 if colors tell about rights. */
	public int coloredKinds() {
		return this.overlayColors == Colors.REGIONS ? this.shownKinds() : 0;
	}

	/** Whether land without a region can be marked. It never has a color of its own. */
	public boolean showsGlobal() {
		return this.overlayGlobal && this.overlay && this.overlayColors == Colors.RIGHTS;
	}

	/** @return the opacity of the ground in percent, 0 if this kind is not shown. The same for the next two */
	public int tint(int kind) {
		return this.percent(kind, this.overlayTint, this.ownTint, this.regionsTint);
	}

	public int line(int kind) {
		return this.percent(kind, this.overlayLine, this.ownLine, this.regionsLine);
	}

	public int grid(int kind) {
		return this.percent(kind, this.overlayGrid, this.ownGrid, this.regionsGrid);
	}

	private int percent(int kind, int other, int own, int regions) {
		if ((this.shownKinds() & kind) == 0) return 0;
		return this.overlayColors == Colors.REGIONS ? regions : kind == RightsGrid.OWN ? own : other;
	}

	/** Whether anything is drawn on the ground. */
	public boolean showsGround() {
		return this.tint(RightsGrid.OTHER) + this.line(RightsGrid.OTHER) + this.tint(RightsGrid.OWN) + this.line(RightsGrid.OWN) > 0;
	}

	public boolean showsGrid() {
		return this.grid(RightsGrid.OTHER) + this.grid(RightsGrid.OWN) > 0;
	}

	public RegionTracker.Settings trackerSettings() {
		return new RegionTracker.Settings(this.detection, this.blocksBetweenChecks, this.secondsBetweenCommands * 1000L,
				this.minutesUntilRecheck * 60_000L, this.denyMessageSeconds * 1000L);
	}

	public List<String> groupList() {
		return split(this.myGroups, ",");
	}

	public List<String> denyMessageList() {
		return split(this.denyMessages, "\\|");
	}

	private static List<String> split(String text, String separator) {
		return new ArrayList<>(Arrays.stream(text.split(separator)).map(String::trim).filter(part -> !part.isEmpty()).toList());
	}
}
