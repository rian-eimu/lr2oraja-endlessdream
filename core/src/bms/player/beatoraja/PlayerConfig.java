package bms.player.beatoraja;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.text.ParseException;

import bms.player.beatoraja.PlayModeConfig.ControllerConfig;
import bms.player.beatoraja.system.RobustFile;
import bms.player.beatoraja.exceptions.PlayerConfigException;
import bms.player.beatoraja.ir.IRConnectionManager;
import bms.player.beatoraja.pattern.*;
import bms.player.beatoraja.play.GrooveGauge;
import bms.player.beatoraja.select.BarSorter;
import bms.player.beatoraja.skin.SkinType;

import bms.model.Mode;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;
import com.badlogic.gdx.utils.SerializationException;

/**
 * プレイヤー毎の設定項目
 *
 * @author exch
 */
public final class PlayerConfig {
	public static final int MISS_LAYER_DURATION_MIN = 0;
	public static final int MISS_LAYER_DURATION_MAX = 5000;
	public static final int HRAN_THRESHOLD_BPM_MIN = 1;
	public static final int HRAN_THRESHOLD_BPM_MAX = 1000;
	public static final int EXIT_PRESS_DURATION_MIN = 0;
	public static final int EXIT_PRESS_DURATION_MAX = 100000;
	public static final int EXTRA_NOTE_DEPTH_MIN = 0;
	public static final int EXTRA_NOTE_DEPTH_MAX = 100;
	public static final int MAX_REQUEST_COUNT_MIN = 0;
	public static final int MAX_REQUEST_COUNT_MAX = 100;

	private static final long MAX_PLAYER_CONFIG_FILE_SIZE = 1024 * 1024;
	private static final int MAX_PLAYER_NAME_LENGTH = 64;
	private static final int MAX_TARGET_LIST_ENTRIES = 1024;
	private static final int MAX_SKIN_HISTORY_ENTRIES = 1024;
	private static final Logger logger = LoggerFactory.getLogger(PlayerConfig.class);

	/**
	 * 旧コンフィグパス。そのうち削除
	 */
	static final Path configpath_old = Paths.get("config.json");
	/**
	 * コンフィグパス(UTF-8)
	 */
	static final Path configpath = Paths.get("config_player.json");	

	private String id;
    /**
     * プレイヤーネーム
     */
    private String name = "NO NAME";

	/**
	 * ゲージの種類
	 */
	private int gauge = 0;
	/**
	 * 譜面オプション
	 */
	private int random;
	/**
	 * 譜面オプション(2P)
	 */
	private int random2;

	/**
	 * DP用オプション
	 */
	private int doubleoption;
	
	private String chartReplicationMode = "RIVALCHART";

	/**
	 * 旧スコアターゲット (プロファイル共通)。
	 * KEY モード毎に {@link PlayConfig#getTargetid()} で保持するようになったため、
	 * この値は旧 config_player.json からの移行元 (未設定モードの初期値) としてのみ使用する。
	 */
	private String targetid = "MAX";
	
	private String[] targetlist = new String[] {"RATE_A-","RATE_A", "RATE_A+","RATE_AA-","RATE_AA", "RATE_AA+", "RATE_AAA-", "RATE_AAA", "RATE_AAA+", "RATE_MAX-", "MAX"
			,"RANK_NEXT", "IR_NEXT_1", "IR_NEXT_2", "IR_NEXT_3", "IR_NEXT_4", "IR_NEXT_5", "IR_NEXT_10"
			, "IR_RANK_1", "IR_RANK_5", "IR_RANK_10", "IR_RANK_20", "IR_RANK_30", "IR_RANK_40", "IR_RANK_50"
			, "IR_RANKRATE_5", "IR_RANKRATE_10", "IR_RANKRATE_15", "IR_RANKRATE_20", "IR_RANKRATE_25", "IR_RANKRATE_30", "IR_RANKRATE_35", "IR_RANKRATE_40", "IR_RANKRATE_45","IR_RANKRATE_50"
			,"RIVAL_RANK_1","RIVAL_RANK_2","RIVAL_RANK_3","RIVAL_NEXT_1","RIVAL_NEXT_2","RIVAL_NEXT_3"};
	/**
	 * 旧判定タイミング (プロファイル共通)。
	 * KEY モード毎に {@link PlayConfig#getJudgetiming()} で保持するようになったため、
	 * この値は旧 config_player.json からの移行元としてのみ使用する。
	 */
	private int judgetiming = 0;
	
	public static final int JUDGETIMING_MAX = 500;
	public static final int JUDGETIMING_MIN = -500;

	/**
	 * 判定タイミングをPlayerConfigからPlayConfigに移行したか。
	 * 判定タイミングは負の値も有効なため、他の KEY モード毎の設定のような未設定値ではなく、このフラグで移行要否を判定する。
	 */
	private boolean migrationJudgetiming = false;
	
	/**
	 * ディスプレイ表示タイミング自動調整
	 */
	private boolean notesDisplayTimingAutoAdjust = false;

	/** 自動調整の速さ: 約 10 ノーツ分の統計で合わせる */
	public static final int AUTOADJUST_FAST = 0;
	/** 自動調整の速さ: 約 30 ノーツ分（標準） */
	public static final int AUTOADJUST_STANDARD = 1;
	/** 自動調整の速さ: 約 100 ノーツ分 */
	public static final int AUTOADJUST_SLOW = 2;
	/** 自動調整の速さ: 曲の終わりに 1 曲分のずれの中央値でまとめて合わせる */
	public static final int AUTOADJUST_SONG = 3;
	/**
	 * ディスプレイ表示タイミング自動調整の速さ ({@link #AUTOADJUST_FAST} ～ {@link #AUTOADJUST_SONG})
	 */
	private int notesDisplayTimingAutoAdjustSpeed = AUTOADJUST_STANDARD;

    /**
     * 選曲時のモードフィルター
     */
	private Mode mode = null;
	/**
	 * 選曲時のモードフィルター（拡張）
	 */
	private ModeFilter modeFilter = ModeFilter.ALL;
	/**
	 * 選曲時に切り替え可能なMODEフィルター
	 */
	private ModeFilter[] enabledModeFilters = ModeFilter.defaultFilters();
	/**
	 * 指定がない場合のミスレイヤー表示時間(ms)
	 */
	private int misslayerDuration = 500;

	/**
	 * GOOD以上を出した場合にミスレイヤーを即座に非表示にするか
	 */
	private boolean hideMisslayerOnGood = false;

	/**
	 * 難易度フィルター (0:ALL, 1:BEG, 2:NOR, 3:HYP, 4:ANO, 5:INS)
	 */
	private int difficultyFilter = 0;

	/**
	 * 旧LNモード (プロファイル共通)。
	 * LNモードは KEY モード毎に {@link PlayConfig#getLnmode()} で保持するようになったため、
	 * この値は旧 config_player.json からの移行元 (未設定モードの初期値) としてのみ使用する。
	 */
	private int lnmode = 0;
	private boolean forcedcnendings = false;
	/** Force LNMODE: 無効 (譜面側の #LNMODE に従う) */
	public static final int FORCE_LNMODE_OFF = 0;
	/** Force LNMODE: 譜面側の #LNMODE (および bmson の LN 種別) を無視し、常に本体側の LN モードを使用する */
	public static final int FORCE_LNMODE_ALWAYS = 1;
	/**
	 * Force LNMODE: 本体側が CN/HCN のとき、譜面側が指定した LN/HLN だけを本体側の LN モードへ変換する。
	 * 譜面側が CN/HCN (#LNMODE 2/3) を指定している場合は譜面側を尊重する。本体側が LN/HLN のときは何もしない。
	 */
	public static final int FORCE_LNMODE_LN_TO_CN = 2;
	private static final int FORCE_LNMODE_MAX = FORCE_LNMODE_LN_TO_CN;

	/**
	 * Force LNMODE の動作 ({@link #FORCE_LNMODE_OFF} / {@link #FORCE_LNMODE_ALWAYS} / {@link #FORCE_LNMODE_LN_TO_CN})
	 */
	private int forceLnmodeType = FORCE_LNMODE_OFF;
	/** Force LNMODE 有効化に伴うスコアの複写を済ませたか。OFF で起動すると false に戻る */
	private boolean forceLnmodeScoreCopied = false;
	/**
	 * CN/HCNモード時に疑似BSS(スクラッチLN+直後のスクラッチノーツ)をBSSとして、連続したスクラッチLNをMSSとして扱うか
	 */
	private boolean pseudoBssAsBss = false;
	/**
	 * スクロール追加/削除モード
	 */
    private int scrollMode = 0;
    private int scrollSection = 4;
    private double scrollRate = 0.5;
	/**
	 * ロングノート追加/削除モード
	 */
    private int longnoteMode = 0;
    private double longnoteRate = 1.0;
	/**
	 * アシストオプション:カスタムジャッジ
	 */
	private boolean customJudge = false;
	private int keyJudgeWindowRatePerfectGreat = 400;
	private int keyJudgeWindowRateGreat = 400;
	private int keyJudgeWindowRateGood = 100;
	private int scratchJudgeWindowRatePerfectGreat = 400;
	private int scratchJudgeWindowRateGreat = 400;
	private int scratchJudgeWindowRateGood = 100;
	private int longnoteMarginRate = 100;

	/**
	 * 地雷モード
	 */
	private int mineMode = 0;
	/**
	 * アシストオプション:BPMガイド
	 */
	private boolean bpmguide = false;
	/**
	 * アシストオプション:オートスクラッチ
	 */
	private boolean autoscratch = false;

	private int extranoteType = 0;
	private int extranoteDepth = 0;
	private boolean extranoteScratch = false;

	private boolean showjudgearea = false;

	private boolean markprocessednote = false;
	
	/**
	 * DX MODE (Force DX Judge & Gauge, Disable IR)
	 */
	private boolean dxMode = false;

	/**
	 * PMS における Lane Cover 切り替え方法
	 * false: START 2回で切り替え (通常) true: START 1回で切り替え
	 */
	private boolean pmsSwitchLaneCover = false;

	/**
	 * H-RANDOM連打しきい値BPM
	 */
	private int hranThresholdBPM = 120;
	/**
	 * 旧プレイ中のゲージ切替 (プロファイル共通)。
	 * KEY モード毎に {@link PlayConfig#getGaugeAutoShift()} で保持するようになったため、
	 * この値は旧 config_player.json からの移行元 (未設定モードの初期値) としてのみ使用する。
	 */
	private int gaugeAutoShift = GAUGEAUTOSHIFT_NONE;
	/**
	 * 旧GASで遷移可能なゲージの下限 (プロファイル共通)  ASSIST EASY, EASY, NORMALから選択。
	 * KEY モード毎に {@link PlayConfig#getBottomShiftableGauge()} で保持するようになったため、
	 * この値は旧 config_player.json からの移行元 (未設定モードの初期値) としてのみ使用する。
	 */
	private int bottomShiftableGauge = GrooveGauge.ASSISTEASY;

	public static final int GAUGEAUTOSHIFT_NONE = 0;
	public static final int GAUGEAUTOSHIFT_CONTINUE = 1;
	public static final int GAUGEAUTOSHIFT_SURVIVAL_TO_GROOVE = 2;
	public static final int GAUGEAUTOSHIFT_BESTCLEAR = 3;
	public static final int GAUGEAUTOSHIFT_SELECT_TO_UNDER = 4;

	private int autosavereplay[];

	/**
	 * 7to9 スクラッチ鍵盤位置関係 0:OFF 1:SC1KEY2~8 2:SC1KEY3~9 3:SC2KEY3~9 4:SC8KEY1~7 5:SC9KEY1~7 6:SC9KEY2~8
	 */
	private int sevenToNinePattern = 0;

	/**
	 * 7to9 スクラッチ処理タイプ 0:そのまま 1:連打回避 2:交互
	 */
	private int sevenToNineType = 0;

	/**
	 * START+SELECTを押すと終了するまでの時間
	 */
	private int exitPressDuration = 1000;

	/**
	 * Guide SE
	 */
	private boolean isGuideSE = false;
	/** LN ガイド SE を終点ではなく始点で鳴らすか */
	private boolean guideSEAtLNStart = false;

	/**
	 * Window Hold
	 */
	private boolean isWindowHold = false;
	
	/**
	 * Enable folder random select bar
	 */
	private boolean isRandomSelect = false;

	private SkinConfig[] skin = new SkinConfig[SkinType.getMaxSkinTypeID() + 1];
	private SkinConfig[] skinHistory;

	private PlayModeConfig mode5 = new PlayModeConfig(Mode.BEAT_5K);

	private PlayModeConfig mode7 = new PlayModeConfig(Mode.BEAT_7K);

	private PlayModeConfig mode10 = new PlayModeConfig(Mode.BEAT_10K);

	private PlayModeConfig mode14 = new PlayModeConfig(Mode.BEAT_14K);

	private PlayModeConfig mode9 = new PlayModeConfig(Mode.POPN_9K);

	private PlayModeConfig mode24 = new PlayModeConfig(Mode.KEYBOARD_24K);

	private PlayModeConfig mode24double = new PlayModeConfig(Mode.KEYBOARD_24K_DOUBLE);
	/**
	 * HIDDENノートを表示するかどうか
	 */
	private boolean showhiddennote = false;
	/**
	 * 通過ノートを表示するかどうか
	 */
	private boolean showpastnote = false;
	/**
	 * 判定ラインへのノーツ滞留をするかどうか
	 */
	private boolean noteretention = true;
	
	/**
	 * チャートプレビューを使用するかどうか
	 */
	private boolean chartPreview = true;
	
	/**
	 * 選択中の選曲時ソート
	 */
	private int sort;
	/**
	 * 選択中の選曲時ソート
	 */
	private String sortid;

	/**
	 * Sort choices in cycling order. Numeric skin IDs remain unchanged.
	 */
	private BarSorter[] enabledBarSorters = BarSorter.defaultSorter.clone();

	/**
	 * 選曲時でのキー入力方式
	 */
	private int musicselectinput = 0;

	private IRConfig[] irconfig;
	
	private String twitterConsumerKey;

	private String twitterConsumerSecret;

	private String twitterAccessToken;

	private String twitterAccessTokenSecret;

	// -- Stream
	private boolean enableRequest = false;
	private boolean notifyRequest = false;
	private int maxRequestCount = 30;

	public PlayerConfig() {
		// コンストラクタ時点では LN モードの移行を行わない。
		// Json 読み込みはコンストラクタ後にフィールドを上書きするため、ここで移行すると
		// 旧 lnmode を読み込む前の既定値 (0) で確定してしまう。
		validate(false);
	}

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

	public int getGauge() {
		return gauge;
	}

	public void setGauge(int gauge) {
		this.gauge = gauge;
	}

	public int getRandom() {
		return random;
	}

	public void setRandom(int random) {
		this.random = random;
	}

	public int getJudgetiming() {
		return judgetiming;
	}

	public void setJudgetiming(int judgetiming) {
		this.judgetiming = judgetiming;
	}

	public boolean isNotesDisplayTimingAutoAdjust() {
		return notesDisplayTimingAutoAdjust;
	}

	public void setNotesDisplayTimingAutoAdjust(boolean notesDisplayTimingAutoAdjust) {
		this.notesDisplayTimingAutoAdjust = notesDisplayTimingAutoAdjust;
	}

	public int getNotesDisplayTimingAutoAdjustSpeed() {
		return notesDisplayTimingAutoAdjustSpeed;
	}

	public void setNotesDisplayTimingAutoAdjustSpeed(int speed) {
		this.notesDisplayTimingAutoAdjustSpeed = MathUtils.clamp(speed, AUTOADJUST_FAST, AUTOADJUST_SONG);
	}

	/**
	 * 自動調整の設定を 1 つの値で返す。0 は OFF、1 から 4 は速い・標準・ゆっくり・曲の終わりにまとめて。
	 */
	public int getNotesDisplayTimingAutoAdjustMode() {
		return notesDisplayTimingAutoAdjust ? notesDisplayTimingAutoAdjustSpeed + 1 : 0;
	}

	/** @see #getNotesDisplayTimingAutoAdjustMode() */
	public void setNotesDisplayTimingAutoAdjustMode(int mode) {
		notesDisplayTimingAutoAdjust = mode > 0;
		if (mode > 0) {
			setNotesDisplayTimingAutoAdjustSpeed(mode - 1);
		}
	}

	public boolean isBpmguide() {
		return bpmguide;
	}

	public void setBpmguide(boolean bpmguide) {
		this.bpmguide = bpmguide;
	}

	public boolean isAutoscratch() {
		return autoscratch;
	}

	public void setAutoscratch(boolean autoscratch) {
		this.autoscratch = autoscratch;
	}

	/**
	 * 指定モードのゲージオートシフトを返す
	 *
	 * @param mode 譜面のモード (null の場合は BEAT_7K)
	 * @return ゲージオートシフト ({@link #GAUGEAUTOSHIFT_NONE} 等)
	 */
	public int getGaugeAutoShift(Mode mode) {
		PlayConfig pc = getModePlayConfig(mode);
		return pc.isGaugeAutoShiftSet() ? pc.getGaugeAutoShift()
				: MathUtils.clamp(gaugeAutoShift, GAUGEAUTOSHIFT_NONE, GAUGEAUTOSHIFT_SELECT_TO_UNDER);
	}

	public void setGaugeAutoShift(Mode mode, int gaugeAutoShift) {
		getModePlayConfig(mode).setGaugeAutoShift(gaugeAutoShift);
	}

	/**
	 * 指定モードのゲージオートシフトで遷移可能なゲージの下限を返す
	 *
	 * @param mode 譜面のモード (null の場合は BEAT_7K)
	 * @return ゲージ下限 (ASSIST EASY, EASY, NORMAL)
	 */
	public int getBottomShiftableGauge(Mode mode) {
		PlayConfig pc = getModePlayConfig(mode);
		return pc.isBottomShiftableGaugeSet() ? pc.getBottomShiftableGauge()
				: MathUtils.clamp(bottomShiftableGauge, GrooveGauge.ASSISTEASY, GrooveGauge.NORMAL);
	}

	public void setBottomShiftableGauge(Mode mode, int bottomShiftableGauge) {
		getModePlayConfig(mode).setBottomShiftableGauge(bottomShiftableGauge);
	}

	/**
	 * 指定モードのターゲットスコアIDを返す
	 *
	 * @param mode 譜面のモード (null の場合は BEAT_7K)
	 * @return ターゲットスコアID
	 */
	public String getTargetid(Mode mode) {
		PlayConfig pc = getModePlayConfig(mode);
		return pc.isTargetidSet() ? pc.getTargetid() : (targetid != null && !targetid.isBlank() ? targetid : "MAX");
	}

	public void setTargetid(Mode mode, String targetid) {
		getModePlayConfig(mode).setTargetid(targetid);
	}

	/**
	 * 指定モードの LN モードを返す
	 *
	 * @param mode 譜面のモード (null の場合は BEAT_7K)
	 * @return LN モード (0:LN, 1:CN, 2:HCN, 3:HLN)
	 */
	public int getLnmode(Mode mode) {
		PlayConfig pc = getModePlayConfig(mode);
		return pc != null && pc.isLnmodeSet() ? pc.getLnmode() : MathUtils.clamp(lnmode, 0, PlayConfig.LNMODE_MAX);
	}

	/**
	 * 指定モードIDの LN モードを返す
	 *
	 * @param modeId モードID ({@link Mode#id}、{@link bms.player.beatoraja.song.SongData#getMode()})
	 * @return LN モード (0:LN, 1:CN, 2:HCN, 3:HLN)
	 */
	public int getLnmode(int modeId) {
		return getLnmode(toConfigMode(modeId));
	}

	/**
	 * 指定モードの LN モードを設定する
	 *
	 * @param mode 譜面のモード (null の場合は BEAT_7K)
	 * @param lnmode LN モード (0:LN, 1:CN, 2:HCN, 3:HLN)
	 */
	public void setLnmode(Mode mode, int lnmode) {
		PlayConfig pc = getModePlayConfig(mode);
		if (pc != null) {
			pc.setLnmode(lnmode);
		}
	}

	public void setLnmode(int modeId, int lnmode) {
		setLnmode(toConfigMode(modeId), lnmode);
	}

	/**
	 * コースの LN モードを返す。コース内でモードが混在する場合は 1 曲目のモードの値を使用する。
	 *
	 * @param songs コースの楽曲
	 * @return LN モード
	 */
	public int getCourseLnmode(bms.player.beatoraja.song.SongData[] songs) {
		return songs != null && songs.length > 0 && songs[0] != null ? getLnmode(songs[0].getMode()) : getLnmode(Mode.BEAT_7K);
	}

	/**
	 * KEY モード毎の設定 (LN モード・ターゲットスコア・ゲージオートシフト等) を保持する PlayConfig を返す。
	 * POPN_5K と POPN_9K はモードID (9) が同じで選曲画面 (SongData) から区別できないため、
	 * POPN_9K (mode9) の値を共有する。それ以外は {@link #getPlayConfig(Mode)} と同じ。
	 */
	private PlayConfig getModePlayConfig(Mode mode) {
		return getPlayConfig(mode == Mode.POPN_5K ? Mode.POPN_9K : mode).getPlayconfig();
	}

	private static Mode toConfigMode(int modeId) {
		for (Mode m : Mode.values()) {
			if (m.id == modeId) {
				return m == Mode.POPN_5K ? Mode.POPN_9K : m;
			}
		}
		return Mode.BEAT_7K;
	}

	/**
	 * 旧 lnmode (プロファイル共通) しか持たない設定から、各モードの LN モードへ値を引き継ぐ
	 */
	private void migrateLnmode() {
		for (Mode m : Mode.values()) {
			PlayConfig pc = getModePlayConfig(m);
			if (pc != null && !pc.isLnmodeSet()) {
				pc.setLnmode(lnmode);
			}
		}
	}

	/**
	 * 旧判定タイミング・ターゲットスコア・ゲージオートシフト・ゲージ下限 (プロファイル共通) しか持たない設定から、
	 * 各モードの設定へ値を引き継ぐ
	 */
	private void migrateModeOptions() {
		final boolean migrateJudgetiming = !migrationJudgetiming;
		for (Mode m : Mode.values()) {
			PlayConfig pc = getModePlayConfig(m);
			if (migrateJudgetiming) {
				pc.setJudgetiming(judgetiming);
			}
			if (!pc.isTargetidSet()) {
				pc.setTargetid(targetid);
			}
			if (!pc.isGaugeAutoShiftSet()) {
				pc.setGaugeAutoShift(gaugeAutoShift);
			}
			if (!pc.isBottomShiftableGaugeSet()) {
				pc.setBottomShiftableGauge(bottomShiftableGauge);
			}
		}
		migrationJudgetiming = true;
	}

	public int getRandom2() {
		return random2;
	}

	public void setRandom2(int random2) {
		this.random2 = random2;
	}

	public int getDoubleoption() {
		return doubleoption;
	}

	public void setDoubleoption(int doubleoption) {
		this.doubleoption = doubleoption;
	}

	public int getExtranoteDepth() {
		return extranoteDepth;
	}

	public void setExtranoteDepth(int extranoteDepth) {
		this.extranoteDepth = extranoteDepth;
	}

	public int getExtranoteType() {
		return extranoteType;
	}

	public void setExtranoteType(int extranoteType) {
		this.extranoteType = extranoteType;
	}

	public boolean isExtranoteScratch() {
		return extranoteScratch;
	}

	public void setExtranoteScratch(boolean extranoteScratch) {
		this.extranoteScratch = extranoteScratch;
	}

	public boolean isShowjudgearea() {
		return showjudgearea;
	}

	public void setShowjudgearea(boolean showjudgearea) {
		this.showjudgearea = showjudgearea;
	}

	public boolean isMarkprocessednote() {
		return markprocessednote;
	}

	public void setMarkprocessednote(boolean markprocessednote) {
		this.markprocessednote = markprocessednote;
	}

	public boolean isDxMode() {
		return dxMode;
	}

	public void setDxMode(boolean dxMode) {
		this.dxMode = dxMode;
	}

	public boolean isPmsSwitchLaneCover() {
		return pmsSwitchLaneCover;
	}

	public void setPmsSwitchLaneCover(boolean pmsSwitchLaneCover) {
		this.pmsSwitchLaneCover = pmsSwitchLaneCover;
	}

	// PmsSwitchLaneCoverはPMSに限り有効とするため、呼び出す場合はモードの判定を伴うようにする。
	public boolean isPmsSwitchLaneCoverWithMode(Mode modeId) {
		return (pmsSwitchLaneCover && (modeId == Mode.POPN_5K || modeId == Mode.POPN_9K) ? true : false);
	}

	public PlayModeConfig getPlayConfig(Mode modeId) {
		switch (modeId != null ? modeId : Mode.BEAT_7K) {
		case BEAT_5K:
			return getMode5();
		case BEAT_7K:
			return getMode7();
		case BEAT_10K:
			return getMode10();
		case BEAT_14K:
			return getMode14();
		case POPN_9K:
			return getMode9();
		case KEYBOARD_24K:
			return getMode24();
		case KEYBOARD_24K_DOUBLE:
			return getMode24double();
		default:
			return getMode7();
		}
	}

	public PlayModeConfig getPlayConfig(int modeId) {
		switch (modeId) {
		case 7:
			return getMode7();
		case 5:
			return getMode5();
		case 14:
			return getMode14();
		case 10:
			return getMode10();
		case 9:
			return getMode9();
		case 25:
			return getMode24();
		case 50:
			return getMode24double();
		default:
			return getMode7();
		}
	}

	public PlayModeConfig getMode5() {
		if (mode5 == null) {
			mode5 = new PlayModeConfig(Mode.BEAT_5K);
		}
		return mode5;
	}

	public void setMode5(PlayModeConfig mode5) {
		this.mode5 = mode5;
	}

	public PlayModeConfig getMode7() {
		if (mode7 == null) {
			mode7 = new PlayModeConfig(Mode.BEAT_7K);
		}
		return mode7;
	}

	public void setMode7(PlayModeConfig mode7) {
		this.mode7 = mode7;
	}

	public PlayModeConfig getMode10() {
		if(mode10 == null || mode10.getController() == null || mode10.getController().length < 2) {
			mode10 = new PlayModeConfig(Mode.BEAT_10K);
			logger.warn("mode10のPlayConfigを再構成");
		}
		return mode10;
	}

	public void setMode10(PlayModeConfig mode10) {
		this.mode10 = mode10;
	}

	public PlayModeConfig getMode14() {
		if(mode14 == null || mode14.getController() == null || mode14.getController().length < 2) {
			mode14 = new PlayModeConfig(Mode.BEAT_14K);
			logger.warn("mode14のPlayConfigを再構成");
		}
		return mode14;
	}

	public void setMode14(PlayModeConfig mode14) {
		this.mode14 = mode14;
	}

	public PlayModeConfig getMode9() {
		if (mode9 == null) {
			mode9 = new PlayModeConfig(Mode.POPN_9K);
		} else if (mode9.getController() == null || mode9.getController().length < 2) {
			ControllerConfig[] oldControllers = mode9.getController();
			ControllerConfig[] newControllers = new ControllerConfig[2];
			newControllers[0] = (oldControllers != null && oldControllers.length > 0) ? oldControllers[0] : new ControllerConfig(Mode.POPN_9K, 0, false);
			newControllers[1] = new ControllerConfig(Mode.POPN_9K, 1, false);
			mode9.setController(newControllers);
			logger.warn("mode9のControllerを拡張");
		}
		return mode9;
	}

	public void setMode9(PlayModeConfig mode9) {
		this.mode9 = mode9;
	}

	public PlayModeConfig getMode24() {
		if (mode24 == null) {
			mode24 = new PlayModeConfig(Mode.KEYBOARD_24K);
		}
		return mode24;
	}

	public void setMode24(PlayModeConfig mode24) {
		this.mode24 = mode24;
	}

	public PlayModeConfig getMode24double() {
		if(mode24double == null || mode24double.getController() == null || mode24double.getController().length < 2) {
			mode24double = new PlayModeConfig(Mode.KEYBOARD_24K_DOUBLE);
			logger.warn("mode24doubleのPlayConfigを再構成");
		}
		return mode24double;
	}

	public void setMode24double(PlayModeConfig mode24double) {
		this.mode24double = mode24double;
	}

	public void setMode(Mode m)  {
		this.mode = m;
		this.modeFilter = ModeFilter.fromMode(m);
	}

	public Mode getMode()  {
		if (modeFilter != null) {
			return modeFilter.defaultMode;
		}
		return mode;
	}

	public ModeFilter getModeFilter() {
		if (modeFilter == null) {
			modeFilter = ModeFilter.fromMode(mode);
		}
		return modeFilter;
	}

	public void setModeFilter(ModeFilter modeFilter) {
		this.modeFilter = modeFilter != null ? modeFilter : ModeFilter.ALL;
		this.mode = this.modeFilter.defaultMode;
	}

	public ModeFilter[] getEnabledModeFilters() {
		return enabledModeFilters.clone();
	}

	public void setEnabledModeFilters(ModeFilter[] enabledModeFilters) {
		this.enabledModeFilters = sanitizeModeFilters(enabledModeFilters);
	}

	public boolean isModeFilterEnabled(ModeFilter filter) {
		for (ModeFilter enabledFilter : enabledModeFilters) {
			if (enabledFilter == filter) {
				return true;
			}
		}
		return false;
	}
	
	public int getSort() {
		return this.sort ;
	}

	public void setSort(int sort) {
		this.sort = sort;
	}

	public String getSortid() {
		return sortid;
	}

	public void setSortid(String sortid) {
		this.sortid = sortid;
	}

	public BarSorter[] getEnabledBarSorters() {
		return enabledBarSorters.clone();
	}

	public void setEnabledBarSorters(BarSorter[] sorters) {
		enabledBarSorters = sanitizeBarSorters(sorters);
	}

	public void cycleBarSorter(int direction) {
		int index = -1;
		for (int i = 0; i < enabledBarSorters.length; i++) {
			if (enabledBarSorters[i].name().equals(sortid)) {
				index = i;
				break;
			}
		}
		int next = index < 0 ? (direction >= 0 ? 0 : enabledBarSorters.length - 1)
				: Math.floorMod(index + (direction >= 0 ? 1 : -1), enabledBarSorters.length);
		BarSorter selected = enabledBarSorters[next];
		sortid = selected.name();
		// Keep the legacy eight-choice numeric property independent of array order.
		for (int i = 0; i < BarSorter.defaultSorter.length; i++) {
			if (BarSorter.defaultSorter[i] == selected) {
				sort = i;
				break;
			}
		}
	}

	public int getDifficultyFilter() {
		return difficultyFilter;
	}

	public void setDifficultyFilter(int difficultyFilter) {
		this.difficultyFilter = difficultyFilter;
	}


	public int getMusicselectinput() {
		return musicselectinput;
	}

	public void setMusicselectinput(int musicselectinput) {
		this.musicselectinput = musicselectinput;
	}

	public SkinConfig[] getSkin() {
		if(skin == null || skin.length != SkinType.getMaxSkinTypeID() + 1) {
			if (skin == null) {
				skin = new SkinConfig[SkinType.getMaxSkinTypeID() + 1];
			} else {
				skin = Arrays.copyOf(skin, SkinType.getMaxSkinTypeID() + 1);
			}
			for (int i = 0; i < skin.length; i++) {
				if (skin[i] == null || !skin[i].validate()) {
					skin[i] = getDefaultSkinConfig(i);
				}
			}
			logger.warn("skinを再構成");
		}
		return skin;
	}

	public void setSkin(SkinConfig[] skin) {
		this.skin = skin;
	}

	public SkinConfig[] getSkinHistory() {
		return skinHistory;
	}

	public void setSkinHistory(SkinConfig[] skinHistory) {
		this.skinHistory = skinHistory;
	}

	public IRConfig[] getIrconfig() {
		return irconfig;
	}

	public void setIrconfig(IRConfig[] irconfig) {
		this.irconfig = irconfig;
	}

	public String[] getTargetlist() {
		return targetlist;
	}

	public void setTargetlist(String[] targetlist) {
		this.targetlist = targetlist;
	}

	public int getMisslayerDuration() {
		if(misslayerDuration < 0) {
			misslayerDuration = 0;
		}
		return misslayerDuration;
	}

	public void setMisslayerDuration(int misslayerTime) {
		this.misslayerDuration = misslayerTime;
	}

	public boolean isHideMisslayerOnGood() {
		return hideMisslayerOnGood;
	}

	public void setHideMisslayerOnGood(boolean hideMisslayerOnGood) {
		this.hideMisslayerOnGood = hideMisslayerOnGood;
	}

	public boolean isCustomJudge() {
		return customJudge;
	}

	public void setCustomJudge(boolean customJudge) {
		this.customJudge = customJudge;
	}

	public int getKeyJudgeWindowRatePerfectGreat() {
		return keyJudgeWindowRatePerfectGreat;
	}

	public void setKeyJudgeWindowRatePerfectGreat(int judgeWindowRatePerfectGreat) {
		this.keyJudgeWindowRatePerfectGreat = judgeWindowRatePerfectGreat;
	}

	public int getKeyJudgeWindowRateGreat() {
		return keyJudgeWindowRateGreat;
	}

	public void setKeyJudgeWindowRateGreat(int judgeWindowRateGreat) {
		this.keyJudgeWindowRateGreat = judgeWindowRateGreat;
	}

	public int getKeyJudgeWindowRateGood() {
		return keyJudgeWindowRateGood;
	}

	public void setKeyJudgeWindowRateGood(int judgeWindowRateGood) {
		this.keyJudgeWindowRateGood = judgeWindowRateGood;
	}

	public int getScratchJudgeWindowRatePerfectGreat() {
		return scratchJudgeWindowRatePerfectGreat;
	}

	public void setScratchJudgeWindowRatePerfectGreat(int judgeWindowRatePerfectGreat) {
		this.scratchJudgeWindowRatePerfectGreat = judgeWindowRatePerfectGreat;
	}

	public int getScratchJudgeWindowRateGreat() {
		return scratchJudgeWindowRateGreat;
	}

	public void setScratchJudgeWindowRateGreat(int judgeWindowRateGreat) {
		this.scratchJudgeWindowRateGreat = judgeWindowRateGreat;
	}

	public int getScratchJudgeWindowRateGood() {
		return scratchJudgeWindowRateGood;
	}

	public void setScratchJudgeWindowRateGood(int judgeWindowRateGood) {
		this.scratchJudgeWindowRateGood = judgeWindowRateGood;
	}

	public int getLongnoteMarginRate() {
		return longnoteMarginRate;
	}

	public void setLongnoteMarginRate(int longnoteMarginRate) {
		this.longnoteMarginRate = longnoteMarginRate;
	}

	public int getHranThresholdBPM() {
		return hranThresholdBPM;
	}

	public void setHranThresholdBPM(int hranThresholdBPM) {
		this.hranThresholdBPM = hranThresholdBPM;
	}

	public int getSevenToNinePattern() {
		return sevenToNinePattern;
	}

	public void setSevenToNinePattern(int sevenToNinePattern) {
		this.sevenToNinePattern = sevenToNinePattern;
	}

	public int getSevenToNineType() {
		return sevenToNineType;
	}

	public void setSevenToNineType(int sevenToNineType) {
		this.sevenToNineType = sevenToNineType;
	}

	public int getExitPressDuration() {
		return exitPressDuration;
	}

	public void setExitPressDuration(int exitPressDuration) {
		this.exitPressDuration = exitPressDuration;
	}

	public boolean isGuideSE() {
		return isGuideSE;
	}

	public void setGuideSE(boolean isGuideSE) {
		this.isGuideSE = isGuideSE;
	}

	public boolean isGuideSEAtLNStart() {
		return guideSEAtLNStart;
	}

	public void setGuideSEAtLNStart(boolean guideSEAtLNStart) {
		this.guideSEAtLNStart = guideSEAtLNStart;
	}

	public boolean isWindowHold() {
		return isWindowHold;
	}

	public void setWindowHold(boolean isWindowHold) {
		this.isWindowHold = isWindowHold;
	}
	
	public boolean isRandomSelect() {
		return isRandomSelect;
	}
	
	public void setRandomSelect(boolean isRandomSelect) {
		this.isRandomSelect = isRandomSelect;
	}

	public boolean isChartPreview() {
		return chartPreview;
	}

	public void setChartPreview(boolean chartPreview) {
		this.chartPreview = chartPreview;
	}

	public String getId() {
		return id;
	}

	public void setId(String id) {
		this.id = id;
	}

	public void setAutoSaveReplay(int autoSaveReplay[]){
		this.autosavereplay = autoSaveReplay;
	}

	public int[] getAutoSaveReplay(){
		return autosavereplay;
	}

	public boolean isShowhiddennote() {
		return showhiddennote;
	}

	public void setShowhiddennote(boolean showhiddennote) {
		this.showhiddennote = showhiddennote;
	}

	public boolean isForcedCNEndings() {
		return forcedcnendings;
	}

	public void setForcedCNEndings(boolean forcedcnendings) {
		this.forcedcnendings = forcedcnendings;
	}

	public int getForceLnmode() {
		return forceLnmodeType;
	}

	public void setForceLnmode(int forceLnmode) {
		this.forceLnmodeType = MathUtils.clamp(forceLnmode, FORCE_LNMODE_OFF, FORCE_LNMODE_MAX);
	}

	public boolean isForceLnmodeScoreCopied() {
		return forceLnmodeScoreCopied;
	}

	public void setForceLnmodeScoreCopied(boolean forceLnmodeScoreCopied) {
		this.forceLnmodeScoreCopied = forceLnmodeScoreCopied;
	}

	public boolean isPseudoBssAsBss() {
		return pseudoBssAsBss;
	}

	public void setPseudoBssAsBss(boolean pseudoBssAsBss) {
		this.pseudoBssAsBss = pseudoBssAsBss;
	}

	public boolean isShowpastnote() {
		return showpastnote;
	}

	public void setShowpastnote(boolean showpastnote) {
		this.showpastnote = showpastnote;
	}

	public boolean isNoteretention() {
		return noteretention;
	}

	public void setNoteretention(boolean noteretention) {
		this.noteretention = noteretention;
	}

	public String getTwitterConsumerKey() {
		return twitterConsumerKey;
	}

	public void setTwitterConsumerKey(String twitterConsumerKey) {
		this.twitterConsumerKey = twitterConsumerKey;
	}

	public String getTwitterConsumerSecret() {
		return twitterConsumerSecret;
	}

	public void setTwitterConsumerSecret(String twitterConsumerSecret) {
		this.twitterConsumerSecret = twitterConsumerSecret;
	}

	public String getTwitterAccessToken() {
		return twitterAccessToken;
	}

	public void setTwitterAccessToken(String twitterAccessToken) {
		this.twitterAccessToken = twitterAccessToken;
	}

	public String getTwitterAccessTokenSecret() {
		return twitterAccessTokenSecret;
	}

	public void setTwitterAccessTokenSecret(String twitterAccessTokenSecret) {
		this.twitterAccessTokenSecret = twitterAccessTokenSecret;
	}
	
	// --Stream
	public boolean getRequestEnable() {
        return enableRequest;
    }

	public boolean getRequestNotify() {
        return notifyRequest;
    }

    public void setRequestEnable(boolean requestEnable) {
        this.enableRequest = requestEnable;
    }

    public void setRequestNotify(boolean notifyEnable) {
        this.notifyRequest = notifyEnable;
    }

    public int getMaxRequestCount() {
        return maxRequestCount;
    }

    public void setMaxRequestCount(int maxRequestCount) {
        this.maxRequestCount = maxRequestCount;
    }

	public void validate() {
		validate(true);
	}

	private void validate(boolean migrateLnmode) {
		notesDisplayTimingAutoAdjustSpeed = MathUtils.clamp(notesDisplayTimingAutoAdjustSpeed, AUTOADJUST_FAST, AUTOADJUST_SONG);
		if(skin == null) {
			skin = new SkinConfig[SkinType.getMaxSkinTypeID() + 1];
		}
		if(skinHistory == null) {
			skinHistory = new SkinConfig[0];
		}
		if(skin.length != SkinType.getMaxSkinTypeID() + 1) {
			skin = Arrays.copyOf(skin, SkinType.getMaxSkinTypeID() + 1);
		}
		for(int i = 0;i < skin.length;i++) {
			if(skin[i] == null || !skin[i].validate()) {
				skin[i] = getDefaultSkinConfig(i);
			}
		}
		if (skinHistory.length > MAX_SKIN_HISTORY_ENTRIES) {
			skinHistory = Arrays.copyOf(skinHistory, MAX_SKIN_HISTORY_ENTRIES);
		}
		skinHistory = Validatable.removeInvalidElements(skinHistory);

		if(mode5 == null) {
			mode5 = new PlayModeConfig(Mode.BEAT_5K);
		}

		if(mode7 == null) {
			mode7 = new PlayModeConfig(Mode.BEAT_7K);
		}
		if(mode14 == null) {
			mode14 = new PlayModeConfig(Mode.BEAT_14K);
		}
		if(mode10 == null) {
			mode10 = new PlayModeConfig(Mode.BEAT_10K);
		}
		if(mode9 == null) {
			mode9 = new PlayModeConfig(Mode.POPN_9K);
		}
		if(mode24 == null) {
			mode24 = new PlayModeConfig(Mode.KEYBOARD_24K);
		}
		if(mode24double == null) {
			mode24double = new PlayModeConfig(Mode.KEYBOARD_24K_DOUBLE);
		}
		mode5.validate(Mode.BEAT_5K);
		mode7.validate(Mode.BEAT_7K);
		mode10.validate(Mode.BEAT_10K);
		mode14.validate(Mode.BEAT_14K);
		mode9.validate(Mode.POPN_9K);
		mode24.validate(Mode.KEYBOARD_24K);
		mode24double.validate(Mode.KEYBOARD_24K_DOUBLE);

		sort = MathUtils.clamp(sort, 0 , BarSorter.defaultSorter.length - 1);
		enabledBarSorters = sanitizeBarSorters(enabledBarSorters);
		if(!isKnownBarSorter(sortid)) {
			sortid = BarSorter.defaultSorter[sort].name();
		}
		if (modeFilter == null) {
			setMode(mode);
		} else {
			setModeFilter(modeFilter);
		}
		enabledModeFilters = sanitizeModeFilters(enabledModeFilters);

		gauge = MathUtils.clamp(gauge, 0, 5);
		gaugeAutoShift = MathUtils.clamp(gaugeAutoShift, GAUGEAUTOSHIFT_NONE, GAUGEAUTOSHIFT_SELECT_TO_UNDER);
		bottomShiftableGauge = MathUtils.clamp(bottomShiftableGauge, GrooveGauge.ASSISTEASY, GrooveGauge.NORMAL);
		random = MathUtils.clamp(random, 0, 9);
		random2 = MathUtils.clamp(random2, 0, 9);
		doubleoption = MathUtils.clamp(doubleoption, 0, 3);
		name = sanitizePlayerName(name);
		chartReplicationMode = chartReplicationMode != null && !chartReplicationMode.isBlank() ? chartReplicationMode : "NONE";
		targetid = targetid != null && !targetid.isBlank() ? targetid : "MAX";
		targetlist = sanitizeTargetList(targetlist);
		judgetiming = MathUtils.clamp(judgetiming, JUDGETIMING_MIN, JUDGETIMING_MAX);
		misslayerDuration = MathUtils.clamp(misslayerDuration, MISS_LAYER_DURATION_MIN, MISS_LAYER_DURATION_MAX);
		musicselectinput = MathUtils.clamp(musicselectinput, 0, 2);
		lnmode = MathUtils.clamp(lnmode, 0, PlayConfig.LNMODE_MAX);
		forceLnmodeType = MathUtils.clamp(forceLnmodeType, FORCE_LNMODE_OFF, FORCE_LNMODE_MAX);
		if (migrateLnmode) {
			migrateLnmode();
			migrateModeOptions();
		}
		keyJudgeWindowRatePerfectGreat = MathUtils.clamp(keyJudgeWindowRatePerfectGreat, 25, 400);
		keyJudgeWindowRateGreat = MathUtils.clamp(keyJudgeWindowRateGreat, 0, 400);
		keyJudgeWindowRateGood = MathUtils.clamp(keyJudgeWindowRateGood, 0, 400);
		scratchJudgeWindowRatePerfectGreat = MathUtils.clamp(scratchJudgeWindowRatePerfectGreat, 25, 400);
		scratchJudgeWindowRateGreat = MathUtils.clamp(scratchJudgeWindowRateGreat, 0, 400);
		scratchJudgeWindowRateGood = MathUtils.clamp(scratchJudgeWindowRateGood, 0, 400);
		longnoteMarginRate = MathUtils.clamp(longnoteMarginRate, 0, 400);
		hranThresholdBPM = MathUtils.clamp(hranThresholdBPM, HRAN_THRESHOLD_BPM_MIN, HRAN_THRESHOLD_BPM_MAX);
		
		if(autosavereplay == null) {
			autosavereplay = new int[4];
		}
		if(autosavereplay.length != 4) {
			autosavereplay = Arrays.copyOf(autosavereplay, 4);
		}
		sevenToNinePattern = MathUtils.clamp(sevenToNinePattern, 0, 6);
		sevenToNineType = MathUtils.clamp(sevenToNineType, 0, 2);
		exitPressDuration = MathUtils.clamp(exitPressDuration, EXIT_PRESS_DURATION_MIN, EXIT_PRESS_DURATION_MAX);

		scrollMode = MathUtils.clamp(scrollMode, 0, ScrollSpeedModifier.Mode.values().length);
		scrollSection = MathUtils.clamp(scrollSection, 1, 1024);
		scrollRate = clampFinite(scrollRate, 0, 1.0, 0.5);
		longnoteMode = MathUtils.clamp(longnoteMode, 0, LongNoteModifier.Mode.values().length);
		longnoteRate = clampFinite(longnoteRate, 0.0, 1.0, 1.0);
		mineMode = MathUtils.clamp(mineMode, 0, MineNoteModifier.Mode.values().length);
		extranoteDepth = MathUtils.clamp(extranoteDepth, EXTRA_NOTE_DEPTH_MIN, EXTRA_NOTE_DEPTH_MAX);

		if(irconfig == null || irconfig.length == 0) {
			String[] irnames = IRConnectionManager.getAllAvailableIRConnectionName();
			irconfig = new IRConfig[irnames.length];
			for(int i = 0;i < irnames.length;i++) {
				irconfig[i] = new IRConfig();
				irconfig[i].setIrname(irnames[i]);
			}
		}
		
		for(int i = 0;i < irconfig.length;i++) {
			if(irconfig[i] == null || irconfig[i].getIrname() == null) {
				continue;
			}
			for(int j = i + 1;j < irconfig.length;j++) {
				if(irconfig[j] != null && irconfig[i].getIrname().equals(irconfig[j].getIrname())) {
					irconfig[j].setIrname(null);
				}				
			}
		}
		irconfig = Validatable.removeInvalidElements(irconfig);

		// --Stream
		maxRequestCount = MathUtils.clamp(maxRequestCount, MAX_REQUEST_COUNT_MIN, MAX_REQUEST_COUNT_MAX);
	}

	private static BarSorter[] sanitizeBarSorters(BarSorter[] sorters) {
		if (sorters == null || sorters.length == 0) {
			return BarSorter.defaultSorter.clone();
		}
		Set<BarSorter> uniqueSorters = new LinkedHashSet<>();
		for (BarSorter sorter : sorters) {
			if (sorter != null) {
				uniqueSorters.add(sorter);
			}
		}
		return uniqueSorters.isEmpty() ? BarSorter.defaultSorter.clone() : uniqueSorters.toArray(BarSorter[]::new);
	}

	private static ModeFilter[] sanitizeModeFilters(ModeFilter[] filters) {
		if (filters == null || filters.length == 0) {
			return ModeFilter.defaultFilters();
		}
		EnumSet<ModeFilter> uniqueFilters = EnumSet.noneOf(ModeFilter.class);
		for (ModeFilter filter : filters) {
			if (filter != null) {
				uniqueFilters.add(filter);
			}
		}
		return uniqueFilters.isEmpty() ? ModeFilter.defaultFilters() : uniqueFilters.toArray(ModeFilter[]::new);
	}

	private static boolean isKnownBarSorter(String sorterName) {
		if (sorterName == null) {
			return false;
		}
		for (BarSorter sorter : BarSorter.allSorter) {
			if (sorter.name().equals(sorterName)) {
				return true;
			}
		}
		return false;
	}

	private static String sanitizePlayerName(String value) {
		if (value == null || value.isBlank()) {
			return "NO NAME";
		}
		return value.substring(0, Math.min(value.length(), MAX_PLAYER_NAME_LENGTH));
	}

	private static SkinConfig getDefaultSkinConfig(int skinTypeId) {
		SkinConfig defaultConfig = SkinConfig.getDefault(skinTypeId);
		return defaultConfig.validate() ? defaultConfig : null;
	}

	private static String[] sanitizeTargetList(String[] values) {
		if (values == null) {
			return new String[0];
		}
		return Arrays.stream(values)
				.limit(MAX_TARGET_LIST_ENTRIES)
				.filter(value -> value != null && !value.isBlank() && value.length() <= 128)
				.toArray(String[]::new);
	}

	private static double clampFinite(double value, double min, double max, double defaultValue) {
		return Double.isFinite(value) ? MathUtils.clamp(value, min, max) : defaultValue;
	}

	public static boolean isValidPlayerId(String playerId) {
		if (playerId == null || playerId.isBlank() || playerId.length() > MAX_PLAYER_NAME_LENGTH
				|| playerId.equals(".") || playerId.equals("..")) {
			return false;
		}
		return playerId.codePoints().noneMatch(codePoint -> codePoint == '/' || codePoint == '\\'
				|| Character.isISOControl(codePoint));
	}

	private static Path getPlayerDirectory(String playerpath, String playerid) {
		if (!Config.isUsablePath(playerpath) || !isValidPlayerId(playerid)) {
			return null;
		}
		try {
			Path root = Paths.get(playerpath).toAbsolutePath().normalize();
			Path directory = root.resolve(playerid).normalize();
			return directory.getParent().equals(root) ? directory : null;
		} catch (InvalidPathException e) {
			return null;
		}
	}

	public static void init(Config config) throws PlayerConfigException {
		// TODO プレイヤーアカウント検証
		if (!Config.isUsablePath(config.getPlayerpath())) {
			logger.warn("Invalid player directory in system config");
			return;
		}
		if(!Files.exists(Paths.get(config.getPlayerpath()))) {
			createDirectory(Paths.get(config.getPlayerpath()));
		}

		if(readAllPlayerID(config.getPlayerpath()).length == 0) {
			create(config.getPlayerpath(), "player1");

			// スコアデータコピー
			Path parentPlayerScoreDBPath = Paths.get("playerscore.db");
			if(Files.exists(parentPlayerScoreDBPath)) {
                try {
                    Files.copy(parentPlayerScoreDBPath, Paths.get(config.getPlayerpath() + "/player1/score.db"));
                } catch (IOException e) {
					logger.error("Failed to copy playerscore.db to {}: {}", config.getPlayerpath(), e.getLocalizedMessage());
                }
            }

			// リプレイデータコピー
			copyReplays(config);

			config.setPlayername("player1");
		} else {
			if (!isValidPlayerId(config.getPlayername())) {
				config.setPlayername("player1");
			}
			readPlayerConfig(config.getPlayerpath(), config.getPlayername());
		}
	}

	private static void createDirectory(Path path) {
        try {
            Files.createDirectory(path);
        } catch (IOException e) {
            logger.error("Failed to create directory at {}: {}", path, e.getLocalizedMessage());
        }
    }

	private static void copyReplays(Config config) {
		Path player1ReplayDir = Paths.get(config.getPlayerpath() + "/player1/replay");
		Path parentReplayDir = Paths.get("replay");

		createDirectory(player1ReplayDir);
		if(!Files.exists(parentReplayDir)) {
			// nothing to copy
			return;
		}

		try (DirectoryStream<Path> paths = Files.newDirectoryStream(parentReplayDir)) {
			for (Path p : paths) {
				Files.copy(p, player1ReplayDir.resolve(p.getFileName()));
			}
		} catch(Throwable e) {
			logger.warn("Error while copying replays: {}", e.getLocalizedMessage());
		}
	}

	public static void create(String playerpath, String playerid) {
		try {
			Path p = getPlayerDirectory(playerpath, playerid);
			if (p == null) {
				logger.warn("Refusing to create player with an invalid id");
				return;
			}
			if(Files.exists(p)) {
				return;
			}
			Files.createDirectories(p);
			PlayerConfig player = new PlayerConfig();
			player.setId(playerid);
			write(playerpath, player);
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	public static String[] readAllPlayerID(String playerpath) {
		List<String> l = new ArrayList<>();
		try (DirectoryStream<Path> paths = Files.newDirectoryStream(Paths.get(playerpath))) {
			for (Path p : paths) {
				if(Files.isDirectory(p) && isValidPlayerId(p.getFileName().toString())) {
					l.add(p.getFileName().toString());
				}
			}
		} catch(Throwable e) {
			e.printStackTrace();
		}
		return l.toArray(new String[l.size()]);
	}

	public static PlayerConfig readPlayerConfig(String playerpath, String playerid) throws PlayerConfigException {
		Path directory = getPlayerDirectory(playerpath, playerid);
		if (directory == null) {
			logger.warn("Refusing to load player config with an invalid path or id");
			return null;
		}
		PlayerConfig player = new PlayerConfig();
		final Path path = directory.resolve(configpath);
		final Path path_old = directory.resolve(configpath_old);

		if (Files.exists(path)) {
			player = loadPlayerConfig(playerpath, playerid, path);
		} else if(Files.exists(path_old)) {
			// 旧コンフィグ読み込み。そのうち削除
			player = loadPlayerConfigFromOldPath(path_old);
		}

		return validatePlayerConfig(playerid, player);
	}

	public static PlayerConfig validatePlayerConfig(String playerid, PlayerConfig player) {
		player.setId(playerid);
		player.validate();
		return player;
	}

	private static PlayerConfig loadPlayerConfig(String playerpath, String playerid, Path path) throws PlayerConfigException {
        RobustFile.Parser<PlayerConfig> parser = (byte[] data) -> {
            Json json = new Json();
            json.setIgnoreUnknownFields(true);
            try {
                String ss = new String(data, StandardCharsets.UTF_8);
                PlayerConfig player = json.fromJson(PlayerConfig.class, ss);
                if (player == null) { throw new SerializationException("(unknown error)"); }
                return player;
            }
            catch (SerializationException e) {
                throw new ParseException("PlayerConfigの読み込み失敗 - Path : " + path +
                                             " , Log : " + e.getLocalizedMessage(),
                                         0);
            }
        };

        try {
            if (!Files.isRegularFile(path) || Files.size(path) > MAX_PLAYER_CONFIG_FILE_SIZE) {
                throw new IOException("file is not regular or exceeds " + MAX_PLAYER_CONFIG_FILE_SIZE + " bytes");
            }
            PlayerConfig player = RobustFile.load(path, parser);
            return player;
        }
        catch (IOException e) {
            writeBackupConfigFile(playerpath, playerid, path);
            throw new PlayerConfigException("PlayerConfigの読み込み失敗 - Path : " + path +
                                            " , Log : " + e.getLocalizedMessage());
        }
	}

	private static PlayerConfig loadPlayerConfigFromOldPath(Path path_old) throws PlayerConfigException {
		PlayerConfig player;
		try (FileReader reader = new FileReader(path_old.toFile())) {
			Json json = new Json();
			json.setIgnoreUnknownFields(true);
			player = json.fromJson(PlayerConfig.class, reader);
		} catch (Throwable e) {
			throw new PlayerConfigException("Failed to load player config file: " + e.getLocalizedMessage());
		}
		return player;
	}

	private static void writeBackupConfigFile(String playerpath, String playerid, Path path) {
		try {
			Path configBackupPath = Paths.get(playerpath + "/" + playerid + "/config_backup.json");
			Files.copy(path, configBackupPath, StandardCopyOption.REPLACE_EXISTING);
			logger.info("Backup config written to {}", configBackupPath);
		} catch (IOException e) {
			logger.error("Failed to write backup config file: {}", e.getLocalizedMessage());
		}
	}

    public static String getConfigJson(PlayerConfig player) {
        Json json = new Json();
        json.setOutputType(JsonWriter.OutputType.json);
        json.setUsePrototypes(false);
        return json.prettyPrint(player);
    }

    public static void write(String playerpath, PlayerConfig player) {
        write(playerpath, player, getConfigJson(player));
    }

	public static void write(String playerpath, PlayerConfig player, String configJson) {
        try {
            if (player == null) {
                return;
            }
            Path directory = getPlayerDirectory(playerpath, player.getId());
            if (directory == null) {
                logger.warn("Refusing to write player config with an invalid path or id");
                return;
            }
            player.validate();
            Path path = directory.resolve(configpath);
            RobustFile.write(path, configJson.getBytes(StandardCharsets.UTF_8));
        }
        catch (IOException e) {
            e.printStackTrace();
        }
    }

    public int getMineMode() {
		return mineMode;
	}

	public void setMineMode(int mineMode) {
		this.mineMode = mineMode;
	}

    public int getScrollMode() {
        return scrollMode;
    }

    public void setScrollMode(int scrollMode) {
        this.scrollMode = scrollMode;
    }
    
	public int getScrollSection() {
		return scrollSection;
	}

	public void setScrollSection(int scrollSection) {
		this.scrollSection = scrollSection;
	}

	public double getScrollRate() {
		return scrollRate;
	}

	public void setScrollRate(double scrollRate) {
		this.scrollRate = scrollRate;
	}

    public int getLongnoteMode() {
        return longnoteMode;
    }

    public void setLongnoteMode(int longnoteMode) {
        this.longnoteMode = longnoteMode;
    }

    public double getLongnoteRate() {
        return longnoteRate;
    }

    public void setLongnoteRate(double longnoteRate) {
        this.longnoteRate = longnoteRate;
    }

    private boolean eventMode = false;

	public boolean isEventMode() {
		return eventMode;
	}

	public void setEventMode(boolean eventMode) {
		this.eventMode = eventMode;
	}

	public String getChartReplicationMode() {
		return chartReplicationMode;
	}

	public void setChartReplicationMode(String chartReplicationMode) {
		this.chartReplicationMode = chartReplicationMode;
	}
}
