package bms.player.beatoraja.song;

import java.beans.IntrospectionException;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import java.nio.file.FileVisitResult;
import java.nio.file.InvalidPathException;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import bms.player.beatoraja.Config.SongArchiveExtractMode;
import bms.player.beatoraja.SQLiteDatabaseAccessor;
import bms.player.beatoraja.SQLiteDatabaseRepairer;
import bms.player.beatoraja.song.archive.SongArchives;
import bms.player.beatoraja.Validatable;
import javafx.util.Pair;
import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.apache.commons.dbutils.handlers.ColumnListHandler;
import org.apache.commons.dbutils.handlers.MapListHandler;
import org.apache.commons.dbutils.handlers.ScalarHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteConfig.SynchronousMode;
import org.sqlite.SQLiteDataSource;

import bms.model.*;

/**
 * 楽曲データベースへのアクセスクラス
 * 
 * @author exch
 */
public class SQLiteSongDatabaseAccessor extends SQLiteDatabaseAccessor implements SongDatabaseAccessor {
	private static final Logger logger = LoggerFactory.getLogger(SQLiteSongDatabaseAccessor.class);

	private SQLiteDataSource ds;

	private final Path root;

	private final ResultSetHandler<List<SongData>> songhandler = new BeanListHandler<SongData>(SongData.class);
	private final ResultSetHandler<List<FolderData>> folderhandler = new BeanListHandler<FolderData>(FolderData.class);

	private final QueryRunner qr;

	private final SongReviewAccessor reviewdb;

	private final String reviewpath;

	private Map<String, SongReview> songReviewCache = Collections.emptyMap();

	private boolean songReviewCacheLoaded;
	
	private List<SongDatabaseAccessorPlugin> plugins = new ArrayList();
	/**
	 * Used in updateSongDatas and it's variants. This design is based on an assumption that we cannot delete an
	 * directory at runtime. Therefore, we can cache the result of the parent directory's existence so we don't
	 * have to query it every time we updating the inner directory
	 */
	private Set<String> checkedParent = new HashSet<>();
	private boolean scanSongArchives;
	private SongArchiveExtractMode songArchiveExtractMode = SongArchiveExtractMode.NO_TEMPORARY_FILES;
	
	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot) throws ClassNotFoundException {
		this(filepath, bmsroot, false, SongArchiveExtractMode.NO_TEMPORARY_FILES, null);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath) throws ClassNotFoundException {
		this(filepath, bmsroot, false, SongArchiveExtractMode.NO_TEMPORARY_FILES, reviewpath);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, boolean scanSongArchives,
			SongArchiveExtractMode songArchiveExtractMode) throws ClassNotFoundException {
		this(filepath, bmsroot, scanSongArchives, songArchiveExtractMode, null);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, boolean scanSongArchives,
			SongArchiveExtractMode songArchiveExtractMode, String reviewpath) throws ClassNotFoundException {
		super(new Table("folder", 
				new Column("title", "TEXT"),
				new Column("subtitle", "TEXT"),
				new Column("command", "TEXT"),
				new Column("path", "TEXT", 0, 1),
				new Column("banner", "TEXT"),
				new Column("parent", "TEXT"),
				new Column("type", "INTEGER"),
				new Column("date", "INTEGER"),
				new Column("adddate", "INTEGER"),
				new Column("max", "INTEGER")
				),
				new Table("song",
						new Column("md5", "TEXT", 1, 0),
						new Column("sha256", "TEXT", 1, 0),
						new Column("title", "TEXT"),
						new Column("subtitle", "TEXT"),
						new Column("genre", "TEXT"),
						new Column("artist", "TEXT"),
						new Column("subartist", "TEXT"),
						new Column("tag", "TEXT"),
						new Column("path", "TEXT", 0, 1),
						new Column("folder", "TEXT"),
						new Column("stagefile", "TEXT"),
						new Column("banner", "TEXT"),
						new Column("backbmp", "TEXT"),
						new Column("preview", "TEXT"),
						new Column("parent", "TEXT"),
						new Column("level", "INTEGER"),
						new Column("difficulty", "INTEGER"),
						new Column("maxbpm", "INTEGER"),
						new Column("minbpm", "INTEGER"),
						new Column("length", "INTEGER"),
						new Column("mode", "INTEGER"),
						new Column("judge", "INTEGER"),
						new Column("feature", "INTEGER"),
						new Column("content", "INTEGER"),
						new Column("date", "INTEGER"),
						new Column("favorite", "INTEGER"),
						new Column("adddate", "INTEGER"),
						new Column("notes", "INTEGER"),
						new Column("charthash", "TEXT")
						),
				new Table("song_resource",
						new Column("path", "TEXT", 1, 1),
						new Column("version", "INTEGER"),
						new Column("checkdate", "INTEGER"),
						new Column("sound_events", "INTEGER"),
						new Column("sound_missing_events", "INTEGER"),
						new Column("bga_refs", "INTEGER"),
						new Column("bga_missing", "INTEGER"),
						new Column("files", "TEXT")
						));
		
		Class.forName("org.sqlite.JDBC");
		SQLiteConfig conf = new SQLiteConfig();
		conf.setSharedCache(true);
		conf.setSynchronous(SynchronousMode.OFF);
		// conf.setJournalMode(JournalMode.MEMORY);
		ds = new SQLiteDataSource(conf);
		ds.setUrl("jdbc:sqlite:" + filepath);
		qr = createRepairableQueryRunner(ds, filepath, SQLiteDatabaseRepairer.IntegrityCheckMode.QUICK);
		this.reviewpath = reviewpath;
		reviewdb = reviewpath != null && reviewpath.length() > 0 ? new SongReviewAccessor(reviewpath) : null;
		root = Paths.get(".");
		createTable();
		migrateLegacySongReviews();
		setArchiveConfig(scanSongArchives, songArchiveExtractMode);
	}

	public void setArchiveConfig(boolean scanSongArchives, SongArchiveExtractMode songArchiveExtractMode) {
		this.scanSongArchives = scanSongArchives;
		this.songArchiveExtractMode = songArchiveExtractMode != null ? songArchiveExtractMode
				: SongArchiveExtractMode.NO_TEMPORARY_FILES;
	}
		
	public void addPlugin(SongDatabaseAccessorPlugin plugin) {
		plugins.add(plugin);
	}

	/** song.content のうちリソースチェックが管理するビット */
	static final int RESOURCE_CONTENT_MASK = SongData.CONTENT_MISSING_SOUND | SongData.CONTENT_MISSING_BGA
			| SongData.CONTENT_MISSING_IMAGE | SongData.CONTENT_RESOURCE_CHECKED;

	private static final String RESOURCE_COLUMNS = "sound_events, sound_missing_events, bga_refs, bga_missing, files";

	private static final ResultSetHandler<ResourceCheck> resourcehandler = rs -> {
		if (!rs.next()) {
			return null;
		}
		return new ResourceCheck(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4),
				ResourceCheck.parseMissing(rs.getString(5)));
	};

	@Override
	public ResourceCheck getResourceCheck(String path) {
		try {
			return qr.query("SELECT " + RESOURCE_COLUMNS + " FROM song_resource WHERE path = ?", resourcehandler, path);
		} catch (SQLException e) {
			logger.warn("リソースチェック結果の読み込み失敗 : {}", e.getMessage());
			return null;
		}
	}

	@Override
	public void setResourceCheck(String path, ResourceCheck check) {
		try (Connection conn = ds.getConnection()) {
			conn.setAutoCommit(false);
			writeResourceCheck(qr, conn, path, check, Calendar.getInstance().getTimeInMillis() / 1000);
			qr.update(conn, "UPDATE song SET content = (content & ?) | ? WHERE path = ?", ~RESOURCE_CONTENT_MASK,
					check.applyContent(0), path);
			conn.commit();
		} catch (SQLException e) {
			logger.warn("リソースチェック結果の書き込み失敗 : {}", e.getMessage());
		}
	}

	private static void writeResourceCheck(QueryRunner qr, Connection conn, String path, ResourceCheck check, long time)
			throws SQLException {
		if (check.isComplete()) {
			qr.update(conn, "DELETE FROM song_resource WHERE path = ?", path);
		} else {
			qr.update(conn, "INSERT OR REPLACE INTO song_resource "
					+ "(path, version, checkdate, sound_events, sound_missing_events, bga_refs, bga_missing, files) "
					+ "VALUES(?,?,?,?,?,?,?,?)", path, ResourceCheck.VERSION, time, check.getSoundEvents(),
					check.getSoundMissingEvents(), check.getBgaRefs(), check.getBgaMissing(), check.toJson());
		}
	}

	private void finishResourceUpdate(Connection conn) throws SQLException {
		qr.update(conn, "DELETE FROM song_resource WHERE path NOT IN (SELECT path FROM song)");
		final Number missing = qr.query(conn, "SELECT COUNT(*) FROM song WHERE (content & ?) != 0",
				new ScalarHandler<Number>(), SongData.CONTENT_MISSING_RESOURCE);
		final Number unchecked = qr.query(conn, "SELECT COUNT(*) FROM song WHERE (content & ?) = 0",
				new ScalarHandler<Number>(), SongData.CONTENT_RESOURCE_CHECKED);
		logger.info("リソース不足の譜面 : {} / 未チェック : {}",
				missing != null ? missing.intValue() : 0, unchecked != null ? unchecked.intValue() : 0);
	}

	@Override
	public List<String> getResourceUncheckedPaths(int limit) {
		try {
			return qr.query("SELECT path FROM song WHERE (content & ?) = 0 LIMIT ?", new ColumnListHandler<String>(1),
					SongData.CONTENT_RESOURCE_CHECKED, limit);
		} catch (SQLException e) {
			logger.warn("未チェック譜面一覧の読み込み失敗 : {}", e.getMessage());
			return Collections.emptyList();
		}
	}

	@Override
	public int checkUncheckedResources(int limit, java.util.function.BooleanSupplier paused) {
		final List<String> paths = getResourceUncheckedPaths(limit);
		if (paths.isEmpty()) {
			return 0;
		}
		final Map<Path, FolderLookup> lookups = new java.util.concurrent.ConcurrentHashMap<>();
		final long now = Calendar.getInstance().getTimeInMillis() / 1000;
		int processed = 0;
		try (Connection conn = ds.getConnection()) {
			conn.setAutoCommit(false);
			for (String pathname : paths) {
				if (paused != null && paused.getAsBoolean()) {
					break;
				}
				Path p;
				try {
					p = Paths.get(pathname);
					if (!p.isAbsolute()) {
						p = root.resolve(p);
					}
				} catch (InvalidPathException e) {
					continue;
				}
				BMSModel model = decodeChartForResourceCheck(p, pathname);
				if (model == null) {
					// デコード不可の譜面はチェック済みビットのみ立てて無限再試行を防ぐ
					qr.update(conn, "UPDATE song SET content = content | ? WHERE path = ?",
							SongData.CONTENT_RESOURCE_CHECKED, pathname);
					processed++;
					continue;
				}
				FolderLookup[] shared = new FolderLookup[1];
				if (!SongArchives.isVirtualPath(p) && p.getParent() != null) {
					shared[0] = lookups.computeIfAbsent(p.getParent(), FolderLookup::new);
				}
				ResourceCheck check = checkResources(model, p, shared, pathname);
				if (check != null) {
					writeResourceCheck(qr, conn, pathname, check, now);
					qr.update(conn, "UPDATE song SET content = (content & ?) | ? WHERE path = ?",
							~RESOURCE_CONTENT_MASK, check.applyContent(0), pathname);
				}
				processed++;
			}
			conn.commit();
		} catch (SQLException e) {
			logger.warn("未チェック譜面のリソースチェック失敗 : {}", e.getMessage());
		}
		return processed;
	}

	@Override
	public int countUncheckedResourceSongs() {
		try {
			final Number count = qr.query("SELECT COUNT(*) FROM song WHERE (content & ?) = 0",
					new ScalarHandler<Number>(), SongData.CONTENT_RESOURCE_CHECKED);
			return count != null ? count.intValue() : 0;
		} catch (SQLException e) {
			logger.warn("未チェック譜面数の取得失敗 : {}", e.getMessage());
			return 0;
		}
	}

	@Override
	public int countMissingResourceSongs() {
		try {
			final Number count = qr.query("SELECT COUNT(*) FROM song WHERE (content & ?) != 0",
					new ScalarHandler<Number>(), SongData.CONTENT_MISSING_RESOURCE);
			return count != null ? count.intValue() : 0;
		} catch (SQLException e) {
			logger.warn("リソース不足譜面数の取得失敗 : {}", e.getMessage());
			return 0;
		}
	}

	private static BMSModel decodeChartForResourceCheck(Path path, String pathname) {
		try {
			final String lower = pathname.toLowerCase(Locale.ROOT);
			if (lower.endsWith(".bmson")) {
				SongResource resource = SongResources.fromPath(path);
				return new BMSONDecoder(BMSModel.LNTYPE_LONGNOTE).decode(new ChartInformation(new ChartSource() {
					@Override
					public String location() {
						return resource.displayPath();
					}

					@Override
					public java.io.InputStream openStream() throws IOException {
						return resource.openStream();
					}
				}, BMSModel.LNTYPE_LONGNOTE, null));
			} else if (lower.endsWith(".osu")) {
				if (SongArchives.isVirtualPath(path)) {
					SongResource resource = SongResources.fromPath(path);
					return new OSUDecoder(BMSModel.LNTYPE_LONGNOTE).decode(new ChartInformation(new ChartSource() {
						@Override
						public String location() {
							return resource.displayPath();
						}

						@Override
						public java.io.InputStream openStream() throws IOException {
							return resource.openStream();
						}
					}, BMSModel.LNTYPE_LONGNOTE, null));
				}
				return new OSUDecoder(BMSModel.LNTYPE_LONGNOTE).decode(path);
			} else {
				if (SongArchives.isVirtualPath(path)) {
					return new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(SongArchives.readEntry(path), false, null);
				}
				return new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(path);
			}
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	private static ResourceResolver.Lookup resourceLookup(Path chartPath, FolderLookup[] sharedLookup) {
		if (SongArchives.isVirtualPath(chartPath)) {
			return ResourceResolver.Lookup.of(SongResources.fromPath(chartPath).parent());
		}
		if (sharedLookup[0] == null && chartPath.getParent() != null) {
			sharedLookup[0] = new FolderLookup(chartPath.getParent());
		}
		return sharedLookup[0] != null ? sharedLookup[0]
				: ResourceResolver.Lookup.of(SongResources.fromPath(chartPath).parent());
	}

	private static ResourceCheck checkResources(BMSModel model, Path chartPath, FolderLookup[] sharedLookup, String pathname) {
		try {
			return ResourceChecker.check(model, resourceLookup(chartPath, sharedLookup));
		} catch (IOException | RuntimeException e) {
			logger.warn("リソースチェック失敗 : {} : {}", pathname, e.getMessage());
			return null;
		}
	}
	
	/**
	 * 楽曲データベースを初期テーブルを作成する。 すでに初期テーブルを作成している場合は何もしない。
	 */
	private void createTable() {
		try {
			// songテーブル作成(存在しない場合)
			validate(qr);
			
			if(qr.query("PRAGMA TABLE_INFO(song)", new MapListHandler()).stream().anyMatch(m -> m.get("name").equals("sha256") && (int)(m.get("pk")) == 1)) {
				qr.update("ALTER TABLE [song] RENAME TO [old_song]");
				validate(qr);
				qr.update("INSERT INTO song SELECT "
						+ "md5, sha256, title, subtitle, genre, artist, subartist, tag, path,"
						+ "folder, stagefile, banner, backbmp, preview, parent, level, difficulty,"
						+ "maxbpm, minbpm, length, mode, judge, feature, content,"
						+ "date, favorite, notes, adddate, charthash "
						+ "FROM old_song GROUP BY path HAVING MAX(adddate)");
				qr.update("DROP TABLE old_song");
			}
			createIndexes();
		} catch (SQLException e) {
			logger.error("楽曲データベース初期化中の例外:{}", e.getMessage());
		}
	}

	private void createIndexes() throws SQLException {
		qr.update("CREATE INDEX IF NOT EXISTS idx_song_folder ON song(folder)");
		qr.update("CREATE INDEX IF NOT EXISTS idx_song_sha256 ON song(sha256)");
		qr.update("CREATE INDEX IF NOT EXISTS idx_folder_parent ON folder(parent)");
	}

	/**
	 * 実行時の自動修復後にテーブル定義に加えてインデックスも再作成する
	 */
	@Override
	protected void onDatabaseRepaired(QueryRunner qr) throws SQLException {
		super.onDatabaseRepaired(qr);
		qr.update("CREATE INDEX IF NOT EXISTS idx_song_folder ON song(folder)");
		qr.update("CREATE INDEX IF NOT EXISTS idx_song_sha256 ON song(sha256)");
		qr.update("CREATE INDEX IF NOT EXISTS idx_folder_parent ON folder(parent)");
	}

	private void migrateLegacySongReviews() {
		if (reviewdb == null) {
			return;
		}
		try {
			List<SongData> legacyReviews = qr.query(
					"SELECT sha256, tag, favorite FROM song WHERE (tag IS NOT NULL AND tag != '') OR favorite > 0",
					songhandler);
			Map<String, SongReview> existingReviews = reviewdb.getSongReviews();
			List<SongData> migrationTargets = new ArrayList<>();
			for (SongData legacyReview : legacyReviews) {
				SongReview existingReview = existingReviews.get(legacyReview.getSha256());
				SongReview review = existingReview != null ? existingReview : new SongReview();
				review.setSha256(legacyReview.getSha256());
				boolean migrate = false;
				if ((review.getTag() == null || review.getTag().length() == 0)
						&& legacyReview.getTag() != null && legacyReview.getTag().length() > 0) {
					review.setTag(legacyReview.getTag());
					migrate = true;
				}
				if (review.getFavorite() == 0 && legacyReview.getFavorite() > 0) {
					review.setFavorite(legacyReview.getFavorite());
					migrate = true;
				}
				if (migrate) {
					legacyReview.setSongReview(review);
					migrationTargets.add(legacyReview);
				}
			}
			reviewdb.setSongReviews(migrationTargets.toArray(new SongData[0]));
			qr.update("UPDATE song SET favorite = 0 WHERE favorite > 0");
			songReviewCacheLoaded = false;
		} catch (SQLException e) {
			logger.error("楽曲評価データ移行中の例外:{}", e.getMessage());
		}
	}

	private SongData[] toSongDataArray(List<SongData> songs) {
		List<SongData> validSongs = Validatable.removeInvalidElements(songs);
		applySongReviews(validSongs);
		return validSongs.toArray(new SongData[validSongs.size()]);
	}

	private void applySongReviews(List<SongData> songs) {
		if (songs == null || songs.size() == 0) {
			return;
		}
		Map<String, SongReview> reviews = reviewdb != null ? getSongReviews() : Collections.emptyMap();
		for (SongData song : songs) {
			SongReview review = reviews.get(song.getSha256());
			if (review == null) {
				review = new SongReview();
				review.setSha256(song.getSha256());
			}
			song.setSongReview(review);
		}
	}

	private Map<String, SongReview> getSongReviews() {
		if (reviewdb == null) {
			return Collections.emptyMap();
		}
		if (!songReviewCacheLoaded) {
			songReviewCache = reviewdb.getSongReviews();
			songReviewCacheLoaded = true;
		}
		return songReviewCache;
	}

	private String getReviewedSongSource() {
		if (reviewpath == null || reviewpath.length() == 0) {
			return "song";
		}
		return "(SELECT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,"
				+ "COALESCE(review.tag, '') AS tag, path, folder, stagefile, banner, backbmp, preview, parent,"
				+ "level, difficulty, maxbpm, minbpm, length, mode, judge, feature, content, song.date AS date,"
				+ "COALESCE(review.favorite, 0) AS favorite, adddate, notes, charthash"
				+ " FROM song LEFT OUTER JOIN reviewdb.review AS review ON song.sha256 = review.sha256)";
	}

	
	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public SongData[] getSongDatas(String key, String value) {
		try {
			final List<SongData> m = qr.query("SELECT * FROM song WHERE " + key + " = ?", songhandler, value);
			return toSongDataArray(m);
		} catch (Exception e) {
			e.printStackTrace();
			logger.error("song.db更新時の例外:{}", e.getMessage());
		}
		return SongData.EMPTY;
	}

	/**
	 * MD5/SHA256で指定した楽曲をまとめて取得する
	 * 
	 * @param hashes
	 *            楽曲のMD5/SHA256
	 * @return 取得した楽曲
	 */
	public SongData[] getSongDatas(String[] hashes) {
		try {
			// 16 進以外は保存済みのハッシュと一致し得ないので、SQL に入れない(難易度表など外部の値をそのまま埋め込まない)。
			final List<String> valid = Stream.of(hashes).filter(SQLiteSongDatabaseAccessor::isHexHash).toList();
			List<SongData> m = queryByHashes(qr, valid, group -> {
				var bySha256 = group.stream().collect(Collectors.partitioningBy(hash -> hash.length() > 32));
				return "SELECT * FROM song WHERE md5 IN (" + quoteHashes(bySha256.get(false)) + ") OR sha256 IN ("
						+ quoteHashes(bySha256.get(true)) + ")";
			}, songhandler);
			// MD5 と SHA-256 の両方で指定された曲は、分けた検索の両方から返り得るため重複を除去する。
			final Set<String> paths = new HashSet<>();
			m.removeIf(song -> song.getPath() != null && !paths.add(song.getPath()));

			// 検索並び順保持。位置の表を一度だけ作り、重複したハッシュは最後の位置、SHA-256 と MD5 の小さい方で安定降順に並べる。
			List<SongData> sorted = sortByHashPosition(m, hashes);

			return toSongDataArray(sorted);
		} catch (Exception e) {
			e.printStackTrace();
			logger.error("song.db更新時の例外:{}", e.getMessage());
		}

		return SongData.EMPTY;
	}

	/** 16 進数文字列（1〜64文字）かどうかを判定する */
	public static boolean isHexHash(String hash) {
		if (hash == null || hash.isEmpty() || hash.length() > 64) {
			return false;
		}
		for (int i = 0; i < hash.length(); i++) {
			char c = hash.charAt(i);
			if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F')) {
				return false;
			}
		}
		return true;
	}

	static List<SongData> sortByHashPosition(List<SongData> songs, String[] hashes) {
		final Map<String, Integer> lastPosition = new HashMap<>(hashes.length * 2);
		for (int i = 0; i < hashes.length; i++) {
			lastPosition.put(hashes[i], i);
		}
		final Map<SongData, Integer> rank = new IdentityHashMap<>(songs.size() * 2);
		for (SongData song : songs) {
			Integer sha256 = lastPosition.get(song.getSha256());
			Integer md5 = lastPosition.get(song.getMd5());
			rank.put(song, Math.min(sha256 != null ? sha256 : Integer.MAX_VALUE, md5 != null ? md5 : Integer.MAX_VALUE));
		}
		final List<SongData> sorted = new ArrayList<>(songs);
		sorted.sort((a, b) -> Integer.compare(rank.get(b), rank.get(a)));
		return sorted;
	}

	private String insertGroupBy(String sql) {
		if (sql == null) return "1 = 1 GROUP BY song.sha256";
		String upper = sql.toUpperCase();
		if (upper.contains("GROUP BY")) {
			return sql;
		}
		int orderByIdx = upper.indexOf("ORDER BY");
		int limitIdx = upper.indexOf("LIMIT");

		int insertIdx = sql.length();
		if (orderByIdx >= 0) {
			insertIdx = orderByIdx;
		} else if (limitIdx >= 0) {
			insertIdx = limitIdx;
		}

		return sql.substring(0, insertIdx) + " GROUP BY song.sha256 " + sql.substring(insertIdx);
	}

	public SongData[] getSongDatas(String sql, String score, String scorelog, String info) {
      	try (Connection conn = qr.getDataSource().getConnection()) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("ATTACH DATABASE '" + score + "' as scoredb");
                stmt.execute("ATTACH DATABASE '" + scorelog + "' as scorelogdb");
                if (reviewpath != null && reviewpath.length() > 0) {
                    stmt.execute("ATTACH DATABASE '" + reviewpath + "' as reviewdb");
                }
                List<SongData> m = new ArrayList<>();
                String songSource = getReviewedSongSource();

                if(info != null) {
                    stmt.execute("ATTACH DATABASE '" + info + "' as infodb");
                    String s = "SELECT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,path,folder,stagefile,banner,backbmp,parent,song.level AS level,difficulty,"
                            + "maxbpm,minbpm,song.mode AS mode, judge, feature, content, song.date AS date, favorite, song.notes AS notes, adddate, preview, length, charthash"
                            + " FROM " + songSource + " AS song INNER JOIN (information LEFT OUTER JOIN (score LEFT OUTER JOIN scorelog ON score.sha256 = scorelog.sha256) ON information.sha256 = score.sha256) "
                            + "ON song.sha256 = information.sha256 WHERE " + insertGroupBy(sql);
                    ResultSet rs = stmt.executeQuery(s);
                    m = songhandler.handle(rs);
    				// System.out.println(s + " -> result : " + m.size());
                    stmt.execute("DETACH DATABASE infodb");
                } else {
                    String s = "SELECT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,path,folder,stagefile,banner,backbmp,parent,song.level AS level,difficulty,"
                            + "maxbpm,minbpm,song.mode AS mode, judge, feature, content, song.date AS date, favorite, song.notes AS notes, adddate, preview, length, charthash"
                            + " FROM " + songSource + " AS song LEFT OUTER JOIN (score LEFT OUTER JOIN scorelog ON score.sha256 = scorelog.sha256) ON song.sha256 = score.sha256 WHERE " + insertGroupBy(sql);
                    ResultSet rs = stmt.executeQuery(s);
                    m = songhandler.handle(rs);
                }
                if (reviewpath != null && reviewpath.length() > 0) {
                    stmt.execute("DETACH DATABASE reviewdb");
                }
                stmt.execute("DETACH DATABASE scorelogdb");
                stmt.execute("DETACH DATABASE scoredb");
                return toSongDataArray(m);
            } catch(Throwable e) {
                e.printStackTrace();
            }
		} catch(Throwable e) {
			e.printStackTrace();			
		}

		return SongData.EMPTY;

	}

	public SongData[] getSongDatasByText(String text) {
		try {
			List<SongData> m = qr.query(
					"SELECT * FROM song WHERE rtrim(title||' '||subtitle||' '||artist||' '||subartist||' '||genre) LIKE ?"
							+ " GROUP BY sha256",songhandler, "%" + text + "%");
			return toSongDataArray(m);
		} catch (Exception e) {
			logger.error("song.db更新時の例外:{}", e.getMessage());
		}

		return SongData.EMPTY;
	}
	
	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public FolderData[] getFolderDatas(String key, String value) {
		try {
			final List<FolderData> m = qr.query("SELECT * FROM folder WHERE " + key + " = ?", folderhandler, value);
			return m.toArray(new FolderData[m.size()]);
		} catch (Exception e) {
			logger.error("song.db更新時の例外:{}", e.getMessage());
		}

		return FolderData.EMPTY;
	}

	/**
	 * 楽曲を更新する
	 * 
	 * @param songs 更新する楽曲
	 */
	public void setSongDatas(SongData[] songs) {
		if (reviewdb != null) {
			reviewdb.setSongReviews(songs);
			songReviewCacheLoaded = false;
		}
		try (Connection conn = qr.getDataSource().getConnection()){
			conn.setAutoCommit(false);

			for (SongData sd : songs) {
				this.insert(qr, conn, "song", sd);
			}
			conn.commit();
			conn.close();
		} catch (Exception e) {
			logger.error("song.db更新時の例外:{}", e.getMessage());
		}
	}

	public void setSongReviews(SongData[] songs) {
		if (reviewdb != null) {
			reviewdb.setSongReviews(songs);
			songReviewCacheLoaded = false;
		} else {
			for (SongData song : songs) {
				if (song != null) {
					song.setFavorite(song.getSongReview().getFavorite());
				}
			}
			setSongDatas(songs);
		}
	}

	/**
	 * データベースを更新する
	 * 
	 * @param path
	 *            LR2のルートパス
	 */
	public void updateSongDatas(String path, String[] bmsroot, boolean updateAll, boolean updateParentWhenMissing, SongInformationAccessor info) {
		updateSongDatas(path, bmsroot, updateAll, updateParentWhenMissing, info, new SongDatabaseUpdateListener());
	}

	/**
	 * @param listener must be provided, cannot be null
	 */
	public void updateSongDatas(String path, String[] bmsroot, boolean updateAll, boolean updateParentWhenMissing, SongInformationAccessor info, SongDatabaseUpdateListener listener) {
		if(bmsroot == null || bmsroot.length == 0) {
			logger.warn("楽曲ルートフォルダが登録されていません");
			return;
		}
		if (path != null && SongArchives.isVirtualPath(Paths.get(path))) {
			Path archive = SongArchives.archivePath(Paths.get(path));
			if (archive != null && archive.getParent() != null) {
				path = archive.getParent().toString();
			}
		}
		if (updateParentWhenMissing) {
			String parent = Paths.get(path).toAbsolutePath().getParent().toString();
			if (!checkedParent.contains(parent)) {
				try {
					List<FolderData> folders = qr.query("SELECT * FROM folder WHERE path = '" + parent + "'", folderhandler);
					if (folders.isEmpty()) {
						// We're updating an inner bms directory and it's parent it's not present
						// Therefore, we need to hijack the parameter 'path' to it's parent directory to correctly
						// setup the folder hierarchy
						path = parent;
						checkedParent.add(parent);
					}
				} catch (Exception e) {
					logger.error("song.db更新時の例外:{}", e.getMessage());
					return ;
				}
			}
		}
		SongDatabaseUpdater updater = new SongDatabaseUpdater(updateAll, bmsroot, info);
		updater.updateSongDatas(path == null ? Stream.of(bmsroot).map(p -> Paths.get(p)) : Stream.of(Paths.get(path)), listener);
	}
	
	/**
	 * song database更新用クラス
	 * 
	 * @author exch
	 */
	class SongDatabaseUpdater {

		private final boolean updateAll;
		private final String[] bmsroot;

		private SongInformationAccessor info;

		public SongDatabaseUpdater(boolean updateAll, String[] bmsroot, SongInformationAccessor info) {
			this.updateAll = updateAll;
			this.bmsroot = bmsroot;
			this.info = info;
		}

		/**
		 * データベースを更新する
		 * 
		 * @param paths
		 *            更新するディレクトリ(ルートディレクトリでなくても可)
		 */
		public void updateSongDatas(Stream<Path> paths, SongDatabaseUpdateListener listener) {
			long time = System.currentTimeMillis();
			SongDatabaseUpdaterProperty property = new SongDatabaseUpdaterProperty(Calendar.getInstance().getTimeInMillis() / 1000, info, listener);
			if(info != null) {
				info.startUpdate();
			}
			try (Connection conn = ds.getConnection()) {
				property.conn = conn;
				conn.setAutoCommit(false);
				// 楽曲のタグ,FAVORITEの保持
				if (reviewdb != null) {
					for (Map.Entry<String, SongReview> entry : getSongReviews().entrySet()) {
						SongReview review = entry.getValue();
						if (review.getTag() != null && review.getTag().length() > 0) {
							property.tags.put(entry.getKey(), review.getTag());
						}
					}
				} else {
					for (SongData record : qr.query(conn, "SELECT sha256, tag, favorite FROM song", songhandler)) {
						if (record.getTag() != null && record.getTag().length() > 0) {
							property.tags.put(record.getSha256(), record.getTag());
						}
						if (record.getFavorite() > 0) {
							property.favorites.put(record.getSha256(), record.getFavorite());
						}
					}
				}
				if(updateAll) {
					qr.update(conn, "DELETE FROM folder");					
					qr.update(conn, "DELETE FROM song");
				} else {
					// ルートディレクトリに含まれないフォルダの削除
					StringBuilder dsql = new StringBuilder();
					Object[] param = new String[bmsroot.length];
					for (int i = 0; i < bmsroot.length; i++) {
						dsql.append("path NOT LIKE ?");
						param[i] = bmsroot[i] + "%";
						if (i < bmsroot.length - 1) {
							dsql.append(" AND ");
						}
					}
					
					qr.update(conn,
							"DELETE FROM folder WHERE path NOT LIKE 'LR2files%' AND path NOT LIKE '%.lr2folder' AND "
									+ dsql.toString(), param);
					qr.update(conn, "DELETE FROM song WHERE " + dsql.toString(), param);					
				}

				paths.parallel().forEach((p) -> {
					try {
						if (scanSongArchives && songArchiveExtractMode == SongArchiveExtractMode.SONG_DIRECTORY) {
							migrateSongArchives(p, property.conn);
						}
						BMSFolder folder = new BMSFolder(p, bmsroot);
						folder.processDirectory(property);
					} catch (IOException | SQLException | IllegalArgumentException | ReflectiveOperationException | IntrospectionException e) {
						logger.error("楽曲データベース更新時の例外:{}", e.getMessage());
					}
				});
				finishResourceUpdate(conn);
				conn.commit();
			} catch (Exception e) {
				logger.error("楽曲データベース更新時の例外:{}", e.getMessage());
				e.printStackTrace();
			}

			if(info != null) {
				info.endUpdate();
			}
			long nowtime = System.currentTimeMillis();
			logger.info("楽曲更新完了 : Time - {} 1曲あたりの時間 - {}", nowtime - time, property.listener.getBMSFilesCount() > 0 ? (nowtime - time) / property.listener.getBMSFilesCount() : "不明");
		}

		private void migrateSongArchives(Path start, Connection conn) throws IOException, SQLException {
			List<Path> archives = new ArrayList<>();
			Files.walkFileTree(start, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
					if (!directory.equals(start) && isHidden(directory)) {
						return FileVisitResult.SKIP_SUBTREE;
					}
					return SongArchives.isArchiveStorageDirectory(directory) ? FileVisitResult.SKIP_SUBTREE
							: FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
					if (isHidden(file)) {
						return FileVisitResult.CONTINUE;
					}
					if (SongArchives.isSupportedArchive(file)) {
						archives.add(file);
					}
					return FileVisitResult.CONTINUE;
				}
			});

			for (Path archive : archives) {
				try {
					Path normalizedArchive = archive.toAbsolutePath().normalize();
					Path destination = SongArchives.expandToSongDirectory(normalizedArchive);
					deleteArchiveRecords(conn, normalizedArchive);
					logger.info("楽曲アーカイブを展開しました : {} -> {}", archive, destination);
				} catch (IOException e) {
					logger.warn("楽曲アーカイブ展開失敗:{} : {}", archive, e.getMessage());
				}
			}
		}

		private void deleteArchiveRecords(Connection conn, Path archive) throws SQLException {
			String pathPrefix = escapeLike(archive.toString()) + "!%";
			qr.update(conn, "DELETE FROM song WHERE path LIKE ? ESCAPE '\\'", pathPrefix);
			qr.update(conn, "DELETE FROM folder WHERE path LIKE ? ESCAPE '\\'", pathPrefix);
		}

		private String escapeLike(String value) {
			return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		}

	}
	
	private class BMSFolder {
		
		public final Path path;
		public boolean updateFolder = true;
		private boolean txt = false;
		private final List<Path> bmsfiles = new ArrayList<Path>();
		private final List<BMSFolder> dirs = new ArrayList<BMSFolder>();
		private String previewpath = null;
		private final String[] bmsroot;

		private final Set<String> archiveEntries = new HashSet<>();
		private final long archiveLastModifiedTime;
		private final String title;
		private final boolean isArchive;

		public BMSFolder(Path path, String[] bmsroot) {
			this(path, bmsroot, -1, path.getFileName().toString(), false);
		}

		public BMSFolder(Path path, String[] bmsroot, long archiveLastModifiedTime, String title, boolean isArchive) {
			this.path = path;
			this.bmsroot = bmsroot;
			this.archiveLastModifiedTime = archiveLastModifiedTime;
			this.title = title;
			this.isArchive = isArchive;
		}

		private void addArchiveFiles(Path archive, SongArchives.ArchiveContents contents) {
			String autoPreviewFile = null;
			for (String entry : contents.entries()) {
				if (isHiddenEntry(entry)) {
					continue;
				}
				if (contents.rootDirectory() != null && !entry.startsWith(contents.rootDirectory() + "/")) {
					continue;
				}
				String filename = Path.of(entry).getFileName().toString().toLowerCase(Locale.ROOT);
				if (!txt && filename.endsWith(".txt")) {
					txt = true;
				}
				archiveEntries.add(entry.toLowerCase(Locale.ROOT));
				if (previewpath == null) {
					if ((filename.startsWith("preview") || filename.startsWith("_preview"))
							&& (filename.endsWith(".wav") || filename.endsWith(".ogg")
									|| filename.endsWith(".mp3") || filename.endsWith(".flac"))) {
						if (filename.startsWith("preview_auto_generator")) {
							autoPreviewFile = Path.of(entry).getFileName().toString();
						} else {
							previewpath = Path.of(entry).getFileName().toString();
						}
					}
				}
				if (SongArchives.isChartEntry(entry) && (filename.endsWith(".bms") || filename.endsWith(".bme") || filename.endsWith(".bml") || filename.endsWith(".bmc")
						|| filename.endsWith(".pms") || filename.endsWith(".bmson") || filename.endsWith(".osu"))) {
					bmsfiles.add(SongArchives.virtualPath(archive, entry, contents.rootDirectory()));
				}
			}
			if (previewpath == null && autoPreviewFile != null) {
				previewpath = autoPreviewFile;
			}
		}

		private long getLastModifiedTime() throws IOException {
			if (archiveLastModifiedTime >= 0) {
				return archiveLastModifiedTime;
			}
			try {
				return Files.getLastModifiedTime(path).toMillis() / 1000;
			} catch (IOException e) {
				throw e;
			}
		}

		/* private void BMSFolder_unused(Path path, String[] bmsroot) {
			if (false) {
			Path p1 = path;
			String[] b1 = bmsroot; }
			this.bmsroot = bmsroot;
		}
		
		*/
		private void processDirectory(SongDatabaseUpdaterProperty property)
				throws IOException, SQLException, ReflectiveOperationException, IllegalArgumentException, InvocationTargetException, IntrospectionException {
			final List<SongData> records = SongArchives.archivePath(path) != null
					? qr.query(property.conn, "SELECT path, date, preview FROM song WHERE path >= ? AND path < ?", songhandler,
							(SongArchives.archivePath(path).startsWith(root) ? root.relativize(SongArchives.archivePath(path)).toString() : SongArchives.archivePath(path).toString()) + "!",
							(SongArchives.archivePath(path).startsWith(root) ? root.relativize(SongArchives.archivePath(path)).toString() : SongArchives.archivePath(path).toString()) + "\"")
					: qr.query(property.conn, "SELECT path, date, preview FROM song WHERE folder = ?", songhandler,
					SongUtils.crc32(path.toString(), bmsroot, root.toString()));
			final List<FolderData> folders = qr.query(property.conn, "SELECT path,date FROM folder WHERE parent = ?",
					folderhandler, SongUtils.crc32(path.toString(), bmsroot, root.toString()));
			if (!isArchive) try (DirectoryStream<Path> paths = Files.newDirectoryStream(path)) {

				// Explicit lower-priority selection of auto-generated previews.
				String autoPreviewFile = null;

				// TODO: Use .hasNext() method of Directory stream to resume directory processing even when a file has an error (such as having too long a name)
				for (Path p : paths) {
					if (isHidden(p)) {
						continue;
					}
					if(Files.isDirectory(p)) {
						if (!SongArchives.isArchiveStorageDirectory(p)) {
							dirs.add(new BMSFolder(p, bmsroot));
						}
					} else if (scanSongArchives && SongArchives.isSupportedArchive(p)) {
						try {
							long archiveTime = Files.getLastModifiedTime(p).toMillis() / 1000;
							SongArchives.ArchiveContents contents = SongArchives.readContents(p);
							BMSFolder archiveFolder = new BMSFolder(
									SongArchives.virtualRoot(p, contents.rootDirectory()),
									bmsroot,
									archiveTime,
									p.getFileName().toString(),
									true);
							archiveFolder.addArchiveFiles(p, contents);
							if (!archiveFolder.bmsfiles.isEmpty()) {
								dirs.add(archiveFolder);
							}
						} catch (IOException e) {
							logger.warn("楽曲アーカイブ読み込み失敗:{} : {}", p, e.getMessage());
						}
					} else {
						final String s = p.getFileName().toString().toLowerCase();
						if (!txt && s.endsWith(".txt")) {
							txt = true;
						}
						if (previewpath == null) {
							if(s.startsWith("preview") && (s.endsWith(".wav") ||
															s.endsWith(".ogg") ||
															s.endsWith(".mp3") ||
															s.endsWith(".flac"))) {
								
								// Hand-made previews and auto-generated previews with this tool (https://github.com/MikiraSora/BmsPreviewAudioGenerator)
								// can clash. We will try picking auto-generated ones as the last resort (indicated by the specific default name).
								if (s.startsWith("preview_auto_generator")) {
									autoPreviewFile = p.getFileName().toString();
								}
								else {
									previewpath = p.getFileName().toString();
								}
							}
						}
						if (s.endsWith(".bms") || s.endsWith(".bme") || s.endsWith(".bml") || s.endsWith(".pms") || s.endsWith(".bmc")
								|| s.endsWith(".bmson") || s.endsWith(".osu")) {
							bmsfiles.add(p);
						}
					}
				}

				// No manual preview file found. Try selecting an auto-preview one.
				if (previewpath == null && autoPreviewFile != null) {
					previewpath = autoPreviewFile;
				}
			} catch (IOException e) {
				e.printStackTrace();
			}

			final boolean containsBMS = bmsfiles.size() > 0;
			property.listener.addBMSFilesCount(bmsfiles.size());
			Pair<Integer, Integer> countPair = this.processBMSFolder(records, property);
			Integer skipCount = countPair.getKey();
			Integer newCount = countPair.getValue();
			property.listener.addProcessedBMSFilesCount(skipCount + newCount);
			property.listener.addNewBMSFilesCount(newCount);

			final int len = folders.size();
			dirs.forEach(bf -> {
				final String s = (bf.path.startsWith(root) ? root.relativize(bf.path).toString() : bf.path.toString())
						+ File.separatorChar;
				for (int i = 0; i < len;i++) {
					final FolderData record = folders.get(i);
					if (record != null && record.getPath().equals(s)) {
//						long t = System.nanoTime();
						folders.set(i, null);
//						System.out.println(System.nanoTime() - t);
						try {
							if (record.getDate() == bf.getLastModifiedTime()) {
								bf.updateFolder = false;
							}
						} catch (IOException e) {
							throw new RuntimeException(e);
						}
						break;
					}
				}
			});

			if(!containsBMS) {
				dirs.parallelStream().forEach(bf -> {
					try {
						bf.processDirectory(property);
					} catch (IOException | SQLException | IllegalArgumentException | ReflectiveOperationException | IntrospectionException e) {
						logger.error("楽曲データベース更新時の例外:{}", e.getMessage());
					}					
				});
			}

			// folderテーブルの更新
			if (updateFolder) {
				final String s = (path.startsWith(root) ? root.relativize(path).toString() : path.toString())
						+ File.separatorChar;
				// System.out.println("folder更新 : " + s);
				Path parentpath = path.getParent();
				if(parentpath == null) {
					parentpath = path.toAbsolutePath().getParent();
				}
				FolderData folder = new FolderData();
				folder.setTitle(title);
				folder.setPath(s);
				folder.setParent(SongUtils.crc32(parentpath.toString() , bmsroot, root.toString()));
				folder.setDate((int) getLastModifiedTime());
				folder.setAdddate((int) property.updatetime);

				SQLiteSongDatabaseAccessor.this.insert(qr, property.conn, "folder", folder);
			}
			// ディレクトリ内に存在しないフォルダレコードを削除
			folders.parallelStream().filter(Objects::nonNull).forEach(folder -> {
				try {
					// System.out.println("Song Database : folder deleted - " +
					// record.getPath());
					qr.update(property.conn, "DELETE FROM folder WHERE path LIKE ?", folder.getPath() + "%");
					qr.update(property.conn, "DELETE FROM song WHERE path LIKE ?", folder.getPath() + "%");
				} catch (SQLException e) {
					logger.error("ディレクトリ内に存在しないフォルダレコード削除の例外:{}", e.getMessage());
				}
			});
		}

		/**
		 * @return a pair, first is the count of charts that are already registered, second is the count of new charts.
		 */
		private Pair<Integer, Integer> processBMSFolder(List<SongData> records, SongDatabaseUpdaterProperty property) {
			int skipCount = 0, newCount = 0;
			BMSDecoder bmsdecoder = null;
			BMSONDecoder bmsondecoder = null;
			OSUDecoder osudecoder = null;
			final FolderLookup[] sharedLookup = new FolderLookup[1];
			final int len = records.size();
			for (Path path : bmsfiles) {
				long lastModifiedTime = -1;
				try {
					lastModifiedTime = isArchive ? getLastModifiedTime() : Files.getLastModifiedTime(path).toMillis() / 1000;
				} catch (IOException e) {
//					throw new RuntimeException(e);
				}
				boolean update = true;
				final String pathname = (path.startsWith(root) ? root.relativize(path).toString() : path.toString());
				for (int i = 0;i < len;i++) {
					final SongData record = records.get(i);
					if (record != null && record.getPath().equals(pathname)) {
						records.set(i, null);
						if (record.getDate() == lastModifiedTime) {
							update = false;

							String oldpp = record.getPreview() == null ? "" : record.getPreview();
							String newpp = previewpath == null ? "" : previewpath;
							if (!oldpp.equals(newpp)) {
								try {
									qr.update(property.conn, "UPDATE song SET preview=? WHERE path=?", newpp, pathname);
								} catch (SQLException e) {
									logger.warn("Error while updating preview at {}: {}", pathname, e.getMessage());
								}
							}
						}
						break;
					}
				}
				if (!update) {
					skipCount++;
					continue;
				}
				BMSModel model = null;
				if (pathname.toLowerCase().endsWith(".bmson")) {
					if (bmsondecoder == null) {
						bmsondecoder = new BMSONDecoder(BMSModel.LNTYPE_LONGNOTE);
					}
					try {
						if (SongArchives.isVirtualPath(path)) {
							SongResource resource = SongResources.fromPath(path);
							model = bmsondecoder.decode(new ChartInformation(new ChartSource() {
								@Override
								public String location() {
									return resource.displayPath();
								}
								@Override
								public java.io.InputStream openStream() throws IOException {
									return resource.openStream();
								}
							}, BMSModel.LNTYPE_LONGNOTE, null));
						} else {
							model = bmsondecoder.decode(path);
						}
					} catch (Exception e) {
						logger.error("Error while decoding bmson at path: {}{}", pathname, e.getMessage());
					}
				} else if (pathname.toLowerCase().endsWith(".osu")) {
					if (osudecoder == null) {
						osudecoder = new OSUDecoder(BMSModel.LNTYPE_LONGNOTE);
					}
					try {
						if (SongArchives.isVirtualPath(path)) {
							SongResource resource = SongResources.fromPath(path);
							model = osudecoder.decode(new ChartInformation(new ChartSource() {
								@Override
								public String location() {
									return resource.displayPath();
								}
								@Override
								public java.io.InputStream openStream() throws IOException {
									return resource.openStream();
								}
							}, BMSModel.LNTYPE_LONGNOTE, null));
						} else {
							model = osudecoder.decode(path);
						}
					} catch (Exception e) {
						logger.error("Error while decoding osu at path: {}{}", pathname, e.getMessage());
					}
				} else {
					if (bmsdecoder == null) {
						bmsdecoder = new BMSDecoder(BMSModel.LNTYPE_LONGNOTE);
					}
					try {
						if (SongArchives.isVirtualPath(path)) {
							model = bmsdecoder.decode(SongArchives.readEntry(path), false, null);
						} else {
							model = bmsdecoder.decode(path);
						}
					} catch (Exception e) {
						logger.error("Error while decoding bms at path: {}{}", pathname, e.getMessage());
					}
				}

				if (model == null) {
					continue;
				}
                try {
					final SongData sd = new SongData(model, txt, false);
					if (sd.getNotes() != 0 || model.getWavList().length != 0) {
						if (sd.getDifficulty() == 0) {
							final String fulltitle = (sd.getTitle() + sd.getSubtitle()).toLowerCase();
							final String diffname = (sd.getSubtitle()).toLowerCase();
							if (diffname.contains("beginner")) {
								sd.setDifficulty(1);
							} else if (diffname.contains("normal")) {
								sd.setDifficulty(2);
							} else if (diffname.contains("hyper")) {
								sd.setDifficulty(3);
							} else if (diffname.contains("another")) {
								sd.setDifficulty(4);
							} else if (diffname.contains("insane") || diffname.contains("leggendaria")) {
								sd.setDifficulty(5);
							} else {
								if (fulltitle.contains("beginner")) {
									sd.setDifficulty(1);
								} else if (fulltitle.contains("normal")) {
									sd.setDifficulty(2);
								} else if (fulltitle.contains("hyper")) {
									sd.setDifficulty(3);
								} else if (fulltitle.contains("another")) {
									sd.setDifficulty(4);
								} else if (fulltitle.contains("insane") || fulltitle.contains("leggendaria")) {
									sd.setDifficulty(5);
								} else {
									if (sd.getNotes() < 250) {
										sd.setDifficulty(1);
									} else if (sd.getNotes() < 600) {
										sd.setDifficulty(2);
									} else if (sd.getNotes() < 1000) {
										sd.setDifficulty(3);
									} else if (sd.getNotes() < 2000) {
										sd.setDifficulty(4);
									} else {
										sd.setDifficulty(5);
									}
								}
							}
						}
						if ((sd.getPreview() == null || sd.getPreview().length() == 0) && previewpath != null) {
							sd.setPreview(resolvePreview(path, sd.getPreview()));
						} else {
							sd.setPreview(resolvePreview(path, sd.getPreview()));
						}
                        final String tag = property.tags.get(sd.getSha256());
                        final Integer favorite = property.favorites.get(sd.getSha256());

                        for(SongDatabaseAccessorPlugin plugin : plugins) {
                            plugin.update(model, sd);
                        }

                        sd.setTag(tag != null ? tag : "");
                        sd.setPath(pathname);
                        sd.setFolder(SongUtils.crc32(path.getParent().toString(), bmsroot, root.toString()));
                        sd.setParent(SongUtils.crc32(path.getParent().getParent().toString(), bmsroot, root.toString()));
                        sd.setDate((int) lastModifiedTime);
                        sd.setFavorite(favorite != null ? favorite.intValue() : 0);
                        sd.setAdddate((int) property.updatetime);
                        final ResourceCheck resourceCheck = checkResources(model, path, sharedLookup, pathname);
                        if (resourceCheck != null) {
                            sd.setContent(resourceCheck.applyContent(sd.getContent()));
                        }
                        try {
                            SQLiteSongDatabaseAccessor.this.insert(qr, property.conn, "song", sd);
                            if (resourceCheck != null) {
                                writeResourceCheck(qr, property.conn, pathname, resourceCheck, property.updatetime);
                            }
                        } catch (SQLException e) {
                            e.printStackTrace();
                        }
                        if(property.info != null) {
                            property.info.update(model);
                        }
						newCount++;
                    } else {
                        try {
                            qr.update(property.conn, "DELETE FROM song WHERE path = ?", pathname);
                        } catch (SQLException e) {
                            e.printStackTrace();
                        }
                    }
                }
				catch (Exception e) {
					logger.error("Error while adding db record for chart at path: {}{}", pathname, e.getMessage());
				}
			}
			// ディレクトリ内のファイルに存在しないレコードを削除
			records.parallelStream().filter(Objects::nonNull).forEach(record -> {
				try {
					qr.update(property.conn, "DELETE FROM song WHERE path = ?", record.getPath());
				} catch (SQLException e) {
					e.printStackTrace();
				}
			});

			return new Pair<>(skipCount, newCount);
		}

		private String resolvePreview(Path chartPath, String preview) {
			if (preview == null || preview.isEmpty()) {
				return previewpath != null ? previewpath : "";
			}
			if (previewExists(chartPath, preview)) {
				return preview;
			}
			int separator = Math.max(preview.lastIndexOf('/'), preview.lastIndexOf('\\'));
			int extension = preview.lastIndexOf('.');
			if (extension <= separator) {
				return preview;
			}
			String baseName = preview.substring(0, extension);
			for (String fallbackExtension : List.of(".ogg", ".mp3", ".flac")) {
				String fallback = baseName + fallbackExtension;
				if (previewExists(chartPath, fallback)) {
					return fallback;
				}
			}
			return preview;
		}

		private boolean previewExists(Path chartPath, String preview) {
			try {
				Path candidate = chartPath.getParent().resolve(preview).normalize();
				String archiveEntry = SongArchives.entryName(candidate);
				return archiveEntry != null ? archiveEntries.contains(archiveEntry.toLowerCase(Locale.ROOT))
						: Files.isRegularFile(candidate);
			} catch (InvalidPathException e) { {
				return false;
			}
		}
		}
	}
	
	private static class SongDatabaseUpdaterProperty {
		private final Map<String, String> tags = new HashMap<String, String>();
		private final Map<String, Integer> favorites = new HashMap<String, Integer>();
		private final SongInformationAccessor info;
		private final long updatetime;
		private SongDatabaseUpdateListener listener;
		private Connection conn;

		public SongDatabaseUpdaterProperty(long updatetime, SongInformationAccessor info, SongDatabaseUpdateListener listener) {
			this.updatetime = updatetime;
			this.info = info;
			this.listener = listener;
		}
	}
	
	private static boolean isHidden(Path path) {
		Path name = path.getFileName();
		return name != null && name.toString().startsWith(".");
	}

	private static boolean isHiddenEntry(String entry) {
		for (String name : entry.split("[/\\\\]")) {
			if (!name.isEmpty() && !name.equals(".") && !name.equals("..") && name.startsWith(".")) {
				return true;
			}
		}
		return false;
	}

	public static interface SongDatabaseAccessorPlugin {
		
		public void update(BMSModel model, SongData song);
	}
}
