package bms.player.beatoraja.song;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import bms.player.beatoraja.Validatable;
import bms.player.beatoraja.SQLiteDatabaseAccessor;
import bms.player.beatoraja.SQLiteDatabaseRepairer;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import bms.model.BMSModel;

import org.sqlite.SQLiteConfig.SynchronousMode;

/**
 * 楽曲情報データベースへのアクセスクラス
 * 
 * @author exch
 */
public class SongInformationAccessor extends SQLiteDatabaseAccessor {
	private static final Logger logger = LoggerFactory.getLogger(SongInformationAccessor.class);

	private final SQLiteDataSource ds;

	private final ResultSetHandler<List<SongInformation>> songhandler = new BeanListHandler<SongInformation>(
			SongInformation.class);

	private final QueryRunner qr;

	private Connection conn;
	private final static int LOAD_CHUNK_SIZE = 1000;

	public SongInformationAccessor(String filepath) throws ClassNotFoundException {
		super(new Table("information", 
				new Column("sha256", "TEXT",1,1),
				new Column("n", "INTEGER"),
				new Column("ln", "INTEGER"),
				new Column("s", "INTEGER"),
				new Column("ls", "INTEGER"),
				new Column("total", "REAL"),
				new Column("density", "REAL"),
				new Column("peakdensity", "REAL"),
				new Column("enddensity", "REAL"),
				new Column("mainbpm", "REAL"),
				new Column("distribution", "TEXT"),
				new Column("speedchange", "TEXT"),
				new Column("lanenotes", "TEXT")
				));
		Class.forName("org.sqlite.JDBC");
		SQLiteConfig conf = new SQLiteConfig();
		conf.setSharedCache(true);
		conf.setSynchronous(SynchronousMode.OFF);
		// conf.setJournalMode(JournalMode.MEMORY);
		ds = new SQLiteDataSource(conf);
		ds.setUrl("jdbc:sqlite:" + filepath);
		qr = createRepairableQueryRunner(ds, filepath, SQLiteDatabaseRepairer.IntegrityCheckMode.QUICK);
		try {
			validate(qr);
		} catch (SQLException e) {
			logger.error("楽曲データベース初期化中の例外:" + e.getMessage());
		}
	}

	public SongInformation[] getInformations(String sql) {
		try {
			List<SongInformation> m = Validatable.removeInvalidElements(qr.query("SELECT * FROM information WHERE " + sql, songhandler));
			return m.toArray(new SongInformation[0]);
		} catch (SQLException | RuntimeException e) {
			logger.warn("楽曲情報データベース読み込み失敗 : {}", e.getMessage());
		}
		return new SongInformation[0];		
	}

	public SongInformation getInformation(String sha256) {
		try {
			List<SongInformation> m = Validatable.removeInvalidElements(qr.query("SELECT * FROM information WHERE sha256 = ?", songhandler, sha256));
			if(m.size() > 0) {
				return m.get(0);
			}
		} catch (SQLException | RuntimeException e) {
			logger.warn("楽曲情報データベース読み込み失敗 : {}", e.getMessage());
		}
		return null;
	}

	public void getInformation(SongData[] songs) {
		try {
			final List<String> hashes = new ArrayList<>(songs.length);
			for (SongData song : songs) {
				if (SQLiteSongDatabaseAccessor.isHexHash(song.getSha256())) {
					hashes.add(song.getSha256());
				}
			}

			List<SongInformation> infos = Validatable.removeInvalidElements(queryByHashes(qr, hashes,
					group -> "SELECT * FROM information WHERE sha256 IN (" + quoteHashes(group) + ")", songhandler));
			// 曲ごとの線形探索 (曲数 x 情報数) を避け、HashMap で照合する
			final java.util.Map<String, SongInformation> bySha256 = new java.util.HashMap<>(infos.size() * 2);
			for (SongInformation info : infos) {
				bySha256.putIfAbsent(info.getSha256(), info);
			}
			for (SongData song : songs) {
				final SongInformation info = bySha256.get(song.getSha256());
				if (info != null) {
					song.setInformation(info);
				}
			}
		} catch (SQLException | RuntimeException e) {
			logger.warn("楽曲情報データベース読み込み失敗 : {}", e.getMessage());
		}
	}

	public boolean startUpdate() {
		try {
			conn = ds.getConnection();
			conn.setAutoCommit(false);
			return true;
		} catch (SQLException e) {
			if (conn != null) {
				try {
					conn.close();
				} catch (SQLException e1) {
					e1.printStackTrace();
				}
			}
			conn = null;
			logger.warn("楽曲情報データベース更新を開始できません : {}", e.getMessage());
			return false;
		}
	}

	public void update(BMSModel model) {
		if (conn == null) {
			return;
		}
		try {
			SongInformation info = new SongInformation(model);
			insert(qr, conn, "information", info);
		} catch (SQLException | RuntimeException e) {
			logger.warn("楽曲情報の更新をスキップしました : {} : {}", model.getPath(), e.getMessage());
		}
	}

	private void update_unused(BMSModel model) {
		SongInformation info = new SongInformation(model);
		try {
			insert(qr, conn, "information", info);
		} catch (SQLException e) {
			e.printStackTrace();
		}
	}

	public void endUpdate() {
		Connection current = conn;
		conn = null;
		if (current != null) {
			try {
				current.commit();
			} catch (SQLException e) {
				logger.warn("楽曲情報データベース更新の確定に失敗しました : {}", e.getMessage());
			} finally {
				try {
					current.close();
				} catch (SQLException e) {
					logger.warn("楽曲情報データベースを閉じられません : {}", e.getMessage());
				}
			}
		}
	}

}
