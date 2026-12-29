package bms.player.beatoraja.audio;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.badlogic.gdx.utils.GdxNativesLoader;

/**
 * PCM.PCMLoader の WAV 拡張形式 (FORMAT_EXTENSIBLE)・32bit整数変換・奇数サイズチャンク対応のテスト。
 */
class PcmWavVariantsTest {

	@BeforeAll
	static void loadNatives() {
		GdxNativesLoader.load();
	}

	@Test
	void loadsExtensible32BitIntPcmAndNormalizesToFloat() throws Exception {
		// 32bit 整数サンプル: Integer.MIN_VALUE (-1.0f), 0 (0.0f), 1073741824 (0.5f)
		ByteBuffer samples = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
		samples.putInt(Integer.MIN_VALUE);
		samples.putInt(0);
		samples.putInt(1 << 30);

		byte[] wav = buildExtensibleWav(1, 44100, 32, 1, samples.array(), false, false);
		PCM.PCMLoader loader = new PCM.PCMLoader(null);
		loader.loadPCM(new ByteArrayInputStream(wav), "ext32.wav");

		assertNotNull(loader.pcm);
		assertEquals(1, loader.channels);
		assertEquals(44100, loader.sampleRate);
		assertEquals(32, loader.bitsPerSample);
		assertEquals(-1.0f, loader.pcm.getFloat(0), 1e-6f);
		assertEquals(0.0f, loader.pcm.getFloat(4), 1e-6f);
		assertEquals(0.5f, loader.pcm.getFloat(8), 1e-6f);
	}

	@Test
	void handlesOddSizedChunksWithAndWithoutPaddingByte() throws Exception {
		ByteBuffer samples = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
		samples.putShort((short) 1234);
		samples.putShort((short) -5678);

		for (boolean padded : new boolean[] { true, false }) {
			byte[] wav = buildExtensibleWav(1, 48000, 16, 1, samples.array(), true, padded);
			PCM.PCMLoader loader = new PCM.PCMLoader(null);
			loader.loadPCM(new ByteArrayInputStream(wav), "odd_" + padded + ".wav");

			assertNotNull(loader.pcm, "padded=" + padded);
			assertEquals(16, loader.bitsPerSample);
			assertEquals(48000, loader.sampleRate);
			assertEquals(1234, loader.pcm.getShort(0));
			assertEquals(-5678, loader.pcm.getShort(2));
		}
	}

	private static byte[] buildExtensibleWav(int channels, int sampleRate, int bitsPerSample, int subFormat,
			byte[] data, boolean includeOddJunkChunk, boolean padOddChunk) {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		// fmt チャンク (40 bytes: WAVE_FORMAT_EXTENSIBLE)
		ByteBuffer fmt = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
		fmt.put((byte) 'f').put((byte) 'm').put((byte) 't').put((byte) ' ');
		fmt.putInt(40);
		fmt.putShort((short) 0xFFFE);
		fmt.putShort((short) channels);
		fmt.putInt(sampleRate);
		int blockAlign = channels * (bitsPerSample / 8);
		fmt.putInt(sampleRate * blockAlign);
		fmt.putShort((short) blockAlign);
		fmt.putShort((short) bitsPerSample);
		fmt.putShort((short) 22); // cbSize
		fmt.putShort((short) bitsPerSample); // wValidBitsPerSample
		fmt.putInt(0); // dwChannelMask
		fmt.putShort((short) subFormat); // SubFormat GUID 先頭 2 バイト
		fmt.put(new byte[14]); // 残りの GUID
		body.writeBytes(fmt.array());

		if (includeOddJunkChunk) {
			ByteBuffer junk = ByteBuffer.allocate(8 + 3 + (padOddChunk ? 1 : 0)).order(ByteOrder.LITTLE_ENDIAN);
			junk.put((byte) 'J').put((byte) 'U').put((byte) 'N').put((byte) 'K');
			junk.putInt(3);
			junk.put(new byte[] { 1, 2, 3 });
			if (padOddChunk) {
				junk.put((byte) 0);
			}
			body.writeBytes(junk.array());
		}

		ByteBuffer dataHeader = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
		dataHeader.put((byte) 'd').put((byte) 'a').put((byte) 't').put((byte) 'a');
		dataHeader.putInt(data.length);
		body.writeBytes(dataHeader.array());
		body.writeBytes(data);

		byte[] bodyBytes = body.toByteArray();
		ByteBuffer riff = ByteBuffer.allocate(12 + bodyBytes.length).order(ByteOrder.LITTLE_ENDIAN);
		riff.put((byte) 'R').put((byte) 'I').put((byte) 'F').put((byte) 'F');
		riff.putInt(4 + bodyBytes.length);
		riff.put((byte) 'W').put((byte) 'A').put((byte) 'V').put((byte) 'E');
		riff.put(bodyBytes);
		return riff.array();
	}
}
