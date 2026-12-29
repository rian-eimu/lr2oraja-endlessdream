package bms.player.beatoraja.play;

import java.util.Arrays;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import bms.player.beatoraja.PlayConfig;
import bms.player.beatoraja.PlayerConfig;

/**
 * ノーツ表示タイミングの自動調整。打鍵のずれの逆向きにノーツ表示タイミングを動かす。
 * <ul>
 * <li>速い・標準・ゆっくりは、ずれの 1/N を毎ノーツ足し込み、1ms たまるごとにすぐ反映する (N = 10 / 30 / 100)。
 * 小さなずれも少しずつ補正される。</li>
 * <li>曲の終わりにまとめては、1 曲分のずれの中央値で、曲の終わりに 1 度だけ動かす。</li>
 * <li>1 回に動かす量に上限があり、値は {@link PlayConfig#JUDGETIMING_MIN} から {@link PlayConfig#JUDGETIMING_MAX} に収める。</li>
 * </ul>
 */
final class NotesDisplayTimingAutoAdjuster {

	/** 数えるずれの上限(μs)。これを超える打鍵は外れ値として数えない */
	static final long MAX_DEVIATION_MICROS = 150_000;
	/** 速い・標準・ゆっくりで 1 回に動かす上限(ms) */
	static final int MAX_STEP = 5;
	/** 曲の終わりにまとめてで 1 回に動かす上限(ms) */
	static final int MAX_SONG_STEP = 10;
	/** 曲の終わりにまとめてで、動かすのに要る打鍵数 */
	static final int MIN_SONG_SAMPLES = 20;

	private final int speed;
	private final IntSupplier getter;
	private final IntConsumer setter;
	/** まだ反映していない補正(ms) */
	private double pending;
	private long[] samples = new long[256];
	private int sampleCount;

	NotesDisplayTimingAutoAdjuster(int speed, IntSupplier getter, IntConsumer setter) {
		this.speed = speed;
		this.getter = getter;
		this.setter = setter;
	}

	/** 速さに対応するノーツ数 */
	static int notesFor(int speed) {
		return switch (speed) {
		case PlayerConfig.AUTOADJUST_FAST -> 10;
		case PlayerConfig.AUTOADJUST_SLOW -> 100;
		default -> 30;
		};
	}

	/**
	 * 押したときの判定を 1 つ数える。
	 *
	 * @param judge 判定 (0 = PG から)。GD より下は数えない
	 * @param deviationMicros 判定のずれ(μs)。正は早い
	 */
	void add(int judge, long deviationMicros) {
		if (judge > 2 || Math.abs(deviationMicros) > MAX_DEVIATION_MICROS) {
			return;
		}
		if (speed == PlayerConfig.AUTOADJUST_SONG) {
			if (sampleCount == samples.length) {
				samples = Arrays.copyOf(samples, samples.length * 2);
			}
			samples[sampleCount++] = deviationMicros;
			return;
		}
		pending = Math.max(-MAX_STEP, Math.min(MAX_STEP, pending - deviationMicros / 1000.0 / notesFor(speed)));
		final int step = (int) pending;
		if (step != 0) {
			pending -= step;
			move(step);
		}
	}

	/** 曲が終わったときに呼ぶ。「曲の終わりにまとめて」の場合はここで動かす。 */
	void finish() {
		if (speed != PlayerConfig.AUTOADJUST_SONG || sampleCount < MIN_SONG_SAMPLES) {
			sampleCount = 0;
			return;
		}
		final long[] sorted = Arrays.copyOf(samples, sampleCount);
		Arrays.sort(sorted);
		final long median = sampleCount % 2 == 1 ? sorted[sampleCount / 2]
				: (sorted[sampleCount / 2 - 1] + sorted[sampleCount / 2]) / 2;
		sampleCount = 0;
		move((int) Math.max(-MAX_SONG_STEP, Math.min(MAX_SONG_STEP, Math.round(-median / 1000.0))));
	}

	private void move(int step) {
		final int next = Math.max(PlayConfig.JUDGETIMING_MIN,
				Math.min(PlayConfig.JUDGETIMING_MAX, getter.getAsInt() + step));
		setter.accept(next);
	}
}
