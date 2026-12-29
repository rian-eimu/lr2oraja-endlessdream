package bms.player.beatoraja.input.text;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.input.text.ime.MacOsImeBridgeTest;
import bms.player.beatoraja.input.text.ime.WindowsGameplayImeTest;
import bms.player.beatoraja.input.text.ime.WindowsImeBridgeTest;
import bms.player.beatoraja.input.text.ime.WindowsImeCallbackTest;
import bms.player.beatoraja.input.text.ime.X11ImeBridgeTest;
import bms.player.beatoraja.skin.SkinTextClipboardTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * beatoraja 0.9.0 から移植したネイティブ IME 関連の回帰テスト群を JUnit 5 で実行するテストスイート。
 */
class NativeImeRegressionTest {

	@Test
	void textInputSessionRegression() throws Exception {
		TextInputSessionTest.main(new String[0]);
	}

	@Test
	void textInputDiagnosticsRegression() throws Exception {
		TextInputDiagnosticsTest.main(new String[0]);
	}

	@Test
	void windowsGameplayImeRegression() {
		WindowsGameplayImeTest.main(new String[0]);
	}

	@Test
	void windowsImeBridgeRegression() throws Exception {
		WindowsImeBridgeTest.main(new String[0]);
	}

	@Test
	void windowsImeCallbackRegression() {
		WindowsImeCallbackTest.main(new String[0]);
	}

	@Test
	void macOsImeBridgeRegression() throws Exception {
		MacOsImeBridgeTest.main(new String[0]);
	}

	@Test
	void x11ImeBridgeRegression() throws Exception {
		X11ImeBridgeTest.main(new String[0]);
	}

	@Test
	void skinTextClipboardRegression() {
		SkinTextClipboardTest.main(new String[0]);
	}

	@Test
	void configImeBridgeEnabledDefaultAndToggle() {
		Config config = new Config();
		assertTrue(config.isImeBridgeEnabled(), "既定でネイティブ IME ブリッジが有効であること");
		config.setImeBridgeEnabled(false);
		assertFalse(config.isImeBridgeEnabled());
	}
}
