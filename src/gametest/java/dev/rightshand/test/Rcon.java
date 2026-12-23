package dev.rightshand.test;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Minimal remote console client to control the test server. */
final class Rcon implements AutoCloseable {
	private final Socket socket;

	Rcon(int port, String password) throws IOException {
		this.socket = new Socket("127.0.0.1", port);
		this.send(3, password);
	}

	String run(String command) {
		try {
			return this.send(2, command);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private String send(int type, String text) throws IOException {
		byte[] body = text.getBytes(StandardCharsets.UTF_8);
		ByteBuffer out = ByteBuffer.allocate(body.length + 14).order(ByteOrder.LITTLE_ENDIAN);
		out.putInt(body.length + 10).putInt(1).putInt(type).put(body).putShort((short) 0);
		this.socket.getOutputStream().write(out.array());
		DataInputStream in = new DataInputStream(this.socket.getInputStream());
		byte[] packet = in.readNBytes(Integer.reverseBytes(in.readInt()));
		if (type == 3 && ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN).getInt() == -1) throw new IOException("Wrong RCON password");
		return new String(packet, 8, packet.length - 10, StandardCharsets.UTF_8);
	}

	@Override
	public void close() throws IOException {
		this.socket.close();
	}
}
