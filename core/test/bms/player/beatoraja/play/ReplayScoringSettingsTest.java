package bms.player.beatoraja.play;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.badlogic.gdx.utils.Json;

import bms.model.Mode;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ReplayData;

/**
 * リプレイ時の判定アルゴリズム・ゲージオートシフト再現と LR2 EXHARD ゲージ属性のテスト。
 */
class ReplayScoringSettingsTest {

	@Test
	void replayDataSerializesAndDeserializesNewScoringFieldsWithLegacyFallback() {
		Json json = new Json();
		ReplayData legacy = json.fromJson(ReplayData.class, "{gauge:2}");
		assertNull(legacy.judgeAlgorithm);
		assertNull(legacy.gaugeAutoShift);
		assertNull(legacy.bottomShiftableGauge);

		ReplayData recorded = new ReplayData();
		recorded.judgeAlgorithm = JudgeAlgorithm.Lowest.name();
		recorded.gaugeAutoShift = PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR;
		recorded.bottomShiftableGauge = GrooveGauge.EASY;
		ReplayData roundTrip = json.fromJson(ReplayData.class, json.toJson(recorded));
		assertEquals("Lowest", roundTrip.judgeAlgorithm);
		assertEquals(PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR, roundTrip.gaugeAutoShift);
		assertEquals(GrooveGauge.EASY, roundTrip.bottomShiftableGauge);
	}

	@Test
	void replayPrefersRecordedGaugeAutoShiftAndPracticeDisablesIt() {
		PlayerConfig config = new PlayerConfig();
		config.setGaugeAutoShift(Mode.BEAT_7K, PlayerConfig.GAUGEAUTOSHIFT_NONE);
		config.setBottomShiftableGauge(Mode.BEAT_7K, GrooveGauge.ASSISTEASY);

		ReplayData recorded = new ReplayData();
		recorded.gaugeAutoShift = PlayerConfig.GAUGEAUTOSHIFT_SELECT_TO_UNDER;
		recorded.bottomShiftableGauge = GrooveGauge.NORMAL;

		assertEquals(PlayerConfig.GAUGEAUTOSHIFT_SELECT_TO_UNDER,
				BMSPlayer.resolveEffectiveGaugeAutoShift(BMSPlayerMode.REPLAY_1, config, Mode.BEAT_7K, recorded));
		assertEquals(GrooveGauge.NORMAL,
				BMSPlayer.resolveEffectiveBottomShiftableGauge(BMSPlayerMode.REPLAY_1, config, Mode.BEAT_7K, recorded));

		// 古いリプレイ (null) は現在の設定にフォールバックする
		ReplayData legacy = new ReplayData();
		assertEquals(PlayerConfig.GAUGEAUTOSHIFT_NONE,
				BMSPlayer.resolveEffectiveGaugeAutoShift(BMSPlayerMode.REPLAY_1, config, Mode.BEAT_7K, legacy));
		assertEquals(GrooveGauge.ASSISTEASY,
				BMSPlayer.resolveEffectiveBottomShiftableGauge(BMSPlayerMode.REPLAY_1, config, Mode.BEAT_7K, legacy));

		// プラクティスモードでは常に NONE
		assertEquals(PlayerConfig.GAUGEAUTOSHIFT_NONE,
				BMSPlayer.resolveEffectiveGaugeAutoShift(BMSPlayerMode.PRACTICE, config, Mode.BEAT_7K, recorded));
	}

	@Test
	void lr2ExhardUsesLimitIncrementInsteadOfModifyDamage() {
		assertEquals(GrooveGauge.GaugeModifier.LIMIT_INCREMENT, GaugeProperty.GaugeElementProperty.EXHARD_5.modifier);
	}
}
