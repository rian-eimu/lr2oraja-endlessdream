package bms.player.beatoraja.skin;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.property.BooleanPropertyFactory;
import bms.player.beatoraja.skin.property.EventFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

/**
 * LR2 互換のクリック可能な選曲パネル（パネル 1〜7 イベント・プロパティ・SkinObject.isPanelActive）のテスト。
 */
class Lr2SelectPanelTest {

	@Test
	void panelPropertiesAndEventsAreRegistered() {
		for (int p = 1; p <= 7; p++) {
			assertNotNull(EventFactory.getEvent(p), "panel event " + p);
			assertNotNull(IntegerPropertyFactory.getImageIndexProperty(p), "panel image index " + p);
		}
		for (int p = 1; p <= 6; p++) {
			assertNotNull(BooleanPropertyFactory.getBooleanProperty(20 + p), "select_panel" + p);
		}
	}

	@Test
	void skinObjectPanelActiveRespectsPanelNumber() {
		SkinObject obj = new SkinObject() {
			@Override
			public void draw(Skin.SkinObjectRenderer sprite) {
			}

			@Override
			public void dispose() {
			}
		};
		MainState statePanel0 = new MainState(null, null, null) {
			@Override public void create() {}
			@Override public void render() {}
			@Override public int getPanelState() { return 0; }
		};
		MainState statePanel2 = new MainState(null, null, null) {
			@Override public void create() {}
			@Override public void render() {}
			@Override public int getPanelState() { return 2; }
		};

		// デフォルトは PANEL_ANY (-1) で常に有効
		assertEquals(SkinObject.PANEL_ANY, obj.getPanel());
		assertTrue(obj.isPanelActive(statePanel0));
		assertTrue(obj.isPanelActive(statePanel2));

		// 0 はパネル閉時のみ有効
		obj.setPanel(0);
		assertTrue(obj.isPanelActive(statePanel0));
		assertFalse(obj.isPanelActive(statePanel2));

		// 2 はパネル 2 開時のみ有効
		obj.setPanel(2);
		assertFalse(obj.isPanelActive(statePanel0));
		assertTrue(obj.isPanelActive(statePanel2));
	}
}
