package bms.player.beatoraja.input.text.ime;

import bms.player.beatoraja.input.MacOsImeBridge;
import bms.player.beatoraja.input.text.ImeBridge;

/**
 * 実行プラットフォームに応じたネイティブ IME ブリッジを生成するファクトリ。
 */
public final class ImeBridgeFactory {
	private ImeBridgeFactory() { }

	/**
	 * 現在の OS に適した {@link ImeBridge} を生成する。利用不可の場合は {@link ImeBridge#NONE} を返す。
	 *
	 * @param configured 設定上のネイティブ IME ブリッジ有効フラグ
	 * @return 生成された {@link ImeBridge}
	 */
	public static ImeBridge create(boolean configured) {
		String osName = System.getProperty("os.name", "");
		if (osName.startsWith("Windows")) {
			return WindowsImeBridge.create(configured);
		}
		if (osName.startsWith("Linux")) {
			return X11ImeBridge.create(configured);
		}
		return MacOsIme.create(configured);
	}

	/**
	 * 指定されたブリッジがプラットフォーム固有のネイティブ IME 実装かどうかを判定する。
	 */
	public static boolean isNativeBridge(ImeBridge bridge) {
		return bridge instanceof MacOsImeBridge
				|| bridge instanceof WindowsImeBridge
				|| bridge instanceof X11ImeBridge;
	}
}
