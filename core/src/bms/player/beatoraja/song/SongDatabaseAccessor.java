package bms.player.beatoraja.song;

/**
 * 楽曲データベースへのアクセスインターフェイス
 * 
 * @author exch
 */
public interface SongDatabaseAccessor {

	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public SongData[] getSongDatas(String key, String value);

	/**
	 * MD5/SHA256で指定した楽曲をまとめて取得する
	 * 
	 * @param hashes
	 *            楽曲のハッシュ
	 * @return
	 */
	public SongData[] getSongDatas(String[] hashes);

	/**
	 * スコアデータベース、スコアログデータベース、譜面情報データベースを跨いでSQLで問い合わせを行う
	 * 
	 * @param sql
	 *            SQL
	 * @param score
	 *            スコアデータベースのパス
	 * @param scorelog
	 *            スコアログデータベースのパス
	 * @param info
	 *            譜面情報データベースのパス
	 * @return
	 */
	public SongData[] getSongDatas(String sql, String score, String scorelog, String info);

	public void setSongDatas(SongData[] songs);

	public default void setSongReviews(SongData[] songs) {
		setSongDatas(songs);
	}

	public SongData[] getSongDatasByText(String text);

	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public FolderData[] getFolderDatas(String key, String value);

	/**
	 * データベースを更新する
	 * 
	 * @param updatepath
	 *            更新するフォルダのパス。全更新する場合はnull
	 * @param updateAll
	 *            更新の必要がないものも更新するかどうか
	 */
	public void updateSongDatas(String updatepath, String[] bmsroot, boolean updateAll, boolean updateParentWhenMissing, SongInformationAccessor info);

	void updateSongDatas(String updatePath, String[] bmsroot, boolean updateAll, boolean updateParentWhenMissing, SongInformationAccessor info, SongDatabaseUpdateListener listener);

	/**
	 * 譜面の不足リソース詳細を返す。欠損なし・未チェック・未対応DBの場合は null。
	 */
	default ResourceCheck getResourceCheck(String path) {
		return null;
	}

	/** リソースチェック結果と対応する song.content フラグを保存する。 */
	default void setResourceCheck(String path, ResourceCheck check) {
	}

	/** まだリソースチェックされていない譜面のパス一覧を返す。 */
	default java.util.List<String> getResourceUncheckedPaths(int limit) {
		return java.util.Collections.emptyList();
	}

	/**
	 * 未チェックの譜面を最大 {@code limit} 件チェックして結果を保存する。処理件数を返す。
	 */
	default int checkUncheckedResources(int limit) {
		return checkUncheckedResources(limit, () -> false);
	}

	/**
	 * 未チェックの譜面を最大 {@code limit} 件チェックして結果を保存する。
	 * {@code paused} が true の間は途中中断する。
	 */
	default int checkUncheckedResources(int limit, java.util.function.BooleanSupplier paused) {
		return 0;
	}

	/** リソースチェック未実施の譜面数を返す。 */
	default int countUncheckedResourceSongs() {
		return 0;
	}

	/** #WAV または #BMP ファイルが不足している譜面数を返す。 */
	default int countMissingResourceSongs() {
		return 0;
	}
}
