package bms.player.beatoraja;

import bms.model.*;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.TableData.TableFolder;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.audio.BMSLoudnessAnalyzer;
import bms.player.beatoraja.ir.IRScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.GrooveGauge;
import bms.player.beatoraja.play.PseudoBssConverter;
import bms.player.beatoraja.play.bga.BGAProcessor;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.concurrent.Future;

/**
 * プレイヤーのコンポーネント間でデータをやり取りするためのクラス
 *
 * @author exch
 */
public final class PlayerResource {
	private static final Logger logger = LoggerFactory.getLogger(PlayerResource.class);
	
	/**
	 * 選曲中のBMS
	 */
	private BMSModel model;
	/** {@link #model} の元リソース（ランダム再デコード時にも使用）。 */
	private SongResource chartResource;
	
	private long marginTime;
	/**
	 * 選択中のBMSの情報
	 */
	private SongData songdata;
	/**
	 * BMSModelの元々のモード
	 */
	private bms.model.Mode orgmode;
	/**
	 * コース 1 曲目の読み込み時のモード (KEY モード毎の設定の参照先)
	 */
	private bms.model.Mode courseOrgmode;

	private PlayerData playerdata = new PlayerData();

	private Config config;
	private PlayerConfig pconfig;
	/** 現在のプレイまたはリプレイ再生で使用する判定アルゴリズム */
	private bms.player.beatoraja.play.JudgeAlgorithm scoringJudgeAlgorithm;

	public bms.player.beatoraja.play.JudgeAlgorithm getScoringJudgeAlgorithm() {
		return scoringJudgeAlgorithm != null ? scoringJudgeAlgorithm : bms.player.beatoraja.play.JudgeAlgorithm.valueOf(
				pconfig.getPlayConfig(orgmode != null ? orgmode : model.getMode()).getPlayconfig().getJudgetype());
	}

	public void setScoringJudgeAlgorithm(bms.player.beatoraja.play.JudgeAlgorithm algorithm) {
		this.scoringJudgeAlgorithm = algorithm;
	}
	/**
	 * プレイモード
	 */
	private BMSPlayerMode mode;
	
	private BMSResource bmsresource;

	/**
	 * スコア
	 */
	private ScoreData score;
	/**
	 * ライバルスコア
	 */
	private ScoreData rscore;
	/**
	 * ターゲットスコア
	 */
	private ScoreData tscore;
	
	private RankingData ranking;
	/**
	 * スコア更新するかどうか
	 */
	private boolean updateScore = true;
	private boolean updateCourseScore = true;
	private GrooveGauge grooveGauge;
	/**
	 * ゲージの遷移ログ
	 */
	private FloatArray[] gauge;

	private ReplayData replay;

	private ReplayData playinfo;
	
	private ReplayData chartOption;

	private Path[] bmsPaths;
	private boolean loop;
	
	/**
	 * コース
	 */
	private CourseData coursedata;
	/**
	 * コースのBMSモデル
	 */
	private BMSModel[] course;
	/**
	 * コース何曲目
	 */
	private int courseindex;
	/**
	 * コースゲージ履歴
	 */
	private Array<FloatArray[]> coursegauge = new Array<FloatArray[]>();

	private Array<ReplayData> courseReplay = new Array<ReplayData>();
	/**
	 * コーススコア
	 */
	private ScoreData cscore;
	/**
	 * コンボ数。コースプレイ時の引継ぎに使用
	 */
	private int combo;
	/**
	 * 最大コンボ数。コースプレイ時の引継ぎに使用
	 */
	private int maxcombo;
	/**
	 * 元々のゲージオプション
	 */
	private int orgGaugeOption = 0;

	private int assist = 0;
	/**
	 * 現在プレイしている楽曲を含む難易度表とレベル
	 */
	private String tablename = "";
	private String tablelevel = "";
	private String tablefull;
	private boolean freqOn;
	private String freqString;
	private boolean forceNoIRSend;
	private boolean keystrokeIRSendAllowed = true;
	private boolean pseudoBssOptionEnabled;
	/**
	 * 疑似BSS/MSS変換の有無の上書き。リプレイ再生時に記録時の値を使うために設定する。null のときは設定値に従う。
	 */
	private Boolean pseudoBssOverride;
	private boolean pseudoBssApplied;
	private boolean[] courseStagePseudoBssApplied;
	/** 現在の単曲プレイで Force LNMODE により LN 種別が書き換わったか */
	private boolean forceLnmodeApplied;
	/** コースの 1 曲以上で Force LNMODE により LN 種別が書き換わったか */
	private boolean courseForceLnmodeApplied;
	private int[] courseStageLntypes;
	// Full list of difficult tables that contains current song
	private List<String> reverseLookup = new ArrayList<>();

	private final BMSLoudnessAnalyzer loudnessAnalyzer;
	private Future<BMSLoudnessAnalyzer.AnalysisResult> analysisTask;

	private double failMeasure = Double.NaN;

	public PlayerResource(AudioDriver audio, Config config, PlayerConfig pconfig, BMSLoudnessAnalyzer loudnessAnalyzer) {
		ScoreLnmode.setPlayerConfig(pconfig);
		this.config = config;
		this.pconfig = pconfig;
		this.bmsresource = new BMSResource(audio, config, pconfig);
		this.orgGaugeOption = pconfig.getGauge();
		this.loudnessAnalyzer = loudnessAnalyzer;
	}

	public void clear() {
		scoringJudgeAlgorithm = null;
		course = null;
		courseOrgmode = null;
		courseindex = 0;
		cscore = null;
		score = null;
//		rscore = null;
		tscore = null;
		gauge = null;
		courseReplay.clear();
		coursegauge.clear();
		combo = 0;
		maxcombo = 0;
		bmsPaths = null;
		setTablename("");
		setTablelevel("");
		failMeasure = Double.NaN;
		keystrokeIRSendAllowed = true;
		pseudoBssOptionEnabled = false;
		pseudoBssApplied = false;
		courseStagePseudoBssApplied = null;
		courseStageLntypes = null;
		forceLnmodeApplied = false;
		courseForceLnmodeApplied = false;
	}

	public boolean setBMSFile(final Path f, BMSPlayerMode mode) {
		// TODO play mode, リプレイデータでの読み込み分岐をここで行う
		this.mode = mode;
		replay = new ReplayData();
		pseudoBssOverride = null;
		chartResource = SongResources.fromPath(f);
		model = loadBMSModel(chartResource);
		if (model == null) {
			logger.warn("楽曲が存在しないか、解析時にエラーが発生しました:{}", f.toString());
			return false;
		}
		if (model.getAllTimeLines().length == 0) {
			return false;
		}
		pseudoBssOptionEnabled = isPseudoBssEffective();
		setPseudoBssApplied(model.getLntype(), PseudoBssConverter.isConverted(model));
		setForceLnmodeApplied(model);

		if (this.songdata != null && (model.getBackbmp() == null || model.getBackbmp().length() == 0)) {
			if (this.songdata.getBackbmp() != null && this.songdata.getBackbmp().length() > 0) {
				model.setBackbmp(this.songdata.getBackbmp());
			}
		}

		orgmode = model.getMode();
		bmsresource.setBMSFile(model, chartResource, config, mode);
		if(songdata != null) {
			songdata.setBMSModel(model);
		} else {
			songdata = new SongData(model, false);			
		}
		// TODO 選曲の時点で表名、フォルダ名を補完しておきたい
		if(tablename.length() == 0 || courseindex != 0){
			setTableinfo();
		}
		if (config.getAudioConfig().isNormalizeVolume() && loudnessAnalyzer != null && loudnessAnalyzer.isAvailable()) {
			analysisTask = loudnessAnalyzer.analyzeAsync(model);
		} else {
			analysisTask = null;
		}
		return true;
	}

	/**
	 * 譜面を読み込み、譜面のモード (KEY モード) に対応する LN モードを PlayerConfig から適用する
	 *
	 * @param f 譜面ファイル
	 * @return 譜面データ。読み込めなかった場合は null
	 */
	public BMSModel loadBMSModel(Path f) {
		return loadBMSModel(SongResources.fromPath(f));
	}

	/**
	 * 譜面を読み込み、譜面のモード (KEY モード) に対応する LN モードを PlayerConfig から適用する
	 *
	 * @param resource 譜面リソース
	 * @return 譜面データ。読み込めなかった場合は null
	 */
	public BMSModel loadBMSModel(SongResource resource) {
		// LN モードは譜面のモード毎に保持しているため、デコード後に判明したモードの値を適用する。
		// デコーダーは lntype を ChartInformation に格納するだけなので、デコード後の差し替えで結果は変わらない。
		// 疑似BSS/MSS変換は lntype (CN/HCN) を参照するため、適用は変換より前に loadBMSModel 内で行う。
		return loadBMSModel(new ChartInformation(chartSource(resource), BMSModel.LNTYPE_LONGNOTE, null), true);
	}

	/**
	 * 譜面データの LN モード (ChartInformation.lntype) を差し替える
	 *
	 * @param model 譜面データ
	 * @param lnmode LN モード
	 */
	public static void applyLnmode(BMSModel model, int lnmode) {
		final ChartInformation info = model.getChartInformation();
		if (info == null || info.lntype == lnmode) {
			return;
		}
		model.setChartInformation(info.source != null
				? new ChartInformation(info.source, lnmode, info.selectedRandoms)
				: new ChartInformation(info.path, lnmode, info.selectedRandoms));
	}

	/**
	 * 譜面側で指定された LN 種別 (#LNMODE / bmson の LN 種別) を破棄し、
	 * 全ての LN を本体設定の LN モード (ChartInformation.lntype) に従わせる
	 *
	 * @param model 譜面データ
	 */
	public static void clearChartLnmode(BMSModel model) {
		model.setLnmode(LongNote.TYPE_UNDEFINED);
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < tl.getLaneCount(); i++) {
				if (tl.getNote(i) instanceof LongNote ln) {
					ln.setType(LongNote.TYPE_UNDEFINED);
				}
				if (tl.getHiddenNote(i) instanceof LongNote ln) {
					ln.setType(LongNote.TYPE_UNDEFINED);
				}
			}
		}
	}

	/** {@link BMSModel#getValues()} のキー: Force LNMODE で書き換える前の譜面の #LNMODE */
	private static final String VALUE_CHART_LNMODE = "forcelnmode.chartLnmode";

	/** {@link BMSModel#getValues()} のキー: Force LNMODE で実際に LN 種別が変わるノーツがあった */
	private static final String VALUE_FORCE_LNMODE_REWRITTEN = "forcelnmode.rewritten";

	/** 読み込んだ譜面の LN 種別が Force LNMODE により書き換わっているか */
	public static boolean isForceLnmodeRewritten(BMSModel model) {
		return model != null && model.getValues().containsKey(VALUE_FORCE_LNMODE_REWRITTEN);
	}

	/**
	 * Force LNMODE の適用で、プレイする LN 種別が譜面の指定から変わるノーツがあるか (書き換え前に呼ぶ)
	 *
	 * @param chartLnmode 書き換える前の譜面側 #LNMODE。分岐後モデルは指定が破棄された状態で作られるため参照する
	 */
	private static boolean changesLnType(BMSModel model, int forceLnmode, int chartLnmode) {
		if (forceLnmode == PlayerConfig.FORCE_LNMODE_OFF || (forceLnmode == PlayerConfig.FORCE_LNMODE_LN_TO_CN
				&& !PseudoBssConverter.isTargetLntype(model.getLntype()))) {
			return false;
		}
		// 本体側 (LNTYPE_*) と譜面側 (LongNote.TYPE_*) は番号が 1 つずれる
		final int playedType = model.getLntype() + 1;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < tl.getLaneCount(); i++) {
				if (tl.getNote(i) instanceof LongNote ln && !ln.isDummy()) {
					final int type = ln.getType() != LongNote.TYPE_UNDEFINED ? ln.getType() : chartLnmode;
					final boolean target = forceLnmode == PlayerConfig.FORCE_LNMODE_ALWAYS
							|| type == LongNote.TYPE_LONGNOTE || type == LongNote.TYPE_HELLLONGNOTE;
					if (target && type != LongNote.TYPE_UNDEFINED && type != playedType) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/**
	 * Force LNMODE と疑似BSS/MSS変換を適用する。
	 * 疑似BSS/MSS変換の可否は、Force LNMODE で破棄する前の譜面側 #LNMODE で判断する。
	 *
	 * @param model 譜面データ (本体側の LN モードは ChartInformation.lntype に設定済みであること)
	 * @param forceLnmode Force LNMODE の設定値
	 * @param pseudoBssAsBss 疑似BSS/MSS変換が有効か
	 * @return 疑似BSS/MSS変換の結果
	 */
	public static PseudoBssConverter.Result applyLnOptions(BMSModel model, int forceLnmode, boolean pseudoBssAsBss) {
		// 分岐後モデルは書き換え済みの本体モデルから作られるが values を引き継ぐため、譜面本来の値はそちらで保持する
		final String chartLnmode = model.getValues().computeIfAbsent(VALUE_CHART_LNMODE,
				key -> String.valueOf(model.getLnmode()));
		final boolean chartChargeNote = PseudoBssConverter.isChartChargeNote(Integer.parseInt(chartLnmode));
		if (changesLnType(model, forceLnmode, Integer.parseInt(chartLnmode))) {
			model.getValues().put(VALUE_FORCE_LNMODE_REWRITTEN, "true");
		}
		applyForceLnmode(model, forceLnmode);
		final PseudoBssConverter.Result result = pseudoBssAsBss && !chartChargeNote
				? PseudoBssConverter.convert(model)
				: new PseudoBssConverter.Result(0, 0);
		model.getValues().put(ScoreLnmode.VALUE_SCORE_LN_FEATURE, String.valueOf(ScoreLnmode.feature(model)));
		return result;
	}

	/**
	 * Force LNMODE の設定に従って、譜面側の LN 種別を破棄する
	 *
	 * @param model 譜面データ (本体側の LN モードは ChartInformation.lntype に設定済みであること)
	 * @param forceLnmode {@link PlayerConfig#FORCE_LNMODE_OFF} / {@link PlayerConfig#FORCE_LNMODE_ALWAYS} / {@link PlayerConfig#FORCE_LNMODE_LN_TO_CN}
	 */
	public static void applyForceLnmode(BMSModel model, int forceLnmode) {
		if (forceLnmode != PlayerConfig.FORCE_LNMODE_OFF) {
			model.getValues().putIfAbsent(SongData.VALUE_CHART_LN_FEATURE, String.valueOf(ScoreLnmode.feature(model)));
		}
		if (forceLnmode == PlayerConfig.FORCE_LNMODE_ALWAYS) {
			clearChartLnmode(model);
		} else if (forceLnmode == PlayerConfig.FORCE_LNMODE_LN_TO_CN
				&& PseudoBssConverter.isTargetLntype(model.getLntype())) {
			clearChartLnTypes(model, LongNote.TYPE_LONGNOTE, LongNote.TYPE_HELLLONGNOTE);
		}
	}

	/**
	 * 譜面側で指定された LN 種別のうち、指定した種別だけを破棄して本体設定の LN モードに従わせる。
	 * それ以外の種別 (CN/HCN など) は譜面側の指定を維持する。
	 */
	private static void clearChartLnTypes(BMSModel model, int... types) {
		if (containsType(types, model.getLnmode())) {
			model.setLnmode(LongNote.TYPE_UNDEFINED);
		}
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < tl.getLaneCount(); i++) {
				if (tl.getNote(i) instanceof LongNote ln && containsType(types, ln.getType())) {
					ln.setType(LongNote.TYPE_UNDEFINED);
				}
				if (tl.getHiddenNote(i) instanceof LongNote ln && containsType(types, ln.getType())) {
					ln.setType(LongNote.TYPE_UNDEFINED);
				}
			}
		}
	}

	private static boolean containsType(int[] types, int type) {
		for (int t : types) {
			if (t == type) {
				return true;
			}
		}
		return false;
	}

	public BMSModel loadBMSModel(Path f, int lnmode) {
		return loadBMSModel(SongResources.fromPath(f), lnmode);
	}

	public BMSModel loadBMSModel(SongResource resource, int lnmode) {
		return loadBMSModel(new ChartInformation(chartSource(resource), lnmode, null));
	}

	public BMSModel loadBMSModel(int[] selectedRandom) {
		if(model != null) {
			if (chartResource != null) {
				return loadBMSModel(new ChartInformation(chartSource(chartResource),
						model.getChartInformation().lntype, selectedRandom));
			}
			ChartInformation info = model.getChartInformation();
			return loadBMSModel(new ChartInformation(info.path, info.lntype, selectedRandom));			
		}
		return null;
	}

	public BMSModel loadBMSModel(ChartInformation info) {
		return loadBMSModel(info, false);
	}

	/**
	 * @param info 譜面情報
	 * @param lnmodeByMode true の場合、info.lntype ではなく譜面のモードに対応する PlayerConfig の LN モードを適用する
	 */
	private BMSModel loadBMSModel(ChartInformation info, boolean lnmodeByMode) {
		ChartDecoder decoder = info.source != null ? ChartDecoder.getDecoder(info.source) : ChartDecoder.getDecoder(info.path);
		if(decoder == null) {
			return null;
		}
		BMSModel model = decoder.decode(info);
		if (model == null) {
			return null;
		}
		if (decoder instanceof OSUDecoder) {
			model.setFromOSU(true);
		}

		if (lnmodeByMode && pconfig != null) {
			applyLnmode(model, pconfig.getLnmode(model.getMode()));
		}

		if (pconfig != null) {
			final PseudoBssConverter.Result converted =
					applyLnOptions(model, pconfig.getForceLnmode(), isPseudoBssEffective());
			if (!converted.isEmpty()) {
				logger.info("疑似BSS/MSSを変換しました: BSS {} 件, MSS中間ノート {} 件", converted.bss(), converted.mssLinks());
			}
		}

		marginTime = BMSModelUtils.setStartNoteTime(model, 1000);
		BMSPlayerRule.validate(model);

		// 地雷ノートに爆発音が定義されていない場合、デフォルト爆発音をセットする
		final int lanes = model.getMode().key;
		final int wavcount = model.getWavList().length;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < lanes; i++) {
				final Note n = tl.getNote(i);
				if (n != null) {
					if (n instanceof MineNote && !n.isDummy() && n.getWav() < 0) {
						n.setWav(wavcount);
					}
				}
			}
		}

		return model;
	}

	private static ChartSource chartSource(SongResource resource) {
		return new ChartSource() {
			@Override
			public String location() {
				return resource.displayPath();
			}

			@Override
			public long lastModifiedTimeMillis() {
				return resource.localPath().map(p -> {
					try {
						return java.nio.file.Files.getLastModifiedTime(p).toMillis();
					} catch (java.io.IOException e) {
						return -1L;
					}
				}).orElse(-1L);
			}

			@Override
			public java.io.InputStream openStream() throws java.io.IOException {
				return resource.openStream();
			}
		};
	}

	public BMSModel getBMSModel() {
		return model;
	}

	/** スキンプレビューのデモ画面向けに譜面モデルを直接設定する */
	public void setBMSModel(BMSModel model) {
		this.model = model;
		this.orgmode = model != null ? model.getMode() : null;
	}
	
	public long getMarginTime() {
		return marginTime;
	}

	public BMSPlayerMode getPlayMode() {
		return mode;
	}

	public void setPlayMode(BMSPlayerMode mode) {
		this.mode = mode;
	}

	public Config getConfig() {
		return config;
	}

	public PlayerConfig getPlayerConfig() {
		return pconfig;
	}

	public BGAProcessor getBGAManager() {
		return bmsresource.getBGAProcessor();
	}

	public boolean mediaLoadFinished() {
		return bmsresource.mediaLoadFinished();
	}

	public ScoreData getScoreData() {
		return score;
	}

	public void setScoreData(ScoreData score) {
		this.score = score;
	}

	public ScoreData getRivalScoreData() {
		return rscore;
	}

	public void setRivalScoreData(ScoreData rscore) {
		this.rscore = rscore;
	}
	
	public ScoreData getTargetScoreData() {
		return tscore;
	}

	public void setTargetScoreData(ScoreData tscore) {
		this.tscore = tscore;
	}
	
	public RankingData getRankingData() {
		return ranking;
	}
	
	public void setRankingData(RankingData ranking) {
		this.ranking = ranking;
	}
	
	public boolean setCourseBMSFiles(Path[] files) {
		Array<BMSModel> models = new Array();
		for (Path f : files) {
			BMSModel model = loadBMSModel(f);
			if (model == null) {
				return false;
			}
			models.add(model);
		}
		course = models.toArray(BMSModel.class);
		courseOrgmode = course.length > 0 ? course[0].getMode() : null;
		pseudoBssOptionEnabled = isPseudoBssEffective();
		courseStagePseudoBssApplied = new boolean[course.length];
		courseStageLntypes = new int[course.length];
		for (int i = 0; i < course.length; i++) {
			courseStagePseudoBssApplied[i] = PseudoBssConverter.isConverted(course[i]);
			courseStageLntypes[i] = course[i].getLntype();
		}
		courseForceLnmodeApplied = false;
		for (BMSModel model : course) {
			courseForceLnmodeApplied |= isForceLnmodeRewritten(model);
		}
		updateCourseScore = true;
		return true;
	}

	private int[] courseTimingDistribution;

	public BMSModel[] getCourseBMSModels() {
		return course;
	}

	/** スキンプレビューのデモ画面向けにコース譜面モデルを設定する */
	public void setCourseBMSModels(BMSModel[] models) {
		this.course = models;
	}

	public int[] getCourseTimingDistribution() {
		return courseTimingDistribution;
	}

	public void setCourseTimingDistribution(int[] distribution) {
		this.courseTimingDistribution = distribution;
	}

	/**
	 * 現在の譜面に適用している LN モードを返す。
	 * 譜面読み込み時に元譜面のモードから決定した値 ({@link BMSModel#getLntype()}) を返すため、
	 * 7to9 等でモードが変換されていても読み込み時のモードの値になる。
	 * 譜面未読み込みの場合は楽曲データのモード (なければ BEAT_7K) の設定値を返す。
	 *
	 * @return LN モード
	 */
	public int getLnmode() {
		if (model != null) {
			return model.getLntype();
		}
		return songdata != null ? pconfig.getLnmode(songdata.getMode()) : pconfig.getLnmode(bms.model.Mode.BEAT_7K);
	}

	/**
	 * コースのスコア・リプレイ・IR に使用する LN モードを返す。
	 * コース内でモードが混在する場合は 1 曲目のモードの設定値を使用する。
	 *
	 * @return LN モード
	 */
	public int getCourseLnmode() {
		if (course != null && course.length > 0) {
			return pconfig.getLnmode(course[0].getMode());
		}
		return getLnmode();
	}

	public void setAutoPlaySongs(Path[] paths, boolean loop) {
		this.bmsPaths = paths;
		this.loop = loop;
	}
	
	public boolean nextSong() {
		if(bmsPaths == null) {
			return false;
		}
		final int orgindex = courseindex;
		do {
			if(courseindex == bmsPaths.length) {
				if(loop) {
					courseindex = 0;
				} else {
					return false;
				}
			}
			songdata = null;
			if(setBMSFile(bmsPaths[courseindex++], BMSPlayerMode.AUTOPLAY)) {
				return true;
			};
		} while(orgindex != courseindex);
		return false;
	}
	
	public boolean nextCourse() {
		courseindex++;
		if (courseindex == course.length) {
			return false;
		} else {
			songdata = null;
			setBMSFile(Paths.get(course[courseindex].getPath()), mode);
			return true;
		}
	}

	public int getCourseIndex() {
		return courseindex;
	}

	public void reloadBMSFile() {
		if (model != null) {
			model = loadBMSModel(Paths.get(model.getPath()));
		}
		final String name = tablename;
		final String lev = tablelevel;
		clear();
		tablename = name;
		tablelevel = lev;
		pseudoBssOptionEnabled = isPseudoBssEffective();
		pseudoBssApplied = PseudoBssConverter.isConverted(model);
		setForceLnmodeApplied(model);
	}

	/**
	 * 現在の譜面読み込み・判定で使う疑似BSS/MSS変換の有無を返す。
	 * リプレイ再生中は記録時の値 ({@link #setPseudoBssOverride})、それ以外は設定値。
	 */
	public boolean isPseudoBssEffective() {
		return pseudoBssOverride != null ? pseudoBssOverride : pconfig != null && pconfig.isPseudoBssAsBss();
	}

	/**
	 * 疑似BSS/MSS変換の有無を上書きする (null で設定値に戻す)。
	 * 読み込み済みの譜面の変換状態と食い違う場合は譜面を読み直し、読み直した譜面を返す。
	 *
	 * @param override 変換の有無 (null で設定値に従う)
	 * @return 現在の譜面 (読み直した場合は新しい譜面)
	 */
	public BMSModel setPseudoBssOverride(Boolean override) {
		pseudoBssOverride = override;
		// 変換なしに切り替える場合、読み込み済みの譜面で何も変換されていなければ結果は同じなので読み直さない
		// (#CONDITIONAL の分岐後の変換と MSS 判定は isPseudoBssEffective() を見るため、ここで読み直さなくてよい)
		final boolean needsReload = isPseudoBssEffective() != pseudoBssOptionEnabled
				&& (isPseudoBssEffective() || PseudoBssConverter.isConverted(model));
		if (model != null && needsReload) {
			final BMSModel reloaded = loadBMSModel(model.getRandom());
			if (reloaded != null) {
				model = reloaded;
				setPseudoBssApplied(model.getLntype(), PseudoBssConverter.isConverted(model));
				// 変換の有無で総ノーツ数が変わるため、曲データも読み直した譜面に合わせる
				if (songdata != null) {
					songdata.setBMSModel(model);
				}
			}
		}
		if (model != null) {
			pseudoBssOptionEnabled = isPseudoBssEffective();
		}
		return model;
	}

	/**
	 * 現在の単曲（およびコース）の Force LNMODE 適用状態を、読み込んだ譜面から更新する
	 */
	public void setForceLnmodeApplied(BMSModel model) {
		forceLnmodeApplied = isForceLnmodeRewritten(model);
		courseForceLnmodeApplied |= forceLnmodeApplied;
	}

	/**
	 * 現在の単曲プレイで Force LNMODE により LN 種別が書き換わったかを返す
	 */
	public boolean isForceLnmodeApplied() {
		return forceLnmodeApplied;
	}

	/**
	 * コースプレイにおいて1曲以上 Force LNMODE により LN 種別が書き換わったかを返す
	 */
	public boolean isCourseForceLnmodeApplied() {
		return courseForceLnmodeApplied;
	}

	/**
	 * 現在のプレイ開始時点で疑似BSS/MSS変換オプションが有効であったかを返す
	 */
	public boolean isPseudoBssOptionEnabled() {
		return pseudoBssOptionEnabled;
	}

	/**
	 * 現在の単曲プレイで疑似BSS/MSS変換が1件以上適用されたかを返す
	 */
	public boolean isPseudoBssApplied() {
		return pseudoBssApplied;
	}

	/**
	 * 現在の単曲（およびコースステージ）の疑似BSS/MSS変換適用状態を更新する
	 */
	public void setPseudoBssApplied(int lntype, boolean applied) {
		this.pseudoBssApplied = applied;
		if (course != null && courseStagePseudoBssApplied != null && courseindex >= 0
				&& courseindex < courseStagePseudoBssApplied.length) {
			courseStagePseudoBssApplied[courseindex] = applied;
			courseStageLntypes[courseindex] = lntype;
		}
	}

	/**
	 * 動的条件分岐等によりプレイ中に疑似BSS/MSS変換が適用されたことを記録する
	 */
	public void recordPseudoBssApplied(int lntype) {
		setPseudoBssApplied(lntype, true);
	}

	/**
	 * コースプレイにおいて1曲以上疑似BSS/MSS変換が適用されたかを返す
	 */
	public boolean isCoursePseudoBssApplied() {
		if (courseStagePseudoBssApplied == null) {
			return false;
		}
		for (boolean applied : courseStagePseudoBssApplied) {
			if (applied) {
				return true;
			}
		}
		return false;
	}

	/**
	 * コースのIR送信用LNタイプを返す。疑似BSS/MSS変換が発生していた場合はCN+(4)またはHCN+(5)に変換する
	 */
	public int getCourseIrLntype(int fallbackLnmode) {
		if (!isCoursePseudoBssApplied()) {
			return fallbackLnmode;
		}
		int convertedLntype = fallbackLnmode;
		if (!PseudoBssConverter.isTargetLntype(convertedLntype) && courseStagePseudoBssApplied != null
				&& courseStageLntypes != null) {
			for (int i = 0; i < courseStagePseudoBssApplied.length; i++) {
				if (courseStagePseudoBssApplied[i] && PseudoBssConverter.isTargetLntype(courseStageLntypes[i])) {
					convertedLntype = Math.max(convertedLntype, courseStageLntypes[i]);
				}
			}
		}
		return IRScoreData.toIrLntype(convertedLntype, true);
	}

	public FloatArray[] getGauge() {
		return gauge;
	}

	public void setGauge(FloatArray[] gauge) {
		this.gauge = gauge;
	}

	public GrooveGauge getGrooveGauge() {
		return grooveGauge;
	}

	public void setGrooveGauge(GrooveGauge grooveGauge) {
		this.grooveGauge = grooveGauge;
	}

	public ReplayData getReplayData() {
		return replay;
	}

	public void setReplayData(ReplayData replay) {
		this.replay = replay;
	}

	public ReplayData getPlayInfo() {
		return playinfo;
	}

	public void setPlayInfo(ReplayData playinfo) {
		this.playinfo = playinfo;
	}

	public ScoreData getCourseScoreData() {
		return cscore;
	}

	public void setCourseScoreData(ScoreData cscore) {
		this.cscore = cscore;
	}

	public boolean isUpdateScore() {
		return updateScore;
	}

	public void setUpdateScore(boolean b) {
		this.updateScore = b;
	}

	public boolean isUpdateCourseScore() {
		return updateCourseScore;
	}

	public void setUpdateCourseScore(boolean updateCourseScore) {
		this.updateCourseScore = updateCourseScore;
	}

	public CourseData getCourseData() {
		return coursedata;
	}

	public void setCourseData(CourseData coursedata) {
		this.coursedata = coursedata;
	}
	
	public String getCoursetitle() {
		return coursedata != null ? coursedata.getName() : null;
	}
	
	public CourseDataConstraint[] getConstraint() {
		return coursedata != null ? coursedata.getConstraint() : new CourseDataConstraint[0];
	}

	public ReplayData[] getCourseReplay() {
		return courseReplay.toArray(ReplayData.class);
	}

	public void addCourseReplay(ReplayData rd) {
		courseReplay.add(rd);
	}

	public Array<FloatArray[]> getCourseGauge() {
		return coursegauge;
	}

	public void addCourseGauge(FloatArray[] gauge) {
		coursegauge.add(gauge);
	}

	public int getCombo() {
		return combo;
	}

	public void setCombo(int combo) {
		this.combo = combo;
	}

	public int getMaxcombo() {
		return maxcombo;
	}

	public void setMaxcombo(int maxcombo) {
		this.maxcombo = maxcombo;
	}

	public void dispose() {
		if(bmsresource != null) {
			bmsresource.dispose();
			bmsresource = null;
		}
	}

	public SongData getSongdata() {
		return songdata;
	}

	public void setSongdata(SongData songdata) {
		this.songdata = songdata;
	}

	public BMSResource getBMSResource() {
		return bmsresource;
	}
	
	public int getOrgGaugeOption() {
		return orgGaugeOption;
	}

	public void setOrgGaugeOption(int orgGaugeOption) {
		this.orgGaugeOption = orgGaugeOption;
	}

	public int getAssist() {
		return assist;
	}

	public void setAssist(int assist) {
		this.assist = assist;
	}

	public String getTablename() {
		return tablename;
	}

	public void setTablename(String tablename) {
		this.tablename = tablename;
		this.tablefull = null;
	}

	public String getTablelevel() {
		return tablelevel;
	}

	public void setTablelevel(String tablelevel) {
		this.tablelevel = tablelevel;
		this.tablefull = null;
	}

	public String getTableFullname() {
		if(tablefull == null) {
			tablefull = tablelevel + tablename;
		}
		return tablefull;
	}


	public PlayerData getPlayerData() {
		return playerdata;
	}

	public void setPlayerData(PlayerData playerdata) {
		this.playerdata = playerdata;
	}

	private void setTableinfo(){
		final String[] urls = this.getConfig().getTableURL();
		final TableDataAccessor tdaccessor = new TableDataAccessor(config.getTablepath());
		final TableData[] tds = tdaccessor.readAll();
		for(String url: urls){
			for(TableData td: tds){
				if(td.getUrl().equals(url)){
					final TableFolder[] tfs = td.getFolder();
					for(TableFolder tf: tfs){
						final SongData[] tss = tf.getSong();
						for(SongData ts: tss){
							if((ts.getMd5().length() != 0 && this.getSongdata().getMd5().length() != 0 &&
									ts.getMd5().equals(this.getSongdata().getMd5()))||
									(ts.getMd5().length() != 0 && this.getSongdata().getMd5().length() != 0 &&
									ts.getSha256().equals(this.getSongdata().getSha256()))){
								setTablename(td.getName());
								setTablelevel(tf.getName());
								return;
							}
						}
					}
				}
			}
		}
		setTablename("");
		setTablelevel("");
	}

	public List<String> getReverseLookupData() {
		Set<String> urlSet = new HashSet<>(List.of(this.getConfig().getTableURL()));
		TableDataAccessor tdaccessor = new TableDataAccessor(config.getTablepath());
		TableData[] tds = tdaccessor.readAll();
		List<String> reverseLookup = new ArrayList<>();
		for (TableData td : tds) {
			if (!urlSet.contains(td.getUrl())) {
				continue;
			}
			TableFolder[] tfs = td.getFolder();
			boolean found = false;
			for (TableFolder tf : tfs) {
				SongData[] tss = tf.getSong();
				for (SongData ts : tss) {
					boolean matchOnMd5 = !ts.getMd5().isEmpty() && ts.getMd5().equals(this.getSongdata().getMd5());
					boolean matchOnSha256 = !ts.getSha256().isEmpty() && ts.getSha256().equals(this.getSongdata().getSha256());
					if (matchOnMd5 || matchOnSha256) {
						found = true;
						break;
					}
				}
				if (found) {
					reverseLookup.add(td.getName() + " " + tf.getName());
					break;
				}
			}
		}
		return reverseLookup;
	}

    public List<String> getReverseLookupLevels() {
        Set<String> urlSet = new HashSet<>(List.of(this.getConfig().getTableURL()));
        TableDataAccessor tdaccessor = new TableDataAccessor(config.getTablepath());
        TableData[] tds = tdaccessor.readAll();
        List<String> reverseLookup = new ArrayList<>();
        for (TableData td : tds) {
            if (!urlSet.contains(td.getUrl())) {
                continue;
            }
            TableFolder[] tfs = td.getFolder();
            boolean found = false;
            for (TableFolder tf : tfs) {
                SongData[] tss = tf.getSong();
                for (SongData ts : tss) {
                    boolean matchOnMd5 = !ts.getMd5().isEmpty() && ts.getMd5().equals(this.getSongdata().getMd5());
                    boolean matchOnSha256 = !ts.getSha256().isEmpty() && ts.getSha256().equals(this.getSongdata().getSha256());
                    if (matchOnMd5 || matchOnSha256) {
                        found = true;
                        break;
                    }
                }
                if (found) {
                    reverseLookup.add(tf.getName());
                    break;
                }
            }
        }
        return reverseLookup;
    }

	public ReplayData getChartOption() {
		return chartOption;
	}

	public void setChartOption(ReplayData chartOption) {
		this.chartOption = chartOption;
	}

	/**
	 * KEY モード毎の設定 (ターゲットスコア・ゲージオートシフト等) の参照先とするモードを返す。
	 * <ul>
	 * <li>コース: 1 曲目の読み込み時のモード (コース内でモードが混在していても 1 曲目を代表とする)</li>
	 * <li>楽曲: 読み込み時の譜面のモード (7to9 等の変換前)</li>
	 * <li>譜面未読み込み: 楽曲データのモード (なければ BEAT_7K)</li>
	 * </ul>
	 *
	 * @return 対象モード (null にはならない)
	 */
	public bms.model.Mode getConfigMode() {
		if (course != null && courseOrgmode != null) {
			return courseOrgmode;
		}
		if (orgmode != null) {
			return orgmode;
		}
		if (songdata != null) {
			for (bms.model.Mode m : bms.model.Mode.values()) {
				if (m.id == songdata.getMode()) {
					return m;
				}
			}
		}
		return bms.model.Mode.BEAT_7K;
	}

	public bms.model.Mode getOriginalMode() {
		return orgmode;
	}

	public void setOriginalMode(bms.model.Mode orgmode) {
		this.orgmode = orgmode;
	}

	public boolean isFreqOn() {
		return freqOn;
	}

	public void setFreqOn(boolean freqOn) {
		this.freqOn = freqOn;
	}

	public String getFreqString() {
		return freqString;
	}

	public void setFreqString(String freqString) {
		this.freqString = freqString;
	}

	public boolean isForceNoIRSend() {
		return forceNoIRSend;
	}

	public void setForceNoIRSend(boolean forceNoIRSend) {
		this.forceNoIRSend = forceNoIRSend;
	}

	public boolean isKeystrokeIRSendAllowed() {
		return keystrokeIRSendAllowed;
	}

	public void setKeystrokeIRSendAllowed(boolean keystrokeIRSendAllowed) {
		this.keystrokeIRSendAllowed = keystrokeIRSendAllowed;
	}

	public Future<BMSLoudnessAnalyzer.AnalysisResult> getAnalysisTask() {
		return analysisTask;
	}

	public double getFailMeasure() {
		return failMeasure;
	}

	public void setFailMeasure(double failMeasure) {
		this.failMeasure = failMeasure;
	}
}
