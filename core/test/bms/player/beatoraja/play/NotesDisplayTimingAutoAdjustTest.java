package bms.player.beatoraja.play;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import bms.player.beatoraja.PlayConfig;
import bms.player.beatoraja.PlayerConfig;

/**
 * ノーツ表示タイミング自動調整の速度選択・微小ズレ補正および LN ガイド SE 設定のテスト。
 */
class NotesDisplayTimingAutoAdjustTest {

	@Test
	void accumulatesSmallDeviationsInFastStandardSlowModes() {
		// FAST (10ノーツ): +2ms (早い) の打鍵を 5 回で -1ms 補正
		AtomicInteger timing = new AtomicInteger(0);
		NotesDisplayTimingAutoAdjuster fast = new NotesDisplayTimingAutoAdjuster(
				PlayerConfig.AUTOADJUST_FAST, timing::get, timing::set);
		for (int i = 0; i < 4; i++) {
			fast.add(0, 2_000);
		}
		assertEquals(0, timing.get());
		fast.add(0, 2_000);
		assertEquals(-1, timing.get());

		// BAD (judge=3) と外れ値 (>150ms) は無視される
		for (int i = 0; i < 20; i++) {
			fast.add(3, 50_000);
			fast.add(0, 200_000);
		}
		assertEquals(-1, timing.get());

		// SLOW (100ノーツ): -5ms (遅い) を 20 回で +1ms 補正
		AtomicInteger slowTiming = new AtomicInteger(0);
		NotesDisplayTimingAutoAdjuster slow = new NotesDisplayTimingAutoAdjuster(
				PlayerConfig.AUTOADJUST_SLOW, slowTiming::get, slowTiming::set);
		for (int i = 0; i < 20; i++) {
			slow.add(1, -5_000);
		}
		assertEquals(1, slowTiming.get());
	}

	@Test
	void oncePerSongAdjustsByMedianOnFinishWithCapsAndMinimumSamples() {
		AtomicInteger timing = new AtomicInteger(0);
		NotesDisplayTimingAutoAdjuster song = new NotesDisplayTimingAutoAdjuster(
				PlayerConfig.AUTOADJUST_SONG, timing::get, timing::set);

		// 19打鍵では動かない
		for (int i = 0; i < 19; i++) {
			song.add(0, -4_000);
		}
		song.finish();
		assertEquals(0, timing.get());

		// 20打鍵（中央値 -4ms）で +4ms 補正
		for (int i = 0; i < 20; i++) {
			song.add(0, -4_000);
		}
		assertEquals(0, timing.get(), "曲の途中では動かない");
		song.finish();
		assertEquals(4, timing.get());

		// 上限クランプ (MAX_SONG_STEP = 10ms)
		for (int i = 0; i < 20; i++) {
			song.add(0, 50_000);
		}
		song.finish();
		assertEquals(-6, timing.get());
	}

	@Test
	void clampsTimingWithinPlayConfigBounds() {
		AtomicInteger timing = new AtomicInteger(PlayConfig.JUDGETIMING_MAX);
		NotesDisplayTimingAutoAdjuster fast = new NotesDisplayTimingAutoAdjuster(
				PlayerConfig.AUTOADJUST_FAST, timing::get, timing::set);
		for (int i = 0; i < 10; i++) {
			fast.add(0, -50_000);
		}
		assertEquals(PlayConfig.JUDGETIMING_MAX, timing.get());
	}

	@Test
	void playerConfigModeAndGuideSeGettersWork() {
		PlayerConfig config = new PlayerConfig();
		assertFalse(config.isGuideSEAtLNStart());
		config.setGuideSEAtLNStart(true);
		assertTrue(config.isGuideSEAtLNStart());

		assertEquals(0, config.getNotesDisplayTimingAutoAdjustMode());
		config.setNotesDisplayTimingAutoAdjustMode(4);
		assertTrue(config.isNotesDisplayTimingAutoAdjust());
		assertEquals(PlayerConfig.AUTOADJUST_SONG, config.getNotesDisplayTimingAutoAdjustSpeed());
		assertEquals(4, config.getNotesDisplayTimingAutoAdjustMode());

		config.setNotesDisplayTimingAutoAdjustMode(0);
		assertFalse(config.isNotesDisplayTimingAutoAdjust());
		assertEquals(PlayerConfig.AUTOADJUST_SONG, config.getNotesDisplayTimingAutoAdjustSpeed());
	}
}
