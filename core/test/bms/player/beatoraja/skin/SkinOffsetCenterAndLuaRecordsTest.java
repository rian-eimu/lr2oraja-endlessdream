package bms.player.beatoraja.skin;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.skin.property.TimerProperty;

/**
 * Batch 4-C（offsetcenter、Notes Offset Center、ChartRecords、TimerProperty.getOrOff）のテスト。
 */
class SkinOffsetCenterAndLuaRecordsTest {

	@Test
	void chartRecordsDistinguishesUnrecordedAndRecordedScores() {
		BMSPlayer.ChartRecords empty = BMSPlayer.ChartRecords.from(null);
		assertEquals(ClearType.NoPlay.id, empty.clear());
		assertNull(empty.minBp());
		assertNull(empty.maxCombo());
		assertEquals(0, empty.playCount());
		assertEquals(0, empty.clearCount());

		ScoreData score = new ScoreData();
		score.setClear(ClearType.Hard.id);
		score.setMinbp(0);
		score.setCombo(500);
		score.setPlaycount(12);
		score.setClearcount(7);
		BMSPlayer.ChartRecords rec = BMSPlayer.ChartRecords.from(score);
		assertEquals(ClearType.Hard.id, rec.clear());
		assertEquals(0, rec.minBp());
		assertEquals(500, rec.maxCombo());
		assertEquals(12, rec.playCount());
		assertEquals(7, rec.clearCount());
	}

	@Test
	void notesOffsetCenterAllowsOnlyZeroTwoFiveEight() {
		SkinConfig.Property prop = new SkinConfig.Property();
		prop.setNotesOffsetCenter(2);
		assertEquals(2, prop.getNotesOffsetCenter());
		prop.setNotesOffsetCenter(5);
		assertEquals(5, prop.getNotesOffsetCenter());
		prop.setNotesOffsetCenter(8);
		assertEquals(8, prop.getNotesOffsetCenter());
		prop.setNotesOffsetCenter(3);
		assertEquals(0, prop.getNotesOffsetCenter());
	}

	@Test
	void offsetCenterBoundsAndCoordinatesMatchKeypad() {
		SkinObject obj = new SkinObject() {
			@Override public void draw(Skin.SkinObjectRenderer sprite) {}
			@Override public void dispose() {}
		};
		assertEquals(0, obj.getOffsetCenter());
		obj.setOffsetCenter(2);
		assertEquals(2, obj.getOffsetCenter());
		assertEquals(0.5f, SkinObject.getOffsetCenterX(2), 1e-6f);
		assertEquals(0.0f, SkinObject.getOffsetCenterY(2), 1e-6f);
		assertEquals(0.5f, SkinObject.getOffsetCenterX(5), 1e-6f);
		assertEquals(0.5f, SkinObject.getOffsetCenterY(5), 1e-6f);
		assertEquals(0.5f, SkinObject.getOffsetCenterX(8), 1e-6f);
		assertEquals(1.0f, SkinObject.getOffsetCenterY(8), 1e-6f);
		obj.setOffsetCenter(99);
		assertEquals(0, obj.getOffsetCenter());
	}

	@Test
	void timerPropertyGetOrOffEvaluatesMicroOnce() {
		AtomicInteger calls = new AtomicInteger();
		TimerProperty onTimer = state -> {
			calls.incrementAndGet();
			return 5_000L;
		};
		assertEquals(5L, onTimer.getOrOff(null));
		assertEquals(1, calls.get());

		TimerProperty offTimer = state -> {
			calls.incrementAndGet();
			return Long.MIN_VALUE;
		};
		assertEquals(Long.MIN_VALUE, offTimer.getOrOff(null));
		assertEquals(2, calls.get());
	}
}
