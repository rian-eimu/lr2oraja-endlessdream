package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.MainState;

public interface TimerProperty {
	long getMicro(MainState state);

	default long get(MainState state) {
		return getMicro(state) / 1000;
	}

	default long getNowTime(MainState state) {
		long time = getMicro(state);
		return time == Long.MIN_VALUE ? 0 : state.timer.getNowTime() - time / 1000;
	}

	default boolean isOn(MainState state) {
		return getMicro(state) != Long.MIN_VALUE;
	}

	default boolean isOff(MainState state) {
		return getMicro(state) == Long.MIN_VALUE;
	}

	/**
	 * タイマー値 (ms) を返す。OFF の場合は {@code Long.MIN_VALUE}。
	 * 状態が変化しないタイマーは 1 回の評価で済ませられる。
	 */
	default long getOrOff(MainState state) {
		final long micro = getMicro(state);
		return micro == Long.MIN_VALUE ? Long.MIN_VALUE : micro / 1000;
	}

	/**
	 * タイマーIDに依存した処理のためのバックドア
	 * @return タイマーID (スクリプトによるタイマー定義の場合は {@code Integer.MIN_VALUE})
	 */
	default int getTimerId() {
		return Integer.MIN_VALUE;
	}
}
