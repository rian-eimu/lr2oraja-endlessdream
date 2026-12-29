package bms.player.beatoraja.play;

import static bms.player.beatoraja.CourseData.CourseDataConstraint.*;
import static bms.player.beatoraja.skin.SkinProperty.*;
import static bms.player.beatoraja.SystemSoundManager.SoundType.*;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import bms.player.beatoraja.audio.BMSLoudnessAnalyzer;
import bms.player.beatoraja.modmenu.FreqTrainerMenu;
import bms.player.beatoraja.modmenu.ImGuiNotify;
import bms.player.beatoraja.modmenu.JudgeTrainer;
import bms.player.beatoraja.modmenu.RandomTrainer;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.AudioConfig.FrequencyType;
import bms.player.beatoraja.external.OrajaHelperClient;
import bms.player.beatoraja.input.*;
import bms.player.beatoraja.pattern.*;
import bms.player.beatoraja.pattern.LaneShuffleModifier.*;
import bms.player.beatoraja.play.PracticeConfiguration.PracticeProperty;
import bms.player.beatoraja.play.bga.BGAProcessor;
import bms.player.beatoraja.skin.SkinType;

/**
 * BMSプレイヤー本体
 *
 * @author exch
 */
public class BMSPlayer extends MainState {
	private static final Logger logger = LoggerFactory.getLogger(BMSPlayer.class);

	private BMSModel model;

	private LaneRenderer lanerender;
	private LaneProperty laneProperty;
	private JudgeManager judge;

	private BGAProcessor bga;

	private GrooveGauge gauge;

	private int playtime;

	/**
	 * キー入力用スレッド
	 */
	private KeyInputProccessor keyinput;
	private ControlInputProcessor control;

	private KeySoundProcessor keysound;

	private int assist = 0;

	private ReplayData playinfo = new ReplayData();
	/**
	 * リプレイデータ
	 */
	private ReplayData replay = null;

	private FloatArray[] gaugelog;

	private int playspeed = 100;

	/**
	 * リプレイHS保存用 STATE READY時に保存
	 */
	private PlayConfig replayConfig;

	static final int TIME_MARGIN = 5000;

	private int state = STATE_PRELOAD;

	public static final int STATE_PRELOAD = 0;
	public static final int STATE_PRACTICE = 1;
	public static final int STATE_PRACTICE_FINISHED = 2;
	public static final int STATE_READY = 3;
	public static final int STATE_PLAY = 4;
	public static final int STATE_FAILED = 5;
	public static final int STATE_FINISHED = 6;
	public static final int STATE_ABORTED = 7;

	private long prevtime;

	private PracticeConfiguration practice = new PracticeConfiguration();
	private long starttimeoffset;

	private RhythmTimerProcessor rhythm;
	private long startpressedtime;

	private float adjustedVolume = -1.f;
	private boolean analysisChecked = false;
	private Future<BMSLoudnessAnalyzer.AnalysisResult> analysisTask;
	private boolean playEndMetricsSent = false;
	private long playStartTimeMs = 0;
	private long playEndTimeMs = 0;

	private ConditionalBranchController conditionalController;
	private long conditionalInitialMarginTime;
	private double conditionalInitialTotal;
	private int conditionalFreq = 100;
	private java.util.function.Consumer<BMSModel> conditionalModifierApplier;
	/** スキンプレビューのデモ画面で無音オーディオを差し替えるためのドライバ */
	private bms.player.beatoraja.audio.AudioDriver keysoundDriver;

	/** スキンプレビューのデモ画面用 */
	protected BMSPlayer(MainController main, TimerManager timer, PlayerResource resource, bms.player.beatoraja.audio.AudioDriver keysound) {
		super(main, timer, resource);
		this.model = resource.getBMSModel();
		this.keysoundDriver = keysound;
		playtime = model.getLastTime() + TIME_MARGIN;
	}

	bms.player.beatoraja.audio.AudioDriver getKeysoundDriver() {
		return keysoundDriver != null ? keysoundDriver : main.getAudioProcessor();
	}

	/** スキンプレビューのデモ画面用：譜面・ゲージ・判定・レーン描画を初期化する */
	protected final void prepareDemoPlay(int gaugeType) {
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int lane = 0; lane < model.getMode().key; lane++) {
				for (Note note : new Note[] { tl.getNote(lane), tl.getHiddenNote(lane) }) {
					if (note != null) {
						note.setState(0);
						note.setMicroPlayTime(0);
					}
				}
			}
		}
		laneProperty = new LaneProperty(model.getMode());
		gauge = GrooveGauge.create(model, gaugeType, resource);
		gaugelog = new FloatArray[gauge.getGaugeTypeLength()];
		for (int i = 0; i < gaugelog.length; i++) {
			gaugelog[i] = new FloatArray(playtime / 500 + 2);
		}
		judge = new JudgeManager(this);
		keyinput = new KeyInputProccessor(this, laneProperty);
		if (lanerender != null) {
			lanerender.init(model);
		} else {
			lanerender = new LaneRenderer(this, model);
		}
		judge.init(model, resource);
		rhythm = new RhythmTimerProcessor(model, getSkin() instanceof PlaySkin skin
				&& (skin.getNoteExpansionRate()[0] != 100 || skin.getNoteExpansionRate()[1] != 100));
		bga = resource.getBGAManager();
		if (getSkin() instanceof PlaySkin skin) {
			skin.pomyu.init();
		}
		state = STATE_PRELOAD;
		prevtime = 0;
	}

	/**
	 * オートプレイで対象ノーツを押すかどうか。スキンプレビューのデモ画面でミスや閉店を再現するときに false を返す。
	 */
	protected boolean autoplayPresses(Note note) {
		return true;
	}

	/**
	 * スキンプレビューのデモ画面を 1 フレーム進める（ロード → READY → プレイ → 完奏/閉店 → フェードアウト）。
	 *
	 * @return フェードアウト（閉店時は close 時間）が終わったら true
	 */
	protected final boolean advanceDemoPlay() {
		final PlaySkin skin = (PlaySkin) getSkin();
		final long micronow = timer.getNowMicroTime();
		if (micronow > skin.getInput() * 1000L) {
			timer.switchTimer(TIMER_STARTINPUT, true);
		}
		boolean finished = false;
		switch (state) {
			case STATE_PRELOAD -> {
				if (micronow > (skin.getLoadstart() + skin.getLoadend()) * 1000L) {
					state = STATE_READY;
					timer.setTimerOn(TIMER_READY);
				}
				if (!timer.isTimerOn(TIMER_PM_CHARA_1P_NEUTRAL) || !timer.isTimerOn(TIMER_PM_CHARA_2P_NEUTRAL)) {
					timer.setTimerOn(TIMER_PM_CHARA_1P_NEUTRAL);
					timer.setTimerOn(TIMER_PM_CHARA_2P_NEUTRAL);
				}
			}
			case STATE_READY -> {
				if (timer.getNowTime(TIMER_READY) > skin.getPlaystart()) {
					state = STATE_PLAY;
					timer.setMicroTimer(TIMER_PLAY, micronow);
					timer.setMicroTimer(TIMER_RHYTHM, micronow);
				}
			}
			case STATE_PLAY -> {
				final long ptime = timer.getNowTime(TIMER_PLAY);
				judge.update(timer.getNowMicroTime(TIMER_PLAY));
				rhythm.update(this, micronow - prevtime, lanerender.getNowBPM(), practice.getPracticeProperty().freq);
				for (int i = 0; i < gaugelog.length; i++) {
					if (gaugelog[i].size <= ptime / 500) {
						gaugelog[i].add(gauge.getValue(i));
					}
				}
				timer.switchTimer(TIMER_GAUGE_MAX_1P, gauge.getGauge().isMax());
				skin.pomyu.updateTimer(this);
				if (gauge.isFailed()) {
					state = STATE_FAILED;
					timer.setTimerOn(TIMER_FAILED);
				} else if (ptime > playtime) {
					state = STATE_FINISHED;
					timer.setTimerOn(TIMER_MUSIC_END);
					for (int i = TIMER_PM_CHARA_1P_NEUTRAL; i <= TIMER_PM_CHARA_2P_BAD; i++) {
						timer.setTimerOff(i);
					}
					timer.setTimerOff(TIMER_PM_CHARA_DANCE);
				} else if (playtime - TIME_MARGIN < ptime) {
					timer.switchTimer(TIMER_ENDOFNOTE_1P, true);
				}
			}
			case STATE_FINISHED -> {
				if (timer.getNowTime(TIMER_MUSIC_END) > skin.getFinishMargin()) {
					timer.switchTimer(TIMER_FADEOUT, true);
				}
				finished = timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout();
			}
			case STATE_FAILED -> finished = timer.getNowTime(TIMER_FAILED) > skin.getClose();
			default -> {
			}
		}
		keyinput.input();
		prevtime = micronow;
		return finished;
	}

	public BMSPlayer(MainController main, PlayerResource resource) {
		super(main);
		this.playStartTimeMs = 0;
		this.playEndTimeMs = 0;
		this.model = resource.getBMSModel();
		BMSPlayerMode autoplay = resource.getPlayMode();
		PlayerConfig config = resource.getPlayerConfig();

		resource.setFailMeasure(Double.NaN);

		playinfo.randomoption = config.getRandom();
		playinfo.randomoption2 = config.getRandom2();
		playinfo.doubleoption = config.getDoubleoption();

		RandomTrainer randomtrainer = new RandomTrainer();
        Optional<GhostBattlePlay.Settings> ghostBattle = GhostBattlePlay.consume();

		ReplayData HSReplay = null;

        if(ghostBattle.isPresent()) {
			playinfo.randomoption = ghostBattle.get().random().ordinal();
            if (config.getRandom() == bms.player.beatoraja.pattern.Random.MIRROR.ordinal()) {
                ImGuiNotify.info(String.format("Ghost Battle: Mirroring pattern."));
                switch (ghostBattle.get().random()) {
                case IDENTITY:
                    playinfo.randomoption = bms.player.beatoraja.pattern.Random.MIRROR.ordinal();
                    break;
                case MIRROR:
                    playinfo.randomoption = bms.player.beatoraja.pattern.Random.IDENTITY.ordinal();
                    break;
                case RANDOM:
                    StringBuilder pattern =  new StringBuilder();
                    pattern.append(ghostBattle.get().lanes());
                    Integer reversed = Integer.parseInt(pattern.reverse().toString());
                    ghostBattle = Optional.of(
                        new GhostBattlePlay.Settings(ghostBattle.get().random(), reversed));
                    break;
                }
            }
        }
		else if(resource.getChartOption() != null) {
			ReplayData chartOption = resource.getChartOption();
			playinfo.randomoption = chartOption.randomoption;
			playinfo.randomoptionseed = chartOption.randomoptionseed;
			playinfo.randomoption2 = chartOption.randomoption2;
			playinfo.randomoption2seed = chartOption.randomoption2seed;
			playinfo.doubleoption = chartOption.doubleoption;
			playinfo.rand = chartOption.rand;
			logger.info("譜面再現 : op1 - " + playinfo.randomoption + " seed1 - " + playinfo.randomoptionseed
					 + " op2 - " + playinfo.randomoption2 + " seed2 - " + playinfo.randomoption2seed + " opdp - "+ playinfo.doubleoption
					 + " random - " + Arrays.toString(playinfo.rand));
		}

		if (autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
			if (resource.getCourseBMSModels() != null) {
				// コースモードのリプレイ読み込み
				if (resource.getCourseReplay().length == 0) {
					// コースモード1曲目の処理
					ReplayData[] replays = main.getPlayDataAccessor().readReplayData(resource.getCourseBMSModels(),
							resource.getCourseLnmode(), autoplay.id, resource.getConstraint());
					if (replays != null) {
						for (ReplayData rd : replays) {
							resource.addCourseReplay(rd);
						}
						replay = replays[0];
					} else {
						logger.info("リプレイデータを読み込めなかったため、通常プレイモードに移行");
						autoplay = BMSPlayerMode.PLAY;
						resource.setPlayMode(autoplay);
					}
				} else {
					// 2曲目以降の処理
					for (int i = 0; i < resource.getCourseBMSModels().length; i++) {
						if (resource.getCourseBMSModels()[i].getMD5().equals(resource.getBMSModel().getMD5())) {
							replay = resource.getCourseReplay()[i];
						}
					}
				}
			} else {
				// 1曲モードのリプレイ読み込み
				replay = main.getPlayDataAccessor().readReplayData(model, model.getLntype(), autoplay.id);
				if (replay != null) {
					boolean isReplayPatternPlay = false;
					if(main.getInputProcessor().getKeyState(1)) {
						//保存された譜面オプション/Random Seedから譜面再現
						logger.info("リプレイ再現モード : 譜面");
						playinfo.randomoption = replay.randomoption;
						playinfo.randomoptionseed = replay.randomoptionseed;
						playinfo.randomoption2 = replay.randomoption2;
						playinfo.randomoption2seed = replay.randomoption2seed;
						playinfo.doubleoption = replay.doubleoption;
						playinfo.rand = replay.rand;
						isReplayPatternPlay = true;
					} else if(main.getInputProcessor().getKeyState(2)) {
						//保存された譜面オプションログから譜面オプション再現
						logger.info("リプレイ再現モード : オプション");
						playinfo.randomoption = replay.randomoption;
						playinfo.randomoption2 = replay.randomoption2;
						playinfo.doubleoption = replay.doubleoption;
						isReplayPatternPlay = true;
					}
					if(main.getInputProcessor().getKeyState(4)) {
						//保存されたHSオプションログからHSオプション再現
						logger.info("リプレイ再現モード : ハイスピード");
						HSReplay = replay;
						isReplayPatternPlay = true;
					}
					if(isReplayPatternPlay) {
						replay = null;
						autoplay = BMSPlayerMode.PLAY;
						resource.setPlayMode(autoplay);
					}
				} else {
					logger.info("リプレイデータを読み込めなかったため、通常プレイモードに移行");
					autoplay = BMSPlayerMode.PLAY;
					resource.setPlayMode(autoplay);
				}
			}
		}

		// リプレイ再生時は、設定値ではなく記録時の疑似BSS/MSS変換の有無で譜面を読み込む
		// (読み込み済みの譜面と食い違う場合は読み直す)。それ以外は設定値に戻す
		this.model = resource.setPseudoBssOverride(
				autoplay.mode == BMSPlayerMode.Mode.REPLAY && replay != null ? replay.pseudoBss : null);
		prepareReplayScoringSettings(config);

		boolean score = true;
		boolean forceNoIRSend = false;
		boolean disallowKeystrokeIRSend = false;
		conditionalInitialMarginTime = resource.getMarginTime();
		final List<java.util.function.Consumer<BMSModel>> branchModSteps = new ArrayList<>();


		// Don't send score to IR if chart is from osu
		if (model.isFromOSU()) {
			forceNoIRSend = true;
		}

		// RANDOM構文処理
		if (model.getRandom() != null && model.getRandom().length > 0) {
			if (autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
				playinfo.rand = replay.rand;
			} else if (resource.getReplayData().randomoptionseed != -1) {
				// この処理はMusicResult、QuickRetry時にのみ通る
				playinfo.rand = resource.getReplayData().rand;
			}

			if(playinfo.rand != null && playinfo.rand.length > 0) {
				model = resource.loadBMSModel(playinfo.rand);
				resource.setPseudoBssApplied(model.getLntype(), PseudoBssConverter.isConverted(model));
				resource.setForceLnmodeApplied(model);
				// 暫定処置
				conditionalInitialMarginTime = BMSModelUtils.setStartNoteTime(model, 1000);
				BMSPlayerRule.validate(model);
			}
			playinfo.rand = model.getRandom();
			logger.info("譜面分岐 : {}", Arrays.toString(playinfo.rand));
		}
		// 通常プレイの場合は最後のノーツ、オートプレイまたは「すべての定義音を鳴らし終わってからリザルト画面に移行する」が有効な場合はBG/BGAを含めた最後のノーツ
		final boolean waitAllNotes = resource.getConfig() != null && resource.getConfig().isWaitAllNotesResult();
		final int baseEndTime = (autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY || waitAllNotes) ? Math.max(model.getLastTime(), model.getLastNoteTime()) : model.getLastNoteTime();
		playtime = baseEndTime + TIME_MARGIN;
		conditionalInitialTotal = model.getTotal();

		resource.setFreqOn(false);
		resource.setFreqString("");
		if(FreqTrainerMenu.isFreqTrainerEnabled() && autoplay.mode == BMSPlayerMode.Mode.PLAY && resource.getCourseBMSModels() == null) {
			int freq = FreqTrainerMenu.getFreq();
			conditionalFreq = freq;

			playtime = (baseEndTime + 1000) * 100 / freq + TIME_MARGIN;

			// Chart render scale, note judge is handled by create()::judge.init() later
			BMSModelUtils.changeFrequency(model, freq / 100f);

			// Audio
			if (main.getConfig().getAudioConfig().getFreqOption() == FrequencyType.FREQUENCY) {
				main.getAudioProcessor().setGlobalPitch(freq / 100f);
			}

			// Whenever using freq mode, score is forced to not send to IR service
			forceNoIRSend = true;

			// "Persist" some states in resource
			resource.setFreqOn(true);
			resource.setFreqString(FreqTrainerMenu.getFreqString());
		}
		if (autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY) {
			if (config.isBpmguide() && (model.getMinBPM() < model.getMaxBPM())) {
				// BPM変化がなければBPMガイドなし
				assist = Math.max(assist, 1);
				score = false;
			}

			if (config.isCustomJudge() &&
					(config.getKeyJudgeWindowRatePerfectGreat() > 100 || config.getKeyJudgeWindowRateGreat() > 100 || config.getKeyJudgeWindowRateGood() > 100
					|| config.getScratchJudgeWindowRatePerfectGreat() > 100 || config.getScratchJudgeWindowRateGreat() > 100 || config.getScratchJudgeWindowRateGood() > 100
					|| config.getLongnoteMarginRate() > 100)) {
				assist = Math.max(assist, 2);
				score = false;
				disallowKeystrokeIRSend = true;
			}

			// Override judge rank
			if (JudgeTrainer.isActive()) {
				// This could work since beatoraja would firstly convert the judge rank that is not defined as
				// the window rate to it and directly mark the model as BMSON type (see BMSPlayerRule::validate)
				int overridingJudgeWindowRate = JudgeTrainer.getJudgeWindowRate(model.getMode());
				int originalJudgeWindowRate = model.getJudgerank();
				logger.info("Overriding original judge window from {} to {}", originalJudgeWindowRate, overridingJudgeWindowRate);
				if (originalJudgeWindowRate < overridingJudgeWindowRate) {
					// Like expand judge treatment above if the original judge window is stricter than customized one
					assist = Math.max(assist, 2);
					score = false;
					disallowKeystrokeIRSend = true;
				}
				model.setJudgerank(overridingJudgeWindowRate);
				branchModSteps.add(m -> m.setJudgerank(overridingJudgeWindowRate));
			}

			// Constant considered as assist in Endless Dream
			// This is a community discussion result, see https://github.com/seraxis/lr2oraja-endlessdream/issues/42
			//if (config.getPlayConfig(model.getMode()).getPlayconfig().isEnableConstant()) {
			//	assist = Math.max(assist, 2);
			//}

			Array<PatternModifier> mods = new Array<PatternModifier>();

			if(config.getScrollMode() > 0) {
				mods.add(new ScrollSpeedModifier(config.getScrollMode() - 1, config.getScrollSection(), config.getScrollRate()));
			}
			if(config.getLongnoteMode() > 0) {
				mods.add(new LongNoteModifier(config.getLongnoteMode() - 1, config.getLongnoteRate()));
			}
			if(config.getMineMode() > 0) {
				mods.add(new MineNoteModifier(config.getMineMode() - 1));
			}
			if(config.getExtranoteDepth() > 0) {
				mods.add(new ExtraNoteModifier(config.getExtranoteType(), config.getExtranoteDepth(), config.isExtranoteScratch()));
			}

            // maybe we skip all that for gbattle
            if (ghostBattle.isPresent()){
                mods = new Array<PatternModifier>();
            }

			for(PatternModifier mod : mods) {
				mod.modify(model);
				if(mod.getAssistLevel() != PatternModifier.AssistLevel.NONE) {
					assist = Math.max(assist, mod.getAssistLevel() == PatternModifier.AssistLevel.ASSIST ? 2 : 1);
					score = false;
					if (mod instanceof ExtraNoteModifier) {
						disallowKeystrokeIRSend = true;
					}
				}
				final long modSeed = mod.getSeed();
				branchModSteps.add(m -> {
					mod.setSeed(modSeed);
					mod.modify(m);
				});
			}

			if (playinfo.doubleoption >= 2) {
				if(model.getMode() == Mode.BEAT_5K || model.getMode() == Mode.BEAT_7K || model.getMode() == Mode.KEYBOARD_24K) {
					switch (model.getMode()) {
						case BEAT_5K -> model.setMode(Mode.BEAT_10K);
						case BEAT_7K -> model.setMode(Mode.BEAT_14K);
						case KEYBOARD_24K -> model.setMode(Mode.KEYBOARD_24K_DOUBLE);
					}
					LaneShuffleModifier mod = new PlayerBattleModifier();
					mod.modify(model);
					if(playinfo.doubleoption == 3) {
						PatternModifier as = new AutoplayModifier(model.getMode().scratchKey);
						as.modify(model);
					}
					assist = Math.max(assist, 1);
					score = false;
					logger.info("譜面オプション : BATTLE (L-ASSIST)");
				} else {
					// SPでなければBATTLEは未適用
					playinfo.doubleoption = 0;
				}
			}
		}

		logger.info("譜面オプション設定");
		if (replay != null && replay.pattern != null) {
			// リプレイ譜面再現(PatternModifyLog使用。旧verとの互換性維持用)
			if(replay.sevenToNinePattern > 0 && model.getMode() == Mode.BEAT_7K) {
				model.setMode(Mode.POPN_9K);
			}
			PatternModifier.modify(model, Arrays.asList(replay.pattern));
			final ReplayData savedReplay = replay;
			branchModSteps.add(m -> {
				if (savedReplay.sevenToNinePattern > 0 && m.getMode() == Mode.BEAT_7K) {
					m.setMode(Mode.POPN_9K);
				}
				PatternModifier.modify(m, Arrays.asList(savedReplay.pattern));
			});
			logger.info("リプレイデータから譜面再現 : PatternModifyLog");
		} else if (autoplay.mode != BMSPlayerMode.Mode.PRACTICE) {

			// リプレイデータからのoption/seed再現
			ReplayData rd = null;
			if(replay != null) {
				rd = replay;
				logger.info("リプレイデータから譜面再現 : option/seed");
			} else if(resource.getReplayData().randomoptionseed != -1) {
				rd = resource.getReplayData();
				logger.info("前回プレイ時の譜面再現");
			}
			if (rd != null) {
				if(rd.sevenToNinePattern > 0 && model.getMode() == Mode.BEAT_7K) {
					model.setMode(Mode.POPN_9K);
				}
				playinfo.randomoption = rd.randomoption;
				playinfo.randomoptionseed = rd.randomoptionseed;
				playinfo.randomoption2 = rd.randomoption2;
				playinfo.randomoption2seed = rd.randomoption2seed;
				playinfo.doubleoption = rd.doubleoption;
				if (rd.sevenToNinePattern > 0) {
					branchModSteps.add(m -> {
						if (m.getMode() == Mode.BEAT_7K) {
							m.setMode(Mode.POPN_9K);
						}
					});
				}
			}

			Array<PatternModifier> mods = new Array<PatternModifier>();
			// DP譜面オプション
			if(model.getMode().player == 2) {
				if (playinfo.doubleoption == 1) {
					mods.add(new PlayerFlipModifier());
				}
				logger.info("譜面オプション(DP) :  {}", playinfo.doubleoption);

				PatternModifier pm = PatternModifier.create(playinfo.randomoption2, 1, model.getMode(), config);
				if(playinfo.randomoption2seed != -1) {
					pm.setSeed(playinfo.randomoption2seed);
				} else {
					playinfo.randomoption2seed = pm.getSeed();
				}
				mods.add(pm);
				logger.info("譜面オプション(2P) :  {}, Seed : {}", playinfo.randomoption2, playinfo.randomoption2seed);
			}

			// SP譜面オプション
			PatternModifier pm = PatternModifier.create(playinfo.randomoption, 0, model.getMode(), config);
			if(playinfo.randomoptionseed != -1) {
				pm.setSeed(playinfo.randomoptionseed);
			} else {
                if (ghostBattle.isPresent()) {
					HashMap<Integer, Long> seedmap = RandomTrainer.getRandomSeedMap();
                    Integer pattern = ghostBattle.get().lanes();
					logger.info("Ghost battle - fixing lane pattern to {}", pattern);
					pm.setSeed(seedmap.get(pattern));
                }
                else if (RandomTrainer.isActive() && model.getMode() == Mode.BEAT_7K && RandomTrainer.getRandomSeedMap() != null) {
					HashMap<Integer, Long> seedmap = RandomTrainer.getRandomSeedMap();
					logger.info("RandomTrainer: Enabled, modifying random seed");
					pm.setSeed(seedmap.get(Integer.parseInt(RandomTrainer.getLaneOrder())));
				}
				playinfo.randomoptionseed = pm.getSeed();
			}
			mods.add(pm);
			logger.info("譜面オプション(1P) :  {}, Seed : {}", playinfo.randomoption, playinfo.randomoptionseed);

			if (config.getSevenToNinePattern() >= 1 && model.getMode() == Mode.BEAT_7K) {
				//7to9
				ModeModifier mod = new ModeModifier(Mode.BEAT_7K, Mode.POPN_9K, config);
				mods.add(mod);
			}

			int[][] patternArray = new int[model.getMode().player][];

			for(PatternModifier mod : mods) {
				mod.modify(model);
				if(mod.getAssistLevel() != PatternModifier.AssistLevel.NONE) {
					logger.info("アシスト譜面オプションが選択されました");
					assist = Math.max(assist, mod.getAssistLevel() == PatternModifier.AssistLevel.ASSIST ? 2 : 1);
					score = false;
				}

				if (mod instanceof LaneShuffleModifier lmod){
					if(lmod.isToDisplay()){
						patternArray[lmod.player] = lmod.getRandomPattern(model.getMode());
					}
				}
			}
//			playinfo.pattern = pattern.toArray(new PatternModifyLog[pattern.size()]);
			playinfo.laneShufflePattern = patternArray;
			for (PatternModifier mod : mods) {
				if (mod instanceof LaneShuffleModifier lmod) {
					branchModSteps.add(lmod::applyLastRandom);
				} else if (mod instanceof ModeModifier mmod) {
					final long seed = mmod.getSeed();
					branchModSteps.add(m -> {
						mmod.setSeed(seed);
						mmod.modify(m);
					});
				} else {
					final int modPlayer = mod.player;
					final int opt = modPlayer == 1 ? playinfo.randomoption2 : playinfo.randomoption;
					final long seed = mod.getSeed();
					branchModSteps.add(m -> {
						PatternModifier fresh = PatternModifier.create(opt, modPlayer, m.getMode(), config);
						fresh.setSeed(seed);
						fresh.modify(m);
					});
				}
			}

		}

		// AUTO SCRATCH
		// 全ての譜面オプション適用後に掛ける。先に掛けると、スクラッチレーンを含む譜面オプション
		// (RANDOM EX等)で別のノーツがスクラッチレーンへ移動してきた場合に自動化から漏れるため。
		// 譜面を書き換えるので通常プレイ限定。リプレイ再生はキーログと食い違い、ゴーストバトルは
		// ノーツ数が変わりゴーストが無効化され、練習モードは譜面オプションをPracticePropertyが持つ。
		if (config.isAutoscratch() && autoplay.mode == BMSPlayerMode.Mode.PLAY
				&& ghostBattle.isEmpty() && model.getMode().scratchKey.length > 0) { // 皿無しモードは対象外
			branchModSteps.add(m -> {
				if (m.getMode().scratchKey.length > 0) {
					new AutoplayModifier(m.getMode().scratchKey).modify(m);
				}
			});
			PatternModifier as = new AutoplayModifier(model.getMode().scratchKey);
			as.modify(model);
			// AutoplayModifierはNONEかASSISTしか返さないため2を直書きする。
			// スクラッチノーツを持たない譜面ではNONEが返り、アシスト扱いにならない
			if (as.getAssistLevel() != PatternModifier.AssistLevel.NONE) {
				assist = Math.max(assist, 2);
				score = false;
				logger.info("譜面オプション : AUTO SCRATCH (ASSIST)");
			}
		}

		if(HSReplay != null && HSReplay.config != null) {
			//保存されたHSオプションログからHSオプション再現
			// 判定タイミング・判定アルゴリズム・LN MODE・ターゲットスコア・ゲージオートシフトは HS オプションではないため、現在の設定を維持する
			final PlayConfig current = config.getPlayConfig(model.getMode()).getPlayconfig();
			final PlayConfig hsconfig = HSReplay.config.clone();
			hsconfig.copyModeOptions(current);
			config.getPlayConfig(model.getMode()).setPlayconfig(hsconfig);
		}

		logger.info("ゲージ設定");
		if(replay != null) {
			for(int count = (main.getInputProcessor().getKeyState(5) ? 1 : 0) + (main.getInputProcessor().getKeyState(3) ? 2 : 0);count > 0; count--) {
				if (replay.gauge != GrooveGauge.HAZARD || replay.gauge != GrooveGauge.EXHARDCLASS) {
					replay.gauge++;
				}
			}
		}
		if(replay != null && main.getInputProcessor().getKeyState(5)) {
		}
		// プレイゲージ、初期値設定
		gauge = GrooveGauge.create(model, replay != null ? replay.gauge : config.getGauge(), resource);
		// ゲージログ初期化
		gaugelog = new FloatArray[gauge.getGaugeTypeLength()];
		for(int i = 0; i < gaugelog.length; i++) {
			gaugelog[i] = new FloatArray(playtime / 500 + 2);
		}

		if (assist != 0) {
			ImGuiNotify.warning("Assist options enabled. Next play will be saved as an assist clear");
		}
		if (!score) {
			ImGuiNotify.warning("Score nullifying options enabled. Next play will not be saved");
		}
		if (forceNoIRSend) {
			ImGuiNotify.error("Special mod options enabled. Next play will not be submitted to IR");
		}
		logger.info("アシストレベル : {} - スコア保存 : {} - no IR submit : {}", assist, score, forceNoIRSend);

		resource.setUpdateScore(score);
		resource.setUpdateCourseScore(resource.isUpdateCourseScore() && score);
		resource.setForceNoIRSend(forceNoIRSend);
		resource.setKeystrokeIRSendAllowed(!forceNoIRSend && !disallowKeystrokeIRSend);
		final boolean pseudoBssAsBss = resource.isPseudoBssEffective();
		final int forceLnmode = resource.getPlayerConfig().getForceLnmode();
		this.conditionalModifierApplier = m -> {
			// 分岐後モデルはパーサから再構築されるため、初回ロード時と同じく Force LNMODE と疑似BSS変換を
			// 譜面オプション適用前に行い、ノーツ数・判定対象を本体モデルと揃える
			if (!PlayerResource.applyLnOptions(m, forceLnmode, pseudoBssAsBss).isEmpty()) {
				resource.recordPseudoBssApplied(m.getLntype());
			}
			if (PlayerResource.isForceLnmodeRewritten(m)) {
				resource.setForceLnmodeApplied(m);
			}
			for (java.util.function.Consumer<BMSModel> step : branchModSteps) {
				step.accept(m);
			}
		};
		final int difficulty = resource.getSongdata() != null ? resource.getSongdata().getDifficulty() : 0;
		resource.getSongdata().setBMSModel(model);
		resource.getSongdata().setDifficulty(difficulty);
		resource.setPlayInfo(playinfo);
		if (shouldSendOrajaHelperPlayEvents()) {
			OrajaHelperClient.sendPlay(resource.getSongdata(), playinfo, model.getMode());
		}
	}

	public SkinType getSkinType() {
		for(SkinType type : SkinType.values()) {
			if(type.getMode() == model.getMode()) {
				return type;
			}
		}
		return null;
	}

	public void create() {
		final BMSPlayerMode autoplay = resource.getPlayMode();
		laneProperty = new LaneProperty(model.getMode());
		keysound = new KeySoundProcessor(this);
		judge = new JudgeManager(this);
		control = new ControlInputProcessor(this, autoplay);
		keyinput = new KeyInputProccessor(this, laneProperty);
		PlayerConfig config = resource.getPlayerConfig();

		loadSkin(getSkinType());

		final SystemSoundManager.SoundType[] guideses = {GUIDESE_PG,GUIDESE_GR,GUIDESE_GD,GUIDESE_BD,GUIDESE_PR,GUIDESE_MS};
		for(int i = 0;i < 6;i++) {
			if(config.isGuideSE()) {
				Path[] paths = main.getSoundManager().getSoundPaths(guideses[i]);
				if(paths.length > 0) {
					main.getAudioProcessor().setAdditionalKeySound(i, true, paths[0].toString());
					main.getAudioProcessor().setAdditionalKeySound(i, false, paths[0].toString());
				}
			} else {
				main.getAudioProcessor().setAdditionalKeySound(i, true, null);
				main.getAudioProcessor().setAdditionalKeySound(i, false, null);
			}
		}

		final BMSPlayerInputProcessor input = main.getInputProcessor();
		if(autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
			input.setPlayConfig(config.getPlayConfig(model.getMode()));
		} else if (autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY || autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
			input.setEnable(false);
		}
		lanerender = new LaneRenderer(this, model);
		for (CourseData.CourseDataConstraint i : resource.getConstraint()) {
			if (i == NO_SPEED) {
				control.setEnableControl(false);
				break;
			}
		}

		judge.init(model, resource);

		rhythm = new RhythmTimerProcessor(model,
				(getSkin() instanceof PlaySkin) ? ((PlaySkin) getSkin()).getNoteExpansionRate()[0] != 100 || ((PlaySkin) getSkin()).getNoteExpansionRate()[1] != 100 : false);

		bga = resource.getBGAManager();

		ScoreData score = main.getPlayDataAccessor().readScoreData(model, model.getLntype());
		logger.info("スコアデータベースからスコア取得");
		final int bestLamp = score != null ? score.getClear() : ClearType.NoPlay.id;
		if (model.hasConditional() && autoplay.mode != BMSPlayerMode.Mode.PRACTICE && playinfo.doubleoption < 2) {
			final int[] replayBranches = (autoplay.mode == BMSPlayerMode.Mode.REPLAY && replay != null)
					? replay.conditionalBranches
					: null;
			conditionalController = new ConditionalBranchController(
					this,
					model,
					replayBranches,
					model.getTotalNotes(),
					conditionalInitialTotal,
					bestLamp,
					autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY,
					conditionalInitialMarginTime,
					conditionalFreq,
					conditionalModifierApplier);
			playinfo.conditionalBranches = conditionalController.getSelectedBranches();
		} else if (model.hasConditional()) {
			final ConditionalBlock[] blocks = model.getConditionalBlocks();
			final int[] defaults = new int[blocks.length];
			for (int i = 0; i < blocks.length; i++) {
				defaults[i] = blocks[i].getDefaultBranchIndex();
			}
			playinfo.conditionalBranches = defaults;
		}
		if (score == null) {
			score = new ScoreData();
		}

		if (autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
			getScoreDataProperty().setTargetScore(0, null, 0, null, model.getTotalNotes());
			practice.create(model, main.getConfig(), config);
			gauge = practice.getGauge(model);
			state = STATE_PRACTICE;
		} else {
			
			if(resource.getRivalScoreData() == null || resource.getCourseBMSModels() != null) {
				ScoreData targetScore = TargetProperty.getTargetProperty(config.getTargetid(resource.getConfigMode())).getTarget(main);
				resource.setTargetScoreData(targetScore);
			} else {
				resource.setTargetScoreData(resource.getRivalScoreData());
			}
            ScoreData target = resource.getTargetScoreData();
            getScoreDataProperty().setTargetScore(
                score.getExscore(), score.decodeGhost(),
                target != null ? target.getExscore() : 0,
                target != null ? target.decodeGhost() : null,
                model.getTotalNotes());
        }
	}

	@Override
	public void render() {
		final PlaySkin skin = (PlaySkin) getSkin();
		if(skin == null) {
			main.changeState(MainStateType.MUSICSELECT);
			return;
		}
		final BMSPlayerMode autoplay = resource.getPlayMode();
		final BMSPlayerInputProcessor input = main.getInputProcessor();
		final PlayerConfig config = resource.getPlayerConfig();

		final long micronow = timer.getNowMicroTime();

		if(micronow > skin.getInput() * 1000){
			timer.switchTimer(TIMER_STARTINPUT, true);
		}
		if(input.startPressed() || input.isSelectPressed()){
			startpressedtime = micronow;
		}
		

		switch (state) {
		// 楽曲ロード
			case STATE_PRELOAD -> {
				if(config.isChartPreview()) {
					if(timer.isTimerOn(141) && micronow > startpressedtime) {
						timer.setTimerOff(141);
						lanerender.init(model);
					} else if(!timer.isTimerOn(141) && micronow == startpressedtime){
						long starttime = 0;
						for(TimeLine tl : model.getAllTimeLines()) {
							if(tl.existNote()) {
								starttime = tl.getMicroTime();
								break;
							}
						}
						timer.setMicroTimer(141, micronow - starttime + 1000000);
					}
				}

				if (resource.mediaLoadFinished() && micronow > (skin.getLoadstart() + skin.getLoadend()) * 1000
						&& micronow - startpressedtime > 1000000) {
					if(config.isChartPreview()) {
						timer.setTimerOff(141);
						lanerender.init(model);
					}
					
					// 音量ノーマライズ解析の完了待機と音量設定
					checkVolumeAnalysis(true);
					
					bga.prepare(this);
					final long mem = Runtime.getRuntime().freeMemory();
					System.gc();
					final long cmem = Runtime.getRuntime().freeMemory();
					logger.info("current free memory : {}MB , disposed : {}MB", cmem / (1024 * 1024), (cmem - mem) / (1024 * 1024));
					state = STATE_READY;
					timer.setTimerOn(TIMER_READY);
					play(PLAY_READY);
					logger.info("STATE_READYに移行");
				}
				if(!timer.isTimerOn(TIMER_PM_CHARA_1P_NEUTRAL) || !timer.isTimerOn(TIMER_PM_CHARA_2P_NEUTRAL)){
					timer.setTimerOn(TIMER_PM_CHARA_1P_NEUTRAL);
					timer.setTimerOn(TIMER_PM_CHARA_2P_NEUTRAL);
				}
			}
			// practice mode
			case STATE_PRACTICE -> {
				if (timer.isTimerOn(TIMER_PLAY)) {
					resource.reloadBMSFile();
					model = resource.getBMSModel();
					resource.getSongdata().setBMSModel(model);
					lanerender.init(model);
					keyinput.setKeyBeamStop(false);
					timer.setTimerOff(TIMER_PLAY);
					timer.setTimerOff(TIMER_RHYTHM);
					timer.setTimerOff(TIMER_FAILED);
					timer.setTimerOff(TIMER_FADEOUT);
					timer.setTimerOff(TIMER_ENDOFNOTE_1P);

					for(int i = TIMER_PM_CHARA_1P_NEUTRAL; i <= TIMER_PM_CHARA_DANCE; i++) timer.setTimerOff(i);
				}
				if(!timer.isTimerOn(TIMER_PM_CHARA_1P_NEUTRAL) || !timer.isTimerOn(TIMER_PM_CHARA_2P_NEUTRAL)){
					timer.setTimerOn(TIMER_PM_CHARA_1P_NEUTRAL);
					timer.setTimerOn(TIMER_PM_CHARA_2P_NEUTRAL);
				}
				control.setEnableControl(false);
				control.setEnableCursor(false);
				practice.processInput(input);
				// 設定操作中も非同期の音量解析完了をチェック
				checkVolumeAnalysis(false);

				if (practice.isPlayKeyPressed(input) && resource.mediaLoadFinished() &&  micronow > (skin.getLoadstart() + skin.getLoadend()) * 1000
						&& micronow - startpressedtime > 1000000) {
					PracticeProperty property = practice.getPracticeProperty();
					control.setEnableControl(true);
					control.setEnableCursor(true);
					if (property.extranotedepth > 0) {
						new ExtraNoteModifier(config.getExtranoteType(), property.extranotedepth, config.isExtranoteScratch()).modify(model);
					}
					final FrequencyType freqOption = main.getConfig().getAudioConfig().getFreqOption();
					final bms.player.beatoraja.audio.AudioDriver audio = main.getAudioProcessor();
					final float freqRate = property.freq / 100f;
					if (property.freq != 100) {
						BMSModelUtils.changeFrequency(model, freqRate);
					}
					if (freqOption == FrequencyType.SPEED) {
						audio.setGlobalPitch(1f);
						audio.setModel(model, freqRate);
					} else if (freqOption == FrequencyType.FREQUENCY) {
						audio.setGlobalPitch(freqRate);
					}
					if (config.isDxMode()) {
						// DX MODE時はノーツ数に基づくAC仕様のTOTAL値を設定
						int totalNotes = model.getTotalNotes();
						if (model.getMode() == Mode.POPN_5K || model.getMode() == Mode.POPN_9K) {
							double popTotal = totalNotes > 3072 ? Math.floor(0.097 * totalNotes) : Math.min(300, Math.floor(3072.0 / totalNotes) * totalNotes / 1024.0 * 100.0);
							model.setTotal(popTotal);
						} else {
							double iidxTotal = Math.max(260, 7.605 * totalNotes / (0.01 * totalNotes + 6.5));
							model.setTotal(iidxTotal);
						}
					} else {
						model.setTotal(property.total);
					}
					PracticeModifier pm = new PracticeModifier(property.starttime * 100 / property.freq,
							property.endtime * 100 / property.freq, property.gaugetype);
					pm.modify(model);
					if (property.scrollmode > 0) {
						new ScrollSpeedModifier(property.scrollmode - 1, config.getScrollSection(), config.getScrollRate()).modify(model);
					}
					if (model.getMode().player == 2) {
						if (property.doubleop == 1) {
							new PlayerFlipModifier().modify(model);
						}
						PatternModifier.create(property.random2, 1, model.getMode(), config).modify(model);
					}
					// We need to create a random pattern modifier for the below process because the PM doesn't have the ability to randomize patterns.
					PatternModifier randomModifier = PatternModifier.create(property.random, 0, model.getMode(), config);
                    if (RandomTrainer.isActive() && model.getMode() == Mode.BEAT_7K && RandomTrainer.getRandomSeedMap() != null) {
                        HashMap<Integer, Long> seedmap = RandomTrainer.getRandomSeedMap();
                        logger.info("RandomTrainer: Enabled, modifying random seed");
						randomModifier.setSeed(seedmap.get(Integer.parseInt(RandomTrainer.getLaneOrder())));
                    }
					randomModifier.modify(model);

					gauge = practice.getGauge(model);
					for (int i = 0; i < gaugelog.length; i++) {
						gaugelog[i].clear();
					}
					model.setJudgerank(property.judgerank);
					lanerender.init(model);
					judge.init(model, resource);
					skin.pomyu.init();
					starttimeoffset = (property.starttime > 1000 ? property.starttime - 1000 : 0) * 100 / property.freq;
					playtime = (property.endtime + 1000) * 100 / property.freq + TIME_MARGIN;
					// 練習プレイ開始前に音量ノーマライズ解析完了を待機・反映
					checkVolumeAnalysis(true);
					bga.prepare(this);
					state = STATE_READY;
					// setModel等の同期処理で時間が経過しているため、タイマーを更新してからREADYタイマーを設定
					timer.update();
					timer.setTimerOn(TIMER_READY);
					play(PLAY_READY);
					logger.info("STATE_READYに移行");
				}
			}
			// practice終了
			case STATE_PRACTICE_FINISHED -> {
				if (timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout()) {
					input.setEnable(true);
					input.setStartTime(0);
					main.changeState(MainStateType.MUSICSELECT);
				}
			}
			// GET READY
			case STATE_READY -> {
				if (timer.getNowTime(TIMER_READY) > skin.getPlaystart()) {
					replayConfig = lanerender.getPlayConfig().clone();
					state = STATE_PLAY;
					this.playStartTimeMs = System.currentTimeMillis();
					this.playEndTimeMs = 0;
					timer.setMicroTimer(TIMER_PLAY, micronow - starttimeoffset * 1000);
					timer.setMicroTimer(TIMER_RHYTHM, micronow - starttimeoffset * 1000);

					input.setStartTime(micronow + timer.getStartMicroTime() - starttimeoffset * 1000);
					input.setKeyLogMarginTime(resource.getMarginTime());
					keyinput.startJudge(model, replay != null ? replay.keylog : null, resource.getMarginTime());
					keysound.startBGPlay(model, starttimeoffset * 1000);
					logger.info("STATE_PLAYに移行");
				}
			}
			// プレイ
			case STATE_PLAY -> {
				final long deltatime = micronow - prevtime;
				final long deltaplay = deltatime * (100 - playspeed) / 100;
				PracticeProperty property = practice.getPracticeProperty();
				timer.setMicroTimer(TIMER_PLAY, timer.getMicroTimer(TIMER_PLAY) + deltaplay);

				rhythm.update(this, deltatime, lanerender.getNowBPM(), property.freq);

				final long ptime = timer.getNowTime(TIMER_PLAY);
				float g = gauge.getValue();
				for(int i = 0; i < gaugelog.length; i++) {
					if (gaugelog[i].size <= ptime / 500) {
						gaugelog[i].add(gauge.getValue(i));
					}
				}
				timer.switchTimer(TIMER_GAUGE_MAX_1P, gauge.getGauge().isMax());
				timer.switchTimer(TIMER_FULLCOMBO_1P, this.judge.getPastNotes() == resource.getSongdata().getNotes()
						&& !this.judge.hasActiveHellLongNoteBody()
						&& !this.judge.hasActiveHellLongNoteBody()
				&& this.judge.getPastNotes() == this.judge.getCombo());

				skin.pomyu.updateTimer(this);

				// System.out.println("playing time : " + time);
				if (playtime < ptime) {
					state = STATE_FINISHED;
					if (this.playEndTimeMs == 0 && this.playStartTimeMs > 0) {
						this.playEndTimeMs = System.currentTimeMillis();
					}
					timer.setTimerOn(TIMER_MUSIC_END);
					for(int i = TIMER_PM_CHARA_1P_NEUTRAL; i <= TIMER_PM_CHARA_2P_BAD; i++) {
						timer.setTimerOff(i);
					}
					timer.setTimerOff(TIMER_PM_CHARA_DANCE);

					logger.info("STATE_FINISHEDに移行");
				} else if(playtime - TIME_MARGIN < ptime) {
					timer.switchTimer(TIMER_ENDOFNOTE_1P, true);
				}
				// stage failed判定
				// ゲージオートシフト・下限はリプレイ記録値または KEY モード毎の設定（プラクティス時は GAUGE TYPE 設定を維持するため無効化）
				final int gaugeAutoShift = resolveEffectiveGaugeAutoShift(autoplay, config, resource.getConfigMode(), replay);
				final int bottomShiftableGauge = resolveEffectiveBottomShiftableGauge(autoplay, config, resource.getConfigMode(), replay);
				final int selectedGauge = replay != null ? replay.gauge : config.getGauge();
				if (gaugeAutoShift == PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR || gaugeAutoShift == PlayerConfig.GAUGEAUTOSHIFT_SELECT_TO_UNDER) {
					final int len = gaugeAutoShift == PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR
							? (gauge.getType() >= GrooveGauge.CLASS ? GrooveGauge.EXHARDCLASS + 1 : GrooveGauge.HAZARD + 1)
							: (gauge.isCourseGauge() ? Math.min(Math.max(selectedGauge, GrooveGauge.NORMAL) + GrooveGauge.CLASS - GrooveGauge.NORMAL, GrooveGauge.EXHARDCLASS) + 1 : selectedGauge + 1);
					int type = gauge.isCourseGauge() ? GrooveGauge.CLASS
							: gauge.getType() < bottomShiftableGauge ? gauge.getType() : bottomShiftableGauge;
					for (int i = type; i < len; i++) {
						if (gauge.getGauge(i).getValue() > 0f && gauge.getGauge(i).isQualified()) {
							type = i;
						}
					}
					gauge.setType(type);
					if (gauge.getValue() == 0f) {
						recordFailMeasure(ptime);
					}
				} else if (g == 0) {
					// ゲージ0になった時点で小節数を記録
					recordFailMeasure(ptime);

					switch(gaugeAutoShift) {
					case PlayerConfig.GAUGEAUTOSHIFT_NONE:
						// FAILED移行
						state = STATE_FAILED;
						if (this.playEndTimeMs == 0 && this.playStartTimeMs > 0) {
							this.playEndTimeMs = System.currentTimeMillis();
						}
						timer.setTimerOn(TIMER_FAILED);
						if (resource.mediaLoadFinished()) {
							main.getAudioProcessor().stop((Note) null);
						}
						play(PLAY_STOP);
						logger.info("STATE_FAILEDに移行");
						break;
					case PlayerConfig.GAUGEAUTOSHIFT_CONTINUE:
						break;
					case PlayerConfig.GAUGEAUTOSHIFT_SURVIVAL_TO_GROOVE:
						if(!gauge.isCourseGauge()) {
							// GAS処理
							gauge.setType(GrooveGauge.NORMAL);
						}
						break;
					}
				}
			}
			// 閉店処理
			case STATE_FAILED -> {
                control.setEnableControl(false);
                control.setEnableCursor(false);
				keyinput.stopJudge();
				keysound.stopBGPlay();
				if ((input.startPressed() ^ input.isSelectPressed()) && resource.getCourseBMSModels() == null
						&& autoplay.mode == BMSPlayerMode.Mode.PLAY) {
                    main.getAudioProcessor().setGlobalPitch(1f);
					sendPlayEndMetrics(true);
					if (!resource.isUpdateScore()) {
						resource.getReplayData().randomoptionseed = -1;
						logger.info("アシストモード時は同じ譜面でリプレイできません");
					} else if (input.startPressed()) {
						resource.getReplayData().randomoptionseed = -1;
						logger.info("オプションを変更せずリプレイ");
					} else {
						resource.setScoreData(createScoreData());
						logger.info("同じ譜面でリプレイ");
					}
					saveConfig();
					resource.reloadBMSFile();
					main.changeState(MainStateType.PLAY);
				} else if (timer.getNowTime(TIMER_FAILED) > skin.getClose()) {
					main.getAudioProcessor().setGlobalPitch(1f);
					if (resource.mediaLoadFinished()) {
						resource.getBGAManager().stop();
					}
					if (autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
						resource.setScoreData(createScoreData());
					}
					sendPlayEndMetrics(false);
					resource.setCombo(judge.getCourseCombo());
					resource.setMaxcombo(judge.getCourseMaxcombo());
					saveConfig();
					if (timer.isTimerOn(TIMER_PLAY)) {
						for (long l = timer.getTimer(TIMER_FAILED) - timer.getTimer(TIMER_PLAY); l < playtime + 500; l += 500) {
							for(int i = 0; i < gaugelog.length; i++) {
								gaugelog[i].add(0f);
							}
						}
					}
					resource.setGauge(gaugelog);
					resource.setGrooveGauge(gauge);
					resource.setAssist(assist);
					input.setEnable(true);
					input.setStartTime(0);
					if (autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
						state = STATE_PRACTICE;
					} else if (resource.getScoreData() != null) {
						main.changeState(MainStateType.RESULT);
					} else {
						main.changeState(MainStateType.MUSICSELECT);
					}
				}
			}
			// 完奏処理
			case STATE_FINISHED -> {
                control.setEnableControl(false);
                control.setEnableCursor(false);
                keyinput.stopJudge();
				keysound.stopBGPlay();
				if (timer.getNowTime(TIMER_MUSIC_END) > skin.getFinishMargin()) {
					timer.switchTimer(TIMER_FADEOUT, true);
				}
				if (timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout()) {
					main.getAudioProcessor().setGlobalPitch(1f);
					resource.getBGAManager().stop();

					if (autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
						resource.setScoreData(createScoreData());
					}
					sendPlayEndMetrics(false);
					resource.setCombo(judge.getCourseCombo());
					resource.setMaxcombo(judge.getCourseMaxcombo());
					saveConfig();
					resource.setGauge(gaugelog);
					resource.setGrooveGauge(gauge);
					resource.setAssist(assist);
					input.setEnable(true);
					input.setStartTime(0);
					if (autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
						state = STATE_PRACTICE;
					} else if (resource.getScoreData() != null) {
						logger.info("\"score\": {}", resource.getScoreData());
						main.changeState(MainStateType.RESULT);
					} else {
						if (resource.mediaLoadFinished()) {
							main.getAudioProcessor().stop((Note) null);
						}
						if (resource.getCourseBMSModels() != null && resource.nextCourse()) {
							main.changeState(MainStateType.PLAY);
						} else if(resource.nextSong()){
							main.changeState(MainStateType.DECIDE);
						} else {
							main.changeState(MainStateType.MUSICSELECT);
						}
					}
				}
			}
			case STATE_ABORTED -> {
				if ((resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY
						&& input.startPressed() ^ input.isSelectPressed()) && resource.getCourseBMSModels() == null) {
					main.getAudioProcessor().setGlobalPitch(1f);
					sendPlayEndMetrics(true);
					if (!resource.isUpdateScore()) {
						resource.getReplayData().randomoptionseed = -1;
						logger.info("アシストモード時は同じ譜面でリプレイできません");
					} else if (input.startPressed()) {
						resource.getReplayData().randomoptionseed = -1;
						logger.info("オプションを変更せずリプレイ");
					} else {
						resource.setScoreData(createScoreData());
						logger.info("同じ譜面でリプレイ");
					}
					saveConfig();
					resource.reloadBMSFile();
					main.changeState(MainStateType.PLAY);
				}
				if (timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout()) {
					input.setEnable(true);
					input.setStartTime(0);
					main.changeState(MainStateType.MUSICSELECT);
				}
			}
		}

		prevtime = micronow;
	}

	private void sendPlayEndMetrics(boolean quickRetry) {
		if (playEndMetricsSent || judge == null || !shouldSendOrajaHelperPlayEvents()) {
			return;
		}
		int playedNotes = Math.max(0, judge.getPastNotes());
		int totalNotes = Math.max(0, model != null ? model.getTotalNotes() : (resource.getSongdata() != null ? resource.getSongdata().getNotes() : 0));
		long elapsedSeconds = timer.isTimerOn(TIMER_PLAY) ? Math.max(0, timer.getNowTime(TIMER_PLAY) / 1000) : 0;
		OrajaHelperClient.sendPlayEnd(resource.getSongdata(), playinfo, model != null ? model.getMode() : null,
				judge.getScoreData(), playedNotes, totalNotes, elapsedSeconds, quickRetry);
		playEndMetricsSent = true;
	}

	private boolean shouldSendOrajaHelperPlayEvents() {
		return resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY && resource.isUpdateScore();
	}

	private void prepareReplayScoringSettings(PlayerConfig config) {
		String algorithm = config.getPlayConfig(resource.getOriginalMode()).getPlayconfig().getJudgetype();
		if (replay != null) {
			if (replay.judgeAlgorithm != null) {
				algorithm = replay.judgeAlgorithm;
			} else if (replay.config != null && replay.config.getJudgetype() != null) {
				algorithm = replay.config.getJudgetype();
			}
		}
		playinfo.judgeAlgorithm = algorithm;
		JudgeAlgorithm resolvedAlgorithm = null;
		if (resource.getPlayMode().mode != BMSPlayerMode.Mode.PRACTICE) {
			try {
				resolvedAlgorithm = JudgeAlgorithm.valueOf(algorithm);
			} catch (IllegalArgumentException e) {
				logger.warn("不明な判定アルゴリズム '{}' のため現在の設定を使用します", algorithm);
			}
		}
		resource.setScoringJudgeAlgorithm(resolvedAlgorithm);
		playinfo.gaugeAutoShift = replay != null && replay.gaugeAutoShift != null
				? replay.gaugeAutoShift : config.getGaugeAutoShift(resource.getConfigMode());
		playinfo.bottomShiftableGauge = replay != null && replay.bottomShiftableGauge != null
				? replay.bottomShiftableGauge : config.getBottomShiftableGauge(resource.getConfigMode());
	}

	static int resolveEffectiveGaugeAutoShift(BMSPlayerMode autoplay, PlayerConfig config, Mode configMode) {
		return resolveEffectiveGaugeAutoShift(autoplay, config, configMode, null);
	}

	static int resolveEffectiveGaugeAutoShift(BMSPlayerMode autoplay, PlayerConfig config, Mode configMode, ReplayData replay) {
		if (autoplay != null && autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
			return PlayerConfig.GAUGEAUTOSHIFT_NONE;
		}
		if (autoplay != null && autoplay.mode == BMSPlayerMode.Mode.REPLAY && replay != null && replay.gaugeAutoShift != null) {
			return replay.gaugeAutoShift;
		}
		return config.getGaugeAutoShift(configMode);
	}

	static int resolveEffectiveBottomShiftableGauge(BMSPlayerMode autoplay, PlayerConfig config, Mode configMode, ReplayData replay) {
		if (autoplay != null && autoplay.mode == BMSPlayerMode.Mode.REPLAY && replay != null && replay.bottomShiftableGauge != null) {
			return replay.bottomShiftableGauge;
		}
		return config.getBottomShiftableGauge(configMode);
	}

	public void setPlaySpeed(int playspeed) {
		this.playspeed = playspeed;
		if (main.getConfig().getAudioConfig().getFastForward() == FrequencyType.FREQUENCY) {
			main.getAudioProcessor().setGlobalPitch(playspeed / 100f);
		}
	}

	public int getPlaySpeed() {
		return playspeed;
	}

	public void input() {
		control.input();
		keyinput.input();
	}

	public KeyInputProccessor getKeyinput() {
		return keyinput;
	}

	public int getState() {
		return state;
	}

	/**
	 * 譜面音量ノーマライズ解析タスクの完了確認および音量設定を行う
	 * 
	 * @param wait 解析完了を待機するかどうか（true: 最大15秒待機、false: 完了済みの場合のみ反映）
	 */
	private void checkVolumeAnalysis(boolean wait) {
		if (analysisChecked) {
			return;
		}
		if (analysisTask == null) {
			analysisTask = resource.getAnalysisTask();
		}
		if (analysisTask == null) {
			adjustedVolume = -1.f;
			analysisChecked = true;
			return;
		}
		if (!wait && !analysisTask.isDone()) {
			return;
		}

		adjustedVolume = -1.f;
		try {
			BMSLoudnessAnalyzer.AnalysisResult result = analysisTask.get(15, TimeUnit.SECONDS);
			if (result.success) {
				float configVolume = main.getConfig().getAudioConfig().getKeyvolume();
				adjustedVolume = result.calculateAdjustedVolume(configVolume);
				logger.info("Volume set to {} ({} LUFS)",
					adjustedVolume, result.loudnessLUFS);
			} else {
				logger.warn("Analysis failed: {}", result.errorMessage);
				ImGuiNotify.warning("Loudness analysis failed");
			}
		} catch (TimeoutException e) {
			ImGuiNotify.warning("Chart volume analysis timed out");
			logger.warn("Loudness analysis timed out after 15 seconds");
			analysisTask.cancel(true);
		} catch (Exception e) {
			ImGuiNotify.warning("Failed to analyze chart volume");
			logger.warn("Loudness analysis error: {}", e.getMessage());
		} finally {
			analysisChecked = true;
		}
	}
	
	public float getAdjustedVolume() {
		return adjustedVolume;
	}

	public LaneRenderer getLanerender() {
		return lanerender;
	}

	public LaneProperty getLaneProperty() {
		return laneProperty;
	}

	private void saveConfig() {
		for (CourseData.CourseDataConstraint c : resource.getConstraint()) {
			if (c == NO_SPEED) {
				return;
			}
		}
		PlayConfig pc = resource.getPlayerConfig().getPlayConfig(model.getMode()).getPlayconfig();
		if (pc.getFixhispeed() != PlayConfig.FIX_HISPEED_OFF) {
			pc.setDuration(lanerender.getDuration());
		} else {
			pc.setHispeed(lanerender.getHispeed());
		}
		pc.setLanecover(lanerender.getLanecover());
		pc.setLift(lanerender.getLiftRegion());
		pc.setHidden(lanerender.getHiddenCover());
	}

	public ScoreData createScoreData() {
		final PlayerConfig config = resource.getPlayerConfig();
		ScoreData score = judge.getScoreData();
		if (resource.getCourseBMSModels() == null
				&& state != STATE_ABORTED
				&& (score.getEpg() + score.getLpg() + score.getEgr() + score.getLgr() + score.getEgd() + score.getLgd() + score.getEbd() + score.getLbd() == 0)) {
			return null;
		}

		ClearType clear = ClearType.Failed;
		if (state != STATE_FAILED && gauge.isQualified()) {
			if (assist > 0) {
				if(resource.getCourseBMSModels() == null) clear = assist == 1 ? ClearType.LightAssistEasy : ClearType.AssistEasy;
			} else {
				if (judge.getPastNotes() == judge.getCombo()) {
					if (judge.getJudgeCount(2) == 0) {
						if (judge.getJudgeCount(1) == 0) {
							clear = ClearType.Max;
						} else {
							clear = ClearType.Perfect;
						}
					} else {
						clear = ClearType.FullCombo;
					}
				} else if (resource.getCourseBMSModels() == null) {
					clear = gauge.getClearType();
				}
			}
		}
		score.setClear(clear.id);
		long duration = (playStartTimeMs > 0 && playEndTimeMs > 0) ? (playEndTimeMs - playStartTimeMs) : (playStartTimeMs > 0 ? System.currentTimeMillis() - playStartTimeMs : 0);
		score.setPlayDuration(duration);
		score.setGauge(gauge.isTypeChanged() ? -1 : gauge.getType());
		score.setGaugelog(gaugelog);
		score.setOption(playinfo.randomoption + (model.getMode().player == 2
				? (playinfo.randomoption2 * 10 + playinfo.doubleoption * 100) : 0));
		score.setSeed((model.getMode().player == 2 ? playinfo.randomoption2seed * 65536 * 256 : 0) + playinfo.randomoptionseed);
		score.encodeGhost(judge.getGhost());
		// リプレイデータ保存。スコア保存されない場合はリプレイ保存しない
		final ReplayData replay = resource.getReplayData();
		replay.player = main.getPlayerConfig().getName();
		replay.sha256 = model.getSHA256();
		replay.mode = model.getLntype();
		replay.date = Calendar.getInstance().getTimeInMillis() / 1000;
		replay.keylog = main.getInputProcessor().getKeyInputLog();
//		replay.pattern = playinfo.pattern;
		replay.laneShufflePattern = playinfo.laneShufflePattern;
		replay.rand = playinfo.rand;
		replay.conditionalBranches = playinfo.conditionalBranches;
		replay.gauge = config.getGauge();
		replay.sevenToNinePattern = config.getSevenToNinePattern();
		replay.randomoption = playinfo.randomoption;
		replay.randomoptionseed = playinfo.randomoptionseed;
		replay.randomoption2 = playinfo.randomoption2;
		replay.randomoption2seed = playinfo.randomoption2seed;
		replay.doubleoption = playinfo.doubleoption;
		replay.config = replayConfig;
		replay.pseudoBss = resource.isPseudoBssApplied();
		replay.judgeAlgorithm = playinfo.judgeAlgorithm;
		replay.gaugeAutoShift = playinfo.gaugeAutoShift;
		replay.bottomShiftableGauge = playinfo.bottomShiftableGauge;

		score.setPassnotes(judge.getPastNotes());
		score.setMinbp(score.getEbd() + score.getLbd() + score.getEpr() + score.getLpr() + score.getEms() + score.getLms() + resource.getSongdata().getNotes() - judge.getPastNotes());

		long avgduration = 0;
		long average = 0;
		long stddev = 0;
		ArrayList<Long> playTimes = new ArrayList<Long>();
		final int lanes = model.getMode().key;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < lanes; i++) {
				Note n = tl.getNote(i);
				if (n != null && (n instanceof NormalNote || (n instanceof LongNote ln &&
						!(((model.getLntype() == BMSModel.LNTYPE_LONGNOTE && ln.getType() == LongNote.TYPE_UNDEFINED)
								|| ln.getType() == LongNote.TYPE_LONGNOTE
								|| (model.getLntype() == BMSModel.LNTYPE_HELLLONGNOTE && ln.getType() == LongNote.TYPE_UNDEFINED)
								|| ln.getType() == LongNote.TYPE_HELLLONGNOTE)
								&& ((LongNote) n).isEnd())))
						&& (n instanceof NormalNote || (n instanceof LongNote ln &&
						!(((model.getLntype() == BMSModel.LNTYPE_LONGNOTE && ln.getType() == LongNote.TYPE_UNDEFINED)
								|| ln.getType() == LongNote.TYPE_LONGNOTE)
								&& ((LongNote) n).isEnd())))) {
					int state = n.getState();
					long time = n.getMicroPlayTime();
					if (state >= 1 && state <= 4) {
						playTimes.add(time);
						avgduration += Math.abs(time);
						average += time;
					}
				}
			}
		}
		score.setTotalDuration(avgduration);
		score.setTotalAvg(average);
		if (!playTimes.isEmpty()) {
			score.setAvgjudge(avgduration / playTimes.size());
			score.setAvg(average / playTimes.size());
		}

		for (long time : playTimes) {
			long meanOffset = time - score.getAvg();
			stddev += meanOffset * meanOffset;
		}
		if (!playTimes.isEmpty()) {
			stddev = (long)Math.sqrt((double)(stddev / playTimes.size()));
		}
		score.setStddev(stddev);

		score.setDeviceType(main.getInputProcessor().getDeviceType());
		score.setSkin(getSkin().header.getName());
		return score;
	}

	public void stopPlay() {
		if (main.hasObsListener()) {
			main.getObsListener().triggerPlayEnded();
		}
		if (state == STATE_PRACTICE) {
			practice.saveProperty();
			timer.setTimerOn(TIMER_FADEOUT);
			state = STATE_PRACTICE_FINISHED;
			return;
		}
		if (state == STATE_PRELOAD || state == STATE_READY) {
			main.getAudioProcessor().setGlobalPitch(1f);
			timer.setTimerOn(TIMER_FADEOUT);
			if (resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY) {
				state = STATE_ABORTED;
			} else {
				state = STATE_PRACTICE_FINISHED;
			}
			return;
		}
		if (timer.isTimerOn(TIMER_FAILED) || timer.isTimerOn(TIMER_FADEOUT)) {
			return;
		}
		if (state != STATE_FINISHED && resource.getCourseBMSModels() == null &&
				judge.getJudgeCount(0) + judge.getJudgeCount(1) + judge.getJudgeCount(2) + judge.getJudgeCount(3) == 0) {
			keyinput.stopJudge();
			keysound.stopBGPlay();
			if (resource.mediaLoadFinished()) {
				main.getAudioProcessor().stop((Note) null);
			}
			state = STATE_ABORTED;
			timer.setTimerOn(TIMER_FADEOUT);
			return;
		}
		if (state != STATE_FINISHED && 
				((judge.getPastNotes() == resource.getSongdata().getNotes() && !judge.hasActiveHellLongNoteBody())
				|| resource.getPlayMode().mode == BMSPlayerMode.Mode.AUTOPLAY)) {
			state = STATE_FINISHED;
			timer.setTimerOn(TIMER_FADEOUT);
			logger.info("STATE_FINISHEDに移行");
		} else if(state == STATE_FINISHED && !timer.isTimerOn(TIMER_FADEOUT)) {
			timer.setTimerOn(TIMER_FADEOUT);
		} else if(state != STATE_FINISHED) {
			recordFailMeasure(timer.getNowTime(TIMER_PLAY));
			main.getAudioProcessor().setGlobalPitch(1f);
			state = STATE_FAILED;
			timer.setTimerOn(TIMER_FAILED);
			if (resource.mediaLoadFinished()) {
				main.getAudioProcessor().stop((Note) null);
			}
			play(PLAY_STOP);
			logger.info("STATE_FAILEDに移行");
		}
	}

	private void recordFailMeasure(long ptime) {
		if (!Double.isNaN(resource.getFailMeasure()) || model == null) {
			return;
		}
		double failMeasure = 0;
		for (TimeLine tl : model.getAllTimeLines()) {
			if (tl.getMilliTime() > ptime) {
				break;
			}
			failMeasure = tl.getSection();
		}
		resource.setFailMeasure(failMeasure);
	}

	@Override
	public void dispose() {
		super.dispose();
		lanerender.dispose();
		practice.dispose();
		logger.info("システム描画のリソース解放");
	}

	@Override
	public void executeEvent(int id, int arg1, int arg2) {
		super.executeEvent(id, arg1, arg2);
		if (state == STATE_PRACTICE && id >= BUTTON_PRACTICE_ITEM1 && id <= BUTTON_PRACTICE_ITEM16) {
			practice.changeVisibleItem(id - BUTTON_PRACTICE_ITEM1, arg1 >= 0);
		}
	}

	public PracticeConfiguration getPracticeConfiguration() {
		return practice;
	}

	public int getJudgeCount(int judge, boolean fast) {
		return this.judge.getJudgeCount(judge, fast);
	}

	public JudgeManager getJudgeManager() {
		return judge;
	}
	
	public ReplayData getOptionInformation() {
		return playinfo;
	}

	public void update(int judge, long time) {
		if (this.judge.getCombo() == 0) {
			bga.setMisslayerTme(time);
		} else if (main.getPlayerConfig().isHideMisslayerOnGood() && judge <= 2) {
			bga.setMisslayerTme(0);
		}
		gauge.update(judge);
		// System.out.println("Now count : " + notes + " - " + totalnotes);

		//フルコン判定
		timer.switchTimer(TIMER_FULLCOMBO_1P, this.judge.getPastNotes() == resource.getSongdata().getNotes()
				&& !this.judge.hasActiveHellLongNoteBody()
				&& this.judge.getPastNotes() == this.judge.getCombo());

		getScoreDataProperty().update(this.judge.getScoreData(), this.judge.getPastNotes());

		timer.switchTimer(TIMER_SCORE_A, getScoreDataProperty().qualifyRank(18));
		timer.switchTimer(TIMER_SCORE_AA, getScoreDataProperty().qualifyRank(21));
		timer.switchTimer(TIMER_SCORE_AAA, getScoreDataProperty().qualifyRank(24));
		timer.switchTimer(TIMER_SCORE_BEST, this.judge.getScoreData().getExscore() >= getScoreDataProperty().getBestScore());
		timer.switchTimer(TIMER_SCORE_TARGET, this.judge.getScoreData().getExscore() >= getScoreDataProperty().getRivalScore());

		((PlaySkin)getSkin()).pomyu.PMcharaJudge = judge + 1;
	}

	public GrooveGauge getGauge() {
		return gauge;
	}

	public boolean isNoteEnd() {
		return judge.getPastNotes() == resource.getSongdata().getNotes() && !judge.hasActiveHellLongNoteBody();
	}

	public int getPastNotes() {
		return judge.getPastNotes();
	}

	public int getPlaytime() {
		return playtime;
	}

	/**
	 * 最終playable notesの演奏終了時刻(ms)を取得する
	 * @return 最終playable notes時刻
	 */
	public int getPlayableTime() {
		return Math.max(0, playtime - TIME_MARGIN);
	}

	public Mode getMode() {
		return model.getMode();
	}

	public long getNowQuarterNoteTime() {
		return rhythm != null ? rhythm.getNowQuarterNoteTime() : 0;
	}

	public long getNextConditionalEvalMicroTime() {
		return conditionalController != null ? conditionalController.getNextEvalMicroTime() : Long.MAX_VALUE;
	}

	public void evaluateConditionalBranches(long mtime) {
		if (conditionalController != null) {
			conditionalController.evaluateUpTo(mtime);
			playinfo.conditionalBranches = conditionalController.getSelectedBranches();
		}
	}

	public void onConditionalBranchSwitched(long evalMicroTime) {
		final int newTotalNotes = model.getTotalNotes();
		judge.onConditionalBranchSwitched(model, evalMicroTime);
		if (resource.getSongdata() != null) {
			resource.getSongdata().setNotes(newTotalNotes);
		}
		getScoreDataProperty().update(judge.getScoreData(), judge.getPastNotes());

		final BMSPlayerMode autoplay = resource.getPlayMode();
		final boolean waitAllNotes = resource.getConfig() != null && resource.getConfig().isWaitAllNotesResult();
		final int baseEndTime = (autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY || waitAllNotes)
				? Math.max(model.getLastTime(), model.getLastNoteTime())
				: model.getLastNoteTime();
		playtime = baseEndTime + TIME_MARGIN;

		if (keyinput != null) {
			keyinput.updateLastTime(model.getAllTimeLines());
		}
		if (keysound != null) {
			keysound.updateBGPlay(model, evalMicroTime);
		}
		if (lanerender != null) {
			lanerender.updateModel(model);
		}
		if (bga != null) {
			bga.updateTimeLines(model);
		}
		if (rhythm != null) {
			final long nowPlayMicroTime = timer.isTimerOn(TIMER_PLAY) ? timer.getNowMicroTime(TIMER_PLAY) : evalMicroTime;
			rhythm.updateModel(model, nowPlayMicroTime, practice.getPracticeProperty().freq);
		}
		if (conditionalController != null) {
			playinfo.conditionalBranches = conditionalController.getSelectedBranches();
		}
	}

}
