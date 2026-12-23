package dev.rightshand.region;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the optional server plugin tells. It knows everything the mod otherwise has to ask for or guess, and sends every
 * change by itself. Of the owners and members only this player is mentioned.
 *
 * <p>The formats belong to the channels and are written by the class {@code Messages} of the plugin. A different format
 * needs a channel with a new number. The old one has numbers instead of the names of regions.
 */
public final class ServerRegions {
	/** The part after "rightshand:". */
	public static final String OLD_CHANNEL = "v1";
	public static final String CHANNEL = "v2";

	/** Another world: everything from before is worthless. */
	private static final int START = 0;
	private static final int UPDATE = 1;
	/** The plugin was turned off. */
	private static final int END = 2;
	/** A part of all regions of the world, after the player asked for them. */
	private static final int ALL = 3;
	private static final int REFUSED = 4;
	/** The server does not want the mod to do anything in this world. */
	private static final int OFF = 5;

	private static final int GLOBAL = 0;
	private static final String[] FLAGS = {"build", "block-break", "block-place", "interact", "passthrough"};
	private static final Region.Group[] GROUPS = Region.Group.values();
	private static final Region.Type[] TYPES = Region.Type.values();
	/** Stands for all owners and members that are not this player. */
	private static final Domain OTHERS = new Domain(Set.of("?"), Set.of());

	public enum Pull {
		NONE, RUNNING, DONE, REFUSED, FAILED
	}

	/** How long the plugin may be silent while it sends all regions, in ms. */
	private static final long PULL_TIMEOUT = 10_000;

	private Pull pull = Pull.NONE;
	private long pullNews;
	private final Map<String, RegionMap.ExactRegion> pulled = new LinkedHashMap<>();

	private RegionMap map = new RegionMap();
	/** The same regions with their exact corners, by the id the plugin uses now. */
	private final Map<String, RegionMap.ExactRegion> live = new LinkedHashMap<>();
	/** Where regions go when the plugin stops talking about them, or null. */
	private SeenRegions seen;
	private int seenVersion;
	private boolean active;
	private boolean off;
	/** Parts of an update that is not complete yet. */
	private final List<RegionMap.ExactRegion> changed = new ArrayList<>();
	private final List<String> removed = new ArrayList<>();
	private int centerX;
	private int centerZ;
	/** How far around the center every region is known, or -1. */
	private int radius;

	public ServerRegions() {
		this.reset();
	}

	/** Another server, or the plugin is gone. */
	public void reset() {
		this.active = false;
		this.off = false;
		this.clear();
	}

	/** @return what to send to the plugin so that it sends all regions of the world */
	public byte[] startPull(long now) {
		this.pull = Pull.RUNNING;
		this.pullNews = now;
		this.pulled.clear();
		return new byte[] {0};
	}

	/** Every outcome is only returned once. */
	public Pull pull(long now) {
		if (this.pull == Pull.RUNNING && now - this.pullNews > PULL_TIMEOUT) this.pull = Pull.FAILED;
		Pull pull = this.pull;
		if (pull != Pull.RUNNING) {
			this.pull = Pull.NONE;
			this.pulled.clear();
		}
		return pull;
	}

	private void pulled(Input in, String player, long now) throws IOException {
		boolean last = in.readBoolean();
		this.pullNews = now;
		for (int i = count(in, 1); i > 0; i--) {
			RegionMap.ExactRegion region = region(in, new Domain(Set.of(player), Set.of()));
			this.pulled.put(region.region().id(), region);
		}
		if (!last) return;
		if (this.seen != null) this.seen.replace(SeenRegions.stable(this.pulled.values(), this.pulled));
		this.seenVersion++;
		this.pull = Pull.DONE;
	}

	private void clear() {
		if (this.pull == Pull.RUNNING) this.pull = Pull.FAILED;
		if (this.seen != null) this.seen.add(SeenRegions.stable(this.live.values(), this.live));
		this.seen = null;
		this.live.clear();
		this.seenVersion++;
		this.map = new RegionMap();
		this.changed.clear();
		this.removed.clear();
		this.radius = -1;
	}

	/**
	 * @param names  whether regions have names, which depends on the channel
	 * @param player the UUID of the player
	 * @return whether this starts another world
	 */
	public boolean accept(byte[] message, boolean names, String player, long now) throws IOException {
		Input in = new Input(message, names);
		int type = in.readUnsignedByte();
		switch (type) {
			case START -> {
				this.clear();
				this.active = true;
				this.off = false;
			}
			case UPDATE -> {
				if (this.active) this.update(in, player);
			}
			case END -> this.reset();
			case OFF -> {
				this.reset();
				this.off = true;
			}
			case ALL -> {
				if (this.pull == Pull.RUNNING) this.pulled(in, player, now);
			}
			case REFUSED -> {
				if (this.pull == Pull.RUNNING) this.pull = Pull.REFUSED;
			}
			default -> throw new IOException("Unknown message " + type);
		}
		return type == START;
	}

	private void update(Input in, String player) throws IOException {
		boolean last = in.readBoolean();
		boolean bypass = in.readBoolean();
		int x = in.readInt();
		int z = in.readInt();
		int radius = in.readInt();
		for (int i = count(in, in.names ? 2 : 4); i > 0; i--) this.removed.add(in.readId());
		for (int i = count(in, 1); i > 0; i--) this.changed.add(region(in, new Domain(Set.of(player), Set.of())));
		if (!last) return;

		List<RegionMap.ExactRegion> gone = this.removed.stream().filter(this.live::containsKey).map(this.live::get).toList();
		List<RegionMap.ExactRegion> outOfSight = SeenRegions.stable(gone.stream().filter(region -> !SeenRegions.touches(region.region(), x, z, radius)).toList(), this.live);
		if (this.seen != null) {
			this.seen.forgetAround(x, z, radius);
			this.seen.add(outOfSight);
		}
		this.live.keySet().removeAll(this.removed);
		for (RegionMap.ExactRegion region : this.changed) this.live.put(region.region().id(), region);
		this.seenVersion++;

		this.map.update(this.changed, this.removed, bypass);
		this.changed.clear();
		this.removed.clear();
		this.centerX = x;
		this.centerZ = z;
		this.radius = radius;
	}

	private static final class Input extends DataInputStream {
		private final boolean names;

		private Input(byte[] message, boolean names) {
			super(new ByteArrayInputStream(message));
			this.names = names;
		}

		private String readId() throws IOException {
			if (this.names) return this.readUTF();
			int number = this.readInt();
			return number == GLOBAL ? Region.GLOBAL_ID : Region.NAMELESS + number;
		}
	}

	private static RegionMap.ExactRegion region(Input in, Domain me) throws IOException {
		String id = in.readId();
		Region.Type type = entry(TYPES, in.readUnsignedByte());
		int priority = in.readInt();
		Domain owners = domain(in.readUnsignedByte(), me);
		Domain members = domain(in.readUnsignedByte(), me);

		Map<String, Region.StateFlag> flags = new HashMap<>();
		for (String name : FLAGS) {
			// 0 is not set, then deny and allow for every group
			int value = in.readUnsignedByte();
			if (value > 0) flags.put(name, new Region.StateFlag((value & 1) == 0, entry(GROUPS, (value - 1) / 2)));
		}
		List<String> parents = new ArrayList<>();
		for (int i = count(in, in.names ? 2 : 4); i > 0; i--) parents.add(in.readId());

		int[] bounds = new int[6];
		if (type != Region.Type.GLOBAL) for (int i = 0; i < 6; i++) bounds[i] = in.readInt();
		int[] corners = null;
		if (type == Region.Type.POLYGON) {
			corners = new int[count(in, 8) * 2];
			for (int i = 0; i < corners.length; i++) corners[i] = in.readInt();
		}
		return new RegionMap.ExactRegion(new Region(id, type, priority, parents, flags, owners, members,
				bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]), corners);
	}

	/** @param value 0 for nobody, 1 for others, 2 if the player is one of them */
	private static Domain domain(int value, Domain me) {
		return value == 0 ? Domain.EMPTY : value == 1 ? OTHERS : me;
	}

	/** Reads how many entries follow, and does not believe more than fit into the rest of the message. */
	private static int count(DataInputStream in, int size) throws IOException {
		int count = in.readInt();
		if (count < 0 || count > in.available() / size) throw new IOException("Impossible number of entries: " + count);
		return count;
	}

	private static <T> T entry(T[] values, int index) throws IOException {
		if (index >= values.length) throw new IOException("Unknown value " + index);
		return values[index];
	}

	/** @param seen where the regions of this world are remembered, to be set after each start of another world */
	public void remember(SeenRegions seen) {
		this.seen = seen;
		this.seenVersion++;
	}

	/** What the plugin told before about places further away, and then what it tells now. The later one of the same region counts. */
	public Collection<RegionMap.ExactRegion> everSeen() {
		List<RegionMap.ExactRegion> all = new ArrayList<>(this.seen == null ? List.of() : this.seen.all());
		all.addAll(SeenRegions.stable(this.live.values(), this.live));
		return all;
	}

	/** Changes whenever {@link #everSeen} may have changed. */
	public int seenVersion() {
		return this.seenVersion;
	}

	/** Whether the plugin told about the surroundings yet. */
	public boolean isReady() {
		return this.active && this.radius >= 0;
	}

	public boolean bypass() {
		return this.map.bypass();
	}

	/** Whether the plugin does not want the mod to do anything here. */
	public boolean isOff() {
		return this.off;
	}

	/** Whether the server has the plugin and it tells about regions. */
	public boolean isActive() {
		return this.active;
	}

	/** Whether everything about this place is known. */
	public boolean covers(int x, int z) {
		return this.active && Math.abs((long) x - this.centerX) <= this.radius && Math.abs((long) z - this.centerZ) <= this.radius;
	}

	public Rights rights(int x, int y, int z, PlayerIdentity player, Right right) {
		return this.map.rights(this.map.known(x, y, z), player, right);
	}

	public RegionMap map() {
		return this.map;
	}
}
