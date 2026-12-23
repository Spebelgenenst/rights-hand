package dev.rightshand.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.rightshand.RightsHandClient;
import dev.rightshand.region.RegionTracker;
import dev.rightshand.region.Right;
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
		public int itemOpacity = 0;
	}

	/** Which hands disappear. */
	public enum Hands {
		MAIN, OFF, BOTH;

		public boolean includes(boolean mainHand) {
			return this == BOTH || this == (mainHand ? MAIN : OFF);
		}
	}

	public boolean enabled = true;
	public Hands hands = Hands.MAIN;
	public View firstPerson = new View();
	public View thirdPerson = new View();
	public int fadeMillis = 200;
	public boolean showNotice = false;

	public boolean overlay = true;
	/** Red, green and blue as one number. */
	public int overlayColor = 0xFF0000;
	/** Opacity of the tinted ground and of the border line in percent. */
	public int overlayTint = 25;
	public int overlayLine = 100;
	/** In blocks, 0 means as far as the world is loaded. */
	public int overlayRange = 0;
	public boolean overlayInAdventure = true;
	/** Regions where you are owner or member. */
	public boolean overlayOwn = true;
	public int ownColor = 0x30E050;

	public RegionTracker.Mode detection = RegionTracker.Mode.COMBINED;
	public Right right = Right.BUILD;
	public int secondsBetweenCommands = 2;
	public int blocksBetweenChecks = 4;
	public int minutesUntilRecheck = 10;
	public int denyMessageSeconds = 30;
	/** Hides the hands in adventure mode as well, no matter what the regions say. */
	public boolean hideInAdventure = true;
	/** Your permission groups, comma separated. The client cannot find them out by itself. */
	public String myGroups = "";
	/** Extra texts that count as deny message, separated by {@code |}. */
	public String denyMessages = "";

	public static Path directory() {
		return FabricLoader.getInstance().getConfigDir().resolve(RightsHandClient.ID);
	}

	private static Path file() {
		return directory().resolve("config.json");
	}

	public static ModConfig load() {
		if (Files.exists(file())) {
			try {
				ModConfig config = GSON.fromJson(Files.readString(file()), ModConfig.class);
				if (config != null) return config.repaired();
			} catch (IOException | JsonParseException e) {
				RightsHandClient.LOGGER.warn("Could not read {}, using the default settings", file(), e);
			}
		}
		return new ModConfig();
	}

	/** Replaces values that a hand-edited file left out or got wrong. */
	private ModConfig repaired() {
		if (this.firstPerson == null) this.firstPerson = new View();
		if (this.thirdPerson == null) this.thirdPerson = new View();
		if (this.hands == null) this.hands = Hands.MAIN;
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
		this.ownColor &= 0xFFFFFF;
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
