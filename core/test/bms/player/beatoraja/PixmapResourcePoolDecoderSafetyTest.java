package bms.player.beatoraja;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;

import org.junit.jupiter.api.Test;

/**
 * PixmapResourcePool のネイティブデコーダ安全性判定（JPEG/壊れたPNGの回避）のテスト。
 */
class PixmapResourcePoolDecoderSafetyTest {

	@Test
	void rejectsJpegWithStandardAndPaddedSoi() {
		assertFalse(PixmapResourcePool.isSafeForNativeDecoder(new byte[] { (byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0 }));
		assertFalse(PixmapResourcePool.isSafeForNativeDecoder(new byte[] { (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xd8, 0x00 }));
	}

	@Test
	void acceptsIntactPngAndRejectsDamagedPng() {
		byte[] validPng = buildMinimalPng();
		assertTrue(PixmapResourcePool.isSafeForNativeDecoder(validPng));

		// CRC を 1 バイト改変した PNG は拒否される
		byte[] badCrc = validPng.clone();
		badCrc[badCrc.length - 1] ^= 0x01;
		assertFalse(PixmapResourcePool.isSafeForNativeDecoder(badCrc));

		// IEND の手前で切断された PNG は拒否される
		byte[] truncated = new byte[validPng.length - 12];
		System.arraycopy(validPng, 0, truncated, 0, truncated.length);
		assertFalse(PixmapResourcePool.isSafeForNativeDecoder(truncated));
	}

	@Test
	void acceptsNonJpegNonPngFormats() {
		assertTrue(PixmapResourcePool.isSafeForNativeDecoder(new byte[] { 'B', 'M', 0, 0, 0, 0 }));
	}

	private static byte[] buildMinimalPng() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(new byte[] { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n' });
		writeChunk(out, "IHDR", new byte[13]);
		writeChunk(out, "IEND", new byte[0]);
		return out.toByteArray();
	}

	private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
		ByteBuffer header = ByteBuffer.allocate(8);
		header.putInt(data.length);
		header.put(type.getBytes());
		out.writeBytes(header.array());
		out.writeBytes(data);
		CRC32 crc = new CRC32();
		crc.update(type.getBytes());
		crc.update(data);
		ByteBuffer crcBuf = ByteBuffer.allocate(4);
		crcBuf.putInt((int) crc.getValue());
		out.writeBytes(crcBuf.array());
	}
}
