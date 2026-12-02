package com.github.vexify4103.sonara.deezer;

import com.sedmelluq.discord.lavaplayer.tools.io.HttpClientTools;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterfaceManager;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DeezerPersistentHttpStreamTest {

	@Test
	void reconnectsWhenTheServerDropsTheConnection() throws Exception {
		byte[] key = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
		byte[] plain = new byte[100_000];
		new Random(1).nextBytes(plain);
		byte[] body = plain.clone();
		Cipher cipher = Cipher.getInstance("Blowfish/CBC/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "Blowfish"), new IvParameterSpec(new byte[]{0, 1, 2, 3, 4, 5, 6, 7}));
		for (int i = 0; (i + 1) * 2048 <= body.length; i += 3) {
			cipher.doFinal(plain, i * 2048, 2048, body, i * 2048);
		}

		AtomicInteger connections = new AtomicInteger();
		try (ServerSocket server = new ServerSocket(0); HttpInterfaceManager manager = HttpClientTools.createDefaultThreadLocalManager()) {
			Thread thread = new Thread(() -> serve(server, body, connections));
			thread.setDaemon(true);
			thread.start();

			byte[] read = new byte[plain.length];
			try (var stream = new DeezerPersistentHttpStream(manager.getInterface(), URI.create("http://127.0.0.1:" + server.getLocalPort()), (long) body.length, key)) {
				DataInputStream in = new DataInputStream(stream);
				for (int off = 0; off < read.length; off += 417) {
					in.readFully(read, off, Math.min(417, read.length - off));
				}
			}

			assertArrayEquals(plain, read);
			assertEquals(2, connections.get());
		}
	}

	private static void serve(ServerSocket server, byte[] body, AtomicInteger connections) {
		try {
			while (true) {
				try (Socket socket = server.accept()) {
					long from = 0;
					BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
					for (String line; (line = reader.readLine()) != null && !line.isEmpty(); ) {
						if (line.toLowerCase().startsWith("range: bytes=")) {
							from = Long.parseLong(line.substring(13, line.indexOf('-')));
						}
					}
					/* the first response stops halfway, like a CDN closing an idle connection while the player is paused */
					int end = connections.incrementAndGet() == 1 ? body.length / 2 + 1000 : body.length;
					OutputStream out = socket.getOutputStream();
					out.write(((from > 0 ? "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + from + "-" + (body.length - 1) + "/" + body.length : "HTTP/1.1 200 OK")
						+ "\r\nContent-Length: " + (body.length - from) + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
					out.write(body, (int) from, (int) (end - from));
				}
			}
		} catch (Exception ignored) {
		}
	}

}