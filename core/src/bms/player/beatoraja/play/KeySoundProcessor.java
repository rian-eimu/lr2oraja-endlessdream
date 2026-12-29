package bms.player.beatoraja.play;

import static bms.model.DecodeLog.State.WARNING;
import static bms.player.beatoraja.skin.SkinProperty.TIMER_PLAY;

import bms.model.DecodeLog;
import com.badlogic.gdx.utils.Array;

import bms.model.BMSModel;
import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.audio.AudioDriver;

import java.util.concurrent.locks.LockSupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * キー音処理用クラス
 * 
 * @author exch
 */
public class KeySoundProcessor {

	private final BMSPlayer player;
	
	private final AudioDriver audio;
	/**
	 * BGレーン再生用スレッド
	 */
	private AutoplayThread autoThread;
	
	public KeySoundProcessor(BMSPlayer player) {
		this.player = player;
		audio = player.main.getAudioProcessor();
	}

	public void startBGPlay(BMSModel model, long starttime) {
		autoThread = new AutoplayThread(model, starttime);
		autoThread.start();
	}
	
	public void stopBGPlay() {
		if (autoThread != null) {
			autoThread.stop = true;
			autoThread.interrupt();
		}
	}

	public void updateBGPlay(BMSModel model, long evalMicroTime) {
		if (autoThread != null) {
			autoThread.updateModel(model, evalMicroTime);
		}
	}
	
	/** 次の音までの待ちの上限(us)。再生速度の変更や停止にこの間隔で追従する */
	static final long MAX_WAIT_MICROS = 10_000;

	/**
	 * いまの譜面上の時刻(us)。プレイタイマーは描画のたびにしか進まないため、前の描画からの経過を時計で足し、
	 * 再生速度(playspeed%)に応じてスケーリングする。
	 */
	static long chartTime(long clockMicro, long frameMicro, long playStartMicro, int speed) {
		return (clockMicro - playStartMicro) + (clockMicro - frameMicro) * (speed - 100) / 100;
	}

	/** 譜面上の時間(us)を再生速度での実時間(us)に変換する */
	static long realMicros(long chartMicros, int speed) {
		return chartMicros * 100 / Math.max(1, speed);
	}

	/**
	 * BGレーン再生用スレッド
	 *
	 * @author exch
	 */
	class AutoplayThread extends Thread {

		private volatile boolean stop = false;

		private final long starttime;
		private TimeLine[] timelines;
		private long lasttime;
		private int p = 0;
		private long lastPlayedMicroTime = Long.MIN_VALUE;

		public AutoplayThread(BMSModel model, long starttime) {
			super("BG lane");
			setDaemon(true);
			this.starttime = starttime;
			this.timelines = extractBgTimeLines(model);
			this.lasttime = timelines.length > 0 ? timelines[timelines.length - 1].getMicroTime() : 0;
			this.lastPlayedMicroTime = starttime - 1;
		}

		private TimeLine[] extractBgTimeLines(BMSModel model) {
			Array<TimeLine> tls = new Array<TimeLine>();
			for (TimeLine tl : model.getAllTimeLines()) {
				if (tl.getBackGroundNotes().length > 0) {
					tls.add(tl);
				}
			}
			return tls.toArray(TimeLine.class);
		}

		public synchronized void updateModel(BMSModel model, long evalMicroTime) {
			this.timelines = extractBgTimeLines(model);
			this.lasttime = timelines.length > 0 ? timelines[timelines.length - 1].getMicroTime() : 0;
			final long resumeFrom = Math.min(evalMicroTime, lastPlayedMicroTime + 1);
			int newP = 0;
			while (newP < timelines.length && timelines[newP].getMicroTime() < resumeFrom) {
				newP++;
			}
			this.p = newP;
			this.interrupt();
		}

		@Override
		public void run() {
			final Config config = player.resource.getConfig();
			final TimerManager timer = player.timer;
			synchronized (this) {
				for (long time = starttime; p < timelines.length && timelines[p].getMicroTime() < time; p++)
					;
			}

			while (!stop) {
				final long playStart = timer.getMicroTimer(TIMER_PLAY);
				if (playStart == Long.MIN_VALUE) {
					LockSupport.parkNanos(MAX_WAIT_MICROS * 1000);
					continue;
				}
				final int speed = Math.max(1, player.getPlaySpeed());
				final long time = chartTime(timer.getClockMicroTime(), timer.getNowMicroTime(), playStart, speed);
				float volume = player.getAdjustedVolume();
				if (volume < 0) {
					volume = config.getAudioConfig().getBgvolume();
				}
				final long nextEvalTime = player.getNextConditionalEvalMicroTime();
				long waitMicros = 0;
				boolean finished = false;
				synchronized (this) {
					// BGレーン再生（未評価の動的分岐境界より先は評価完了まで待機）
					while (p < timelines.length && timelines[p].getMicroTime() <= time
							&& timelines[p].getMicroTime() < nextEvalTime) {
						for (Note n : timelines[p].getBackGroundNotes()) {
							audio.play(n, volume, 0);
						}
						lastPlayedMicroTime = timelines[p].getMicroTime();
						p++;
					}
					if (p < timelines.length) {
						if (timelines[p].getMicroTime() >= nextEvalTime && time >= nextEvalTime) {
							waitMicros = 1000;
						} else {
							waitMicros = Math.min(realMicros(timelines[p].getMicroTime() - time, speed), MAX_WAIT_MICROS);
						}
					} else if (nextEvalTime == Long.MAX_VALUE) {
						finished = true;
					} else {
						waitMicros = MAX_WAIT_MICROS;
					}
				}
				if (finished) {
					break;
				}
				if (waitMicros > 0) {
					LockSupport.parkNanos(Math.max(waitMicros, 1) * 1000);
				}
			}
		}
	}
}
