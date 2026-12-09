package bms.player.beatoraja;

import bms.model.BMSModel;
import bms.model.LongNote;
import bms.model.TimeLine;
import bms.player.beatoraja.ir.IRChartData;
import bms.player.beatoraja.song.SongData;

/**
 * スコア・リプレイを保存する LN モードの枠 (0:LN, 1:CN, 2:HCN, 3:HLN) を決める。
 * <p>
 * Force LNMODE が OFF の場合は従来どおり、未定義 LN を含む譜面は本体側の LN モード、それ以外は 0。
 * Force LNMODE が有効な場合は、実際にプレイした LN の種類の枠を使う。
 * <p>
 * 引数の feature は {@link SongData#getFeature()} と同じビットで表す LN 種別。
 */
public final class ScoreLnmode {

	/** Force LNMODE の参照元。null の場合は OFF と同じ扱い */
	private static volatile PlayerConfig config;

	private ScoreLnmode() {
	}

	public static void setPlayerConfig(PlayerConfig playerConfig) {
		config = playerConfig;
	}

	private static boolean isForced() {
		final PlayerConfig current = config;
		return current != null && current.getForceLnmode() != PlayerConfig.FORCE_LNMODE_OFF;
	}

	/**
	 * @param playedFeature プレイする状態の (Force LNMODE 適用後の) LN 種別
	 * @param lnmode 本体側の LN モード
	 * @param forced Force LNMODE が有効か
	 */
	static int slot(int playedFeature, int lnmode, boolean forced) {
		if ((playedFeature & SongData.FEATURE_UNDEFINEDLN) != 0) {
			return lnmode;
		}
		if (!forced) {
			return 0;
		}
		final int defined = playedFeature & SongData.longNoteFeatureMask();
		if (defined == 0 || defined == SongData.FEATURE_LONGNOTE) {
			return BMSModel.LNTYPE_LONGNOTE;
		}
		if (defined == SongData.FEATURE_CHARGENOTE) {
			return BMSModel.LNTYPE_CHARGENOTE;
		}
		if (defined == SongData.FEATURE_HELLCHARGENOTE) {
			return BMSModel.LNTYPE_HELLCHARGENOTE;
		}
		if (defined == SongData.FEATURE_HELLLONGNOTE) {
			return BMSModel.LNTYPE_HELLLONGNOTE;
		}
		// 複数の種類が混在する譜面は、本体側の LN モードの枠にする
		return lnmode;
	}

	/**
	 * 譜面本来の LN 種別から、Force LNMODE 適用後の LN 種別を返す
	 *
	 * @param playerConfig Force LNMODE と本体側の LN モードの参照元
	 * @param modeId 譜面のモードID
	 * @param feature 譜面本来の LN 種別
	 */
	static int playedFeature(PlayerConfig playerConfig, int modeId, int feature) {
		int rewritten = 0;
		if (playerConfig.getForceLnmode() == PlayerConfig.FORCE_LNMODE_ALWAYS) {
			rewritten = feature & SongData.longNoteFeatureMask();
		} else if (playerConfig.getForceLnmode() == PlayerConfig.FORCE_LNMODE_LN_TO_CN) {
			final int lnmode = playerConfig.getLnmode(modeId);
			if (lnmode == BMSModel.LNTYPE_CHARGENOTE || lnmode == BMSModel.LNTYPE_HELLCHARGENOTE) {
				rewritten = feature & (SongData.FEATURE_LONGNOTE | SongData.FEATURE_HELLLONGNOTE);
			}
		}
		return rewritten == 0 ? feature : (feature & ~rewritten) | SongData.FEATURE_UNDEFINEDLN;
	}

	/** 曲データの feature を、Force LNMODE 適用後の LN 種別に置き換えて返す */
	public static int playedFeature(SongData song) {
		final PlayerConfig current = config;
		return current != null ? playedFeature(current, song.getMode(), song.getFeature()) : song.getFeature();
	}

	/** 譜面のノーツが持つ LN 種別 */
	public static int feature(BMSModel model) {
		int feature = 0;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < tl.getLaneCount(); i++) {
				if (tl.getNote(i) instanceof LongNote ln && !ln.isDummy()) {
					feature |= switch (ln.getType()) {
						case LongNote.TYPE_LONGNOTE -> SongData.FEATURE_LONGNOTE;
						case LongNote.TYPE_CHARGENOTE -> SongData.FEATURE_CHARGENOTE;
						case LongNote.TYPE_HELLCHARGENOTE -> SongData.FEATURE_HELLCHARGENOTE;
						case LongNote.TYPE_HELLLONGNOTE -> SongData.FEATURE_HELLLONGNOTE;
						default -> SongData.FEATURE_UNDEFINEDLN;
					};
				}
			}
		}
		return feature;
	}

	/** 読み込み済み (Force LNMODE 適用後) の譜面の枠 */
	public static int of(BMSModel model, int lnmode) {
		return slot(feature(model), lnmode, isForced());
	}

	/** コース (読み込み済みの譜面群) の枠 */
	public static int of(BMSModel[] models, int lnmode) {
		int feature = 0;
		for (BMSModel model : models) {
			feature |= feature(model);
		}
		return slot(feature, lnmode, isForced());
	}

	/** 曲データ (譜面本来の LN 種別) の枠 */
	public static int of(SongData song, int lnmode) {
		return slot(playedFeature(song), lnmode, isForced());
	}

	/** IR の譜面情報 (譜面本来の LN 種別) の枠 */
	public static int of(IRChartData chart, int lnmode) {
		final int feature = (chart.hasUndefinedLN ? SongData.FEATURE_UNDEFINEDLN : 0)
				| (chart.hasLN ? SongData.FEATURE_LONGNOTE : 0)
				| (chart.hasCN ? SongData.FEATURE_CHARGENOTE : 0)
				| (chart.hasHCN ? SongData.FEATURE_HELLCHARGENOTE : 0)
				| (chart.hasHLN ? SongData.FEATURE_HELLLONGNOTE : 0);
		final PlayerConfig current = config;
		return slot(current != null && chart.mode != null ? playedFeature(current, chart.mode.id, feature) : feature,
				lnmode, isForced());
	}

	/** コース (曲データ群) の枠 */
	public static int of(SongData[] songs, int lnmode) {
		int feature = 0;
		for (SongData song : songs) {
			feature |= playedFeature(song);
		}
		return slot(feature, lnmode, isForced());
	}

	/** LN モードごとに結果が変わりうる曲かどうか (キャッシュの区分用) */
	public static boolean dependsOnLnmode(SongData song) {
		return song.hasUndefinedLongNote() || (isForced() && song.hasAnyLongNote());
	}

	/**
	 * コマンドフォルダの SQL で使う、楽曲ごとの枠を返す式
	 *
	 * @param playerConfig 参照する設定
	 * @param lnmodeSql 楽曲のモードに応じた本体側の LN モードを返す SQL 式
	 * @param modeIds 対象のモードID
	 */
	public static String sqlExpression(PlayerConfig playerConfig, String lnmodeSql, Iterable<Integer> modeIds) {
		if (playerConfig.getForceLnmode() == PlayerConfig.FORCE_LNMODE_OFF) {
			return "(CASE WHEN (song.feature & " + SongData.FEATURE_UNDEFINEDLN + ") != 0 THEN " + lnmodeSql + " ELSE 0 END)";
		}
		final int mask = SongData.longNoteFeatureMask();
		final StringBuilder sb = new StringBuilder("(CASE song.mode");
		for (int modeId : modeIds) {
			final int lnmode = playerConfig.getLnmode(modeId);
			sb.append(" WHEN ").append(modeId).append(" THEN (CASE (song.feature & ").append(mask).append(")");
			// mask の部分集合 (LN 種別の全組み合わせ) を列挙する
			for (int feature = mask; feature > 0; feature = (feature - 1) & mask) {
				final int slot = slot(playedFeature(playerConfig, modeId, feature), lnmode, true);
				if (slot != 0) {
					sb.append(" WHEN ").append(feature).append(" THEN ").append(slot);
				}
			}
			sb.append(" WHEN 0 THEN 0 ELSE 0 END)");
		}
		sb.append(" ELSE 0 END)");
		return sb.toString();
	}
}
