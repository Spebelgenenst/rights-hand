package dev.rightshand.region;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class SeenRegionsTest {
	private static final String ID = "00000000-0000-0001-0000-000000000002";
	private static final PlayerIdentity ME = PlayerIdentity.of("Tester", ID, List.of());
	private static final int RADIUS = 100;

	private final SeenRegions seen = new SeenRegions();
	private final ServerRegions regions = new ServerRegions();

	/** @param owner 0 for nobody, 1 for others, 2 for the player */
	private record Plot(int number, int owner, int priority, int x, int[] parents) { }

	private void start() throws IOException {
		this.regions.accept(new byte[] {0}, ServerRegions.NUMBERS, ID, 0);
		this.regions.remember(this.seen);
	}

	/** A part of all regions of the world. */
	private void all(boolean last, Plot... plots) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeByte(3);
		out.writeBoolean(last);
		write(out, plots);
		this.regions.accept(bytes.toByteArray(), ServerRegions.NUMBERS, ID, 0);
	}

	private void update(int x, int[] removed, Plot... plots) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeByte(1);
		out.writeBoolean(true);
		out.writeBoolean(false);
		for (int number : new int[] {x, 0, RADIUS, removed.length}) out.writeInt(number);
		for (int number : removed) out.writeInt(number);
		write(out, plots);
		this.regions.accept(bytes.toByteArray(), ServerRegions.NUMBERS, ID, 0);
	}

	private static void write(DataOutputStream out, Plot... plots) throws IOException {
		out.writeInt(plots.length);
		for (Plot plot : plots) {
			out.writeInt(plot.number);
			out.writeByte(0);
			out.writeInt(plot.priority);
			out.writeByte(plot.owner);
			out.writeByte(0);
			out.write(new byte[5]);
			out.writeInt(plot.parents.length);
			for (int parent : plot.parents) out.writeInt(parent);
			for (int bound : new int[] {plot.x, -64, 0, plot.x + 9, 319, 9}) out.writeInt(bound);
		}
	}

	private TopView view() {
		return TopView.of(this.regions.everSeen(), false, ME, Right.BUILD);
	}

	private int at(int x) {
		short[] chunk = this.view().chunk(x >> 4, 0);
		return chunk == null ? 0 : chunk[5 << 4 | x & 15] & 3;
	}

	private static final int[] NONE = {};

	@Test
	void staysOnTheMapWhenOutOfSight() throws IOException {
		this.start();
		this.update(0, NONE, new Plot(1, 1, 0, 0, NONE), new Plot(2, 2, 0, 50, NONE));
		long look = this.view().look(0, 0, 512);
		this.update(1000, new int[] {1, 2}, new Plot(3, 1, 0, 1000, NONE));
		assertEquals(TopView.DENIED, this.at(5));
		assertEquals(TopView.OWN, this.at(55));
		assertEquals(TopView.DENIED, this.at(1005));
		// Nothing to draw again
		assertEquals(look, this.view().look(0, 0, 512));
	}

	@Test
	void forgetsWhatIsGone() throws IOException {
		this.start();
		this.update(0, NONE, new Plot(1, 1, 0, 0, NONE), new Plot(2, 1, 0, 50, NONE));
		// Deleted in front of the player
		this.update(0, new int[] {1});
		assertEquals(0, this.at(5));
		// Deleted while the player was away
		this.update(1000, new int[] {2});
		assertEquals(TopView.DENIED, this.at(55));
		this.update(0, NONE);
		assertEquals(0, this.at(55));
	}

	@Test
	void anotherVisitWithOtherNumbers() throws IOException {
		this.start();
		this.update(0, NONE, new Plot(1, 1, 0, 0, NONE), new Plot(2, 2, 0, 50, NONE));
		TreeSet<String> names = new TreeSet<>(this.regions.everSeen().stream().map(region -> region.region().id()).toList());
		this.regions.reset();
		assertEquals(2, this.seen.all().size());
		this.start();
		this.update(0, NONE, new Plot(7, 2, 0, 50, NONE), new Plot(4, 1, 0, 0, NONE));
		assertEquals(names, new TreeSet<>(this.regions.everSeen().stream().map(region -> region.region().id()).toList()));
		assertEquals(2, this.regions.everSeen().size());
	}

	@Test
	void keepsWhatAPlotInherits() throws IOException {
		// The plot has no owner itself, its parent far away does
		this.start();
		this.update(0, NONE, new Plot(1, 2, 0, 5000, NONE), new Plot(2, 0, 1, 0, new int[] {1}));
		assertEquals(TopView.OWN, this.at(5));
		this.update(1000, new int[] {1, 2});
		assertEquals(TopView.OWN, this.at(5));
		// Now the parent belongs to somebody else, but nobody told about the plot yet
		this.update(5000, NONE, new Plot(1, 1, 0, 5000, NONE));
		assertEquals(TopView.DENIED, this.at(5005));
		assertEquals(TopView.OWN, this.at(5));
	}

	@Test
	void allRegionsAtOnce() throws IOException {
		this.start();
		this.update(0, NONE, new Plot(1, 1, 0, 0, NONE), new Plot(2, 1, 0, 50, NONE));
		this.update(1000, new int[] {1, 2});
		// Nobody asked
		this.all(true, new Plot(3, 1, 0, 9000, NONE));
		assertEquals(0, this.at(9005));

		assertArrayEquals(new byte[] {0}, this.regions.startPull(0));
		this.all(false, new Plot(3, 0, 1, 9000, new int[] {4}), new Plot(1, 1, 0, 0, NONE));
		assertEquals(ServerRegions.Pull.RUNNING, this.regions.pull(100));
		assertEquals(0, this.at(9005));
		// The parent comes later, and the second plot does not exist anymore
		this.all(true, new Plot(4, 2, 0, 20_000, NONE));
		assertEquals(ServerRegions.Pull.DONE, this.regions.pull(100));
		assertEquals(ServerRegions.Pull.NONE, this.regions.pull(100));
		assertEquals(TopView.OWN, this.at(9005));
		assertEquals(TopView.OWN, this.at(20_005));
		assertEquals(TopView.DENIED, this.at(5));
		assertEquals(0, this.at(55));
	}

	@Test
	void pullsThatDoNotWork() throws IOException {
		this.start();
		this.regions.startPull(0);
		this.regions.accept(new byte[] {4}, ServerRegions.NUMBERS, ID, 0);
		assertEquals(ServerRegions.Pull.REFUSED, this.regions.pull(0));
		this.regions.startPull(0);
		assertEquals(ServerRegions.Pull.FAILED, this.regions.pull(60_000));
		this.regions.startPull(0);
		this.start();
		assertEquals(ServerRegions.Pull.FAILED, this.regions.pull(0));
	}

	@Test
	void childrenStillReplaceTheirParents() throws IOException {
		this.start();
		this.update(0, NONE, new Plot(1, 1, 0, 0, NONE), new Plot(2, 2, 0, 0, new int[] {1}));
		int before = this.at(5);
		assertEquals(TopView.OWN, before);
		this.update(1000, new int[] {1, 2});
		assertEquals(before, this.at(5));
		assertTrue(this.seen.all().stream().allMatch(region -> region.region().id().startsWith("#~")));
	}
}
