package dev.rightshand.region;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the optional server plugin tells. It knows everything the mod otherwise has to ask for or guess, and sends every
 * change by itself. Regions only have numbers, and of the owners and members only this player is mentioned.
 *
 * <p>The format belongs to {@link #CHANNEL} and is written by the class {@code Messages} of the plugin. A different
 * format needs a channel with a new number.
 */
public final class ServerRegions {
	/** The part after "rightshand:". */
	public static final String CHANNEL = "v1";

	/** Another world: everything from before is worthless. */
	private static final int START = 0;
	private static final int UPDATE = 1;
	/** The plugin was turned off. */
	private static final int END = 2;

	private static final int GLOBAL = 0;
	private static final String[] FLAGS = {"build", "block-break", "block-place", "interact", "passthrough"};
	private static final Region.Group[] GROUPS = Region.Group.values();
	private static final Region.Type[] TYPES = Region.Type.values();
	/** Stands for all owners and members that are not this player. */
	private static final Domain OTHERS = new Domain(Set.of("?"), Set.of());

	private RegionMap map = new RegionMap();
	private boolean active;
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
		this.clear();
	}

	private void clear() {
		this.map = new RegionMap();
		this.changed.clear();
		this.removed.clear();
		this.radius = -1;
	}

	/**
	 * @param player the UUID of the player
	 * @return whether this starts another world
	 */
	public boolean accept(byte[] message, String player) throws IOException {
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(message));
		int type = in.readUnsignedByte();
		switch (type) {
			case START -> {
				this.clear();
				this.active = true;
			}
			case UPDATE -> {
				if (this.active) this.update(in, player);
			}
			case END -> this.reset();
			default -> throw new IOException("Unknown message " + type);
		}
		return type == START;
	}

	private void update(DataInputStream in, String player) throws IOException {
		boolean last = in.readBoolean();
		boolean bypass = in.readBoolean();
		int x = in.readInt();
		int z = in.readInt();
		int radius = in.readInt();
		for (int i = count(in, 4); i > 0; i--) this.removed.add(id(in.readInt()));
		for (int i = count(in, 1); i > 0; i--) this.changed.add(region(in, new Domain(Set.of(player), Set.of())));
		if (!last) return;

		this.map.update(this.changed, this.removed, bypass);
		this.changed.clear();
		this.removed.clear();
		this.centerX = x;
		this.centerZ = z;
		this.radius = radius;
	}

	private static RegionMap.ExactRegion region(DataInputStream in, Domain me) throws IOException {
		int number = in.readInt();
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
		for (int i = count(in, 4); i > 0; i--) parents.add(id(in.readInt()));

		int[] bounds = new int[6];
		if (type != Region.Type.GLOBAL) for (int i = 0; i < 6; i++) bounds[i] = in.readInt();
		int[] corners = null;
		if (type == Region.Type.POLYGON) {
			corners = new int[count(in, 8) * 2];
			for (int i = 0; i < corners.length; i++) corners[i] = in.readInt();
		}
		return new RegionMap.ExactRegion(new Region(id(number), type, priority, parents, flags, owners, members,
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

	private static String id(int number) {
		return number == GLOBAL ? Region.GLOBAL_ID : "#" + number;
	}

	/** Whether the server has the plugin. */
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
