package bms.player.beatoraja.preview;

import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.property.EventFactory;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * スキンプレビュー（デモ画面・再生制御・シナリオ切替・サンドボックス隔離）の単体テスト。
 */
class SkinPreviewDemoTest {

	@Test
	void previewClockPauseResumeAndSkip() {
		AtomicLong source = new AtomicLong(1_000_000_000L);
		PreviewClock clock = new PreviewClock(source::get);
		long t0 = clock.now();

		source.addAndGet(500_000_000L);
		assertEquals(500_000_000L, clock.now() - t0);

		clock.setPaused(true);
		assertTrue(clock.isPaused());
		long pausedAt = clock.now();
		source.addAndGet(2_000_000_000L);
		assertEquals(pausedAt, clock.now(), "一時停止中は時計が進まないこと");

		clock.skip(1_500_000_000L);
		assertEquals(pausedAt + 1_500_000_000L, clock.now(), "skip によりシーク分だけ進むこと");

		clock.setPaused(false);
		assertFalse(clock.isPaused());
		source.addAndGet(250_000_000L);
		assertEquals(pausedAt + 1_750_000_000L, clock.now(), "再開後は通常の経過分だけ進むこと");
	}

	@Test
	void previewGuardAndSandboxIsolateSideEffectsAndVirtualFiles() {
		PreviewSandbox sandbox = new PreviewSandbox();
		assertFalse(PreviewGuard.isActive());
		assertFalse(PreviewGuard.blocks("state change"));

		Path virtualPath = Path.of("skin/demo/state.txt");
		byte[] payload = "preview-data".getBytes(StandardCharsets.UTF_8);

		PreviewGuard.run(sandbox, () -> {
			assertTrue(PreviewGuard.isActive());
			assertSame(sandbox, PreviewGuard.current());
			assertTrue(PreviewGuard.blocks("state change"));
			sandbox.writeFile(virtualPath, payload);
			assertArrayEquals(payload, sandbox.readFile(virtualPath));
		});

		assertFalse(PreviewGuard.isActive());
		assertNull(PreviewGuard.current());
		assertFalse(PreviewGuard.blocks("state change"));
		assertEquals(1, sandbox.blockedCount("state change"), "遮断された副作用の回数が記録されていること");
		assertEquals(1, sandbox.blockedCount(null));
	}

	@Test
	void demoScriptComputesCloseTime() {
		bms.player.beatoraja.skin.SkinHeader header = new bms.player.beatoraja.skin.SkinHeader();
		header.setSourceResolution(bms.player.beatoraja.Resolution.HD);
		header.setDestinationResolution(bms.player.beatoraja.Resolution.HD);
		bms.player.beatoraja.skin.Skin skin = new bms.player.beatoraja.skin.Skin(header);
		skin.setInput(500);
		skin.setScene(10000);
		assertEquals(10000L, DemoScript.closeTime(skin, 0));
		assertEquals(2000L, DemoScript.closeTime(skin, 1500));
		assertEquals(10000L, DemoScript.closeTime(skin, 20000));
	}

	@Test
	void previewStatesSupportExpectedSkinTypes() {
		assertTrue(PreviewStates.supports(SkinType.MUSIC_SELECT));
		assertTrue(PreviewStates.supports(SkinType.DECIDE));
		assertTrue(PreviewStates.supports(SkinType.RESULT));
		assertTrue(PreviewStates.supports(SkinType.COURSE_RESULT));
		assertTrue(PreviewStates.supports(SkinType.PLAY_5KEYS));
		assertTrue(PreviewStates.supports(SkinType.PLAY_7KEYS));
		assertTrue(PreviewStates.supports(SkinType.PLAY_9KEYS));
		assertTrue(PreviewStates.supports(SkinType.PLAY_10KEYS));
		assertTrue(PreviewStates.supports(SkinType.PLAY_14KEYS));
		assertTrue(PreviewStates.supports(SkinType.PLAY_24KEYS));
		assertTrue(PreviewStates.supports(SkinType.PLAY_24KEYS_DOUBLE));
		assertFalse(PreviewStates.supports(SkinType.SKIN_SELECT));
	}

	@Test
	void previewFixturesGenerateChartsScoresAndRankings() {
		var model = PreviewFixtures.playChart(bms.model.Mode.BEAT_7K);
		assertNotNull(model);
		assertTrue(model.getTotalNotes() > 0, "デモ譜面にノーツが含まれること");

		var clearGauge = bms.player.beatoraja.play.GrooveGauge.create(model,
				bms.player.beatoraja.play.GrooveGauge.NORMAL, 0, null, false);
		var clearPlay = PreviewFixtures.play(model, 42, 0.85, clearGauge, true);
		assertNotEquals(ClearType.Failed.id, clearPlay.score().getClear());
		assertTrue(clearPlay.gaugeLog().length > 0);

		var failGauge = bms.player.beatoraja.play.GrooveGauge.create(model,
				bms.player.beatoraja.play.GrooveGauge.HARD, 0, null, false);
		var failPlay = PreviewFixtures.play(model, 42, 0.2, failGauge, true, false, 0.1);
		assertEquals(ClearType.Failed.id, failPlay.score().getClear());

		var ranking = PreviewFixtures.ranking("demo-sha256", model.getTotalNotes(), clearPlay.score(), 30, 1);
		assertNotNull(ranking);
		assertTrue(ranking.getTotalPlayer() > 0);
	}

	@Test
	void previewControlEventsAreRegisteredInEventFactory() {
		assertNotNull(EventFactory.getEvent(SkinProperty.BUTTON_PREVIEW_RESTART));
		assertNotNull(EventFactory.getEvent(SkinProperty.BUTTON_PREVIEW_PAUSE));
		assertNotNull(EventFactory.getEvent(SkinProperty.BUTTON_PREVIEW_SEEK));
		assertNotNull(EventFactory.getEvent(SkinProperty.BUTTON_PREVIEW_SCENARIO));
		assertNotNull(EventFactory.getEvent("preview_restart"));
		assertNotNull(EventFactory.getEvent("preview_pause"));
		assertNotNull(EventFactory.getEvent("preview_seek"));
		assertNotNull(EventFactory.getEvent("preview_scenario"));
	}
}
