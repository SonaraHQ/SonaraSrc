package com.github.vexify4103.sonara.deezer;

import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import com.sedmelluq.discord.lavaplayer.tools.io.PersistentHttpStream;
import org.apache.http.HttpResponse;

import javax.crypto.Cipher;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

public class DeezerPersistentHttpStream extends PersistentHttpStream {

	private final byte[] keyMaterial;

	public DeezerPersistentHttpStream(HttpInterface httpInterface, URI contentUrl, Long contentLength, byte[] keyMaterial) {
		super(httpInterface, contentUrl, contentLength);
		this.keyMaterial = keyMaterial;
	}

	@Override
	public InputStream createContentInputStream(HttpResponse response) throws IOException {
		return new DecryptingInputStream(response.getEntity().getContent(), this.keyMaterial, this.position);
	}

	private static class DecryptingInputStream extends InputStream {

		private static final int BLOCK_SIZE = 2048;
		private static final byte[] iv = new byte[]{0, 1, 2, 3, 4, 5, 6, 7};

		private final InputStream in;
		private final byte[] raw = new byte[BLOCK_SIZE], plain = new byte[BLOCK_SIZE];
		private byte[] chunk = raw;
		private final Cipher cipher;
		private long i;
		private int pos;
		private int limit;

		public DecryptingInputStream(InputStream in, byte[] keyMaterial, long position) throws IOException {
			this.in = in;

			try {
				cipher = Cipher.getInstance("Blowfish/CBC/NoPadding");
				cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyMaterial, "Blowfish"), new IvParameterSpec(iv));
			} catch (NoSuchAlgorithmException | NoSuchPaddingException | InvalidKeyException |
			         InvalidAlgorithmParameterException e) {
				throw new IOException(e);
			}

			i = Math.max(0, position / BLOCK_SIZE);
			var remainingBytesInChunk = ((i + 1) * BLOCK_SIZE) - position;
			if (remainingBytesInChunk < 2048) {
				in.skip(remainingBytesInChunk);
				i++;
			}
		}

		private boolean fill() throws IOException {
			int n = this.in.readNBytes(this.raw, 0, BLOCK_SIZE);
			if (n <= 0) {
				return false;
			}
			this.chunk = this.raw;
			if (this.i % 3 == 0 && n == BLOCK_SIZE) {
				try {
					this.cipher.doFinal(this.raw, 0, BLOCK_SIZE, this.plain, 0);
					this.chunk = this.plain;
				} catch (GeneralSecurityException e) {
					throw new RuntimeException(e);
				}
			}
			this.i++;
			this.pos = 0;
			this.limit = n;
			return true;
		}

		@Override
		public int read() throws IOException {
			if (this.pos == this.limit && !fill()) {
				return -1;
			}
			return this.chunk[this.pos++] & 0xFF;
		}

		/* InputStream.read(byte[], int, int) turns an IOException after the first byte into EOF, so PersistentHttpStream would never reconnect */
		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			if (len == 0) {
				return 0;
			}
			if (this.pos == this.limit && !fill()) {
				return -1;
			}
			int n = Math.min(len, this.limit - this.pos);
			System.arraycopy(this.chunk, this.pos, b, off, n);
			this.pos += n;
			return n;
		}

	}

}
