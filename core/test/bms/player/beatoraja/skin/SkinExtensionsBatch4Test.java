package bms.player.beatoraja.skin;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.skin.property.BooleanPropertyFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

/**
 * Batch 4-A（CustomNumber、キー/皿別 FAST/SLOW プロパティ、未存在IDキャッシュ、Skinカスタムオブジェクト安全更新）のテスト。
 */
class SkinExtensionsBatch4Test {

	@Test
	void customNumberClampsDefaultAndStoredValues() {
		SkinHeader.CustomNumber num = new SkinHeader.CustomNumber("Gauge Width", 100, 10, 500);
		assertEquals(10, num.min);
		assertEquals(100, num.max);
		assertEquals(100, num.def);
		assertEquals(100, num.getValue());

		SkinHeader header = new SkinHeader();
		header.setCustomNumbers(new SkinHeader.CustomNumber[] { num });

		SkinConfig.Property prop = new SkinConfig.Property();
		SkinConfig.NumberValue stored = new SkinConfig.NumberValue();
		stored.name = "Gauge Width";
		stored.value = 42;
		prop.setNumber(new SkinConfig.NumberValue[] { stored });
		assertTrue(prop.validate());

		header.setSkinConfigProperty(prop);
		assertEquals(42, num.getValue());
	}

	@Test
	void splitKeyAndScratchPropertiesAreRegisteredAndMissingIdsAreCached() {
		assertNotNull(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_1P_KEYS_EARLY));
		assertNotNull(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_1P_SCRATCH_LATE));
		assertNotNull(IntegerPropertyFactory.getIntegerProperty(SkinProperty.VALUE_JUDGE_1P_KEYS_DURATION));
		assertNotNull(IntegerPropertyFactory.getIntegerProperty(SkinProperty.VALUE_JUDGE_3P_SCRATCH_DURATION));

		// 未定義 ID は繰り返し問い合わせても null を返す
		assertNull(BooleanPropertyFactory.getBooleanProperty(65432));
		assertNull(BooleanPropertyFactory.getBooleanProperty(-65432));
		assertNull(IntegerPropertyFactory.getIntegerProperty(65432));
		assertNull(IntegerPropertyFactory.getImageIndexProperty(65432));
	}

	@Test
	void updateCustomObjectsDoesNotCorruptWhenTimerAddsNewTimer() {
		SkinHeader header = new SkinHeader();
		header.setSourceResolution(bms.player.beatoraja.Resolution.HD);
		header.setDestinationResolution(bms.player.beatoraja.Resolution.HD);
		Skin skin = new Skin(header);
		List<Integer> order = new ArrayList<>();
		skin.addCustomTimer(new CustomTimer(10, state -> {
			order.add(10);
			skin.setMicroCustomTimer(20, 1000L);
			return 0L;
		}));
		skin.addCustomTimer(new CustomTimer(5, state -> {
			order.add(5);
			return 0L;
		}));

		// ID 順 (5 -> 10) で更新され、実行中に追加された ID 20 で例外が起きないこと
		skin.updateCustomObjects(null);
		assertEquals(List.of(5, 10), order);
		assertEquals(1000L, skin.getMicroCustomTimer(20));
	}
}
