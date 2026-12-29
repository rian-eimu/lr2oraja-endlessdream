package bms.player.beatoraja;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.handlers.ColumnListHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import bms.player.beatoraja.song.SQLiteSongDatabaseAccessor;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongUtils;

/**
 * 大量ハッシュ分割検索、16進ハッシュ検証、難易度表再読込のキャッシュ保持、SongUtils.crc32 のテスト。
 */
class BulkHashLookupAndTableReloadTest {

	@Test
	void queryByHashesSplitsLargeLists(@TempDir Path dir) throws Exception {
		SQLiteDataSource source = new SQLiteDataSource();
		source.setUrl("jdbc:sqlite:" + dir.resolve("test.db"));
		int max = SQLiteDatabaseAccessor.MAX_HASHES_PER_QUERY;
		int[][] cases = { { 0, 0 }, { 1, 1 }, { max, 1 }, { max + 1, 2 }, { max * 2, 2 } };
		for (int[] c : cases) {
			List<String> hashes = IntStream.range(0, c[0]).mapToObj(i -> String.format("%064x", i + 1)).toList();
			List<String> asked = new ArrayList<>();
			List<Object> rows = SQLiteDatabaseAccessor.queryByHashes(new QueryRunner(source), hashes, group -> {
				asked.addAll(group);
				return "SELECT " + group.size();
			}, new ColumnListHandler<>());
			assertEquals(c[1], rows.size(), "count=" + c[0]);
			assertEquals(hashes, asked, "order=" + c[0]);
		}
	}

	@Test
	void isHexHashAcceptsValidHexAndRejectsInjection() {
		assertTrue(SQLiteSongDatabaseAccessor.isHexHash("0123456789abcdefABCDEF"));
		assertTrue(SQLiteSongDatabaseAccessor.isHexHash("a".repeat(64)));
		assertFalse(SQLiteSongDatabaseAccessor.isHexHash(null));
		assertFalse(SQLiteSongDatabaseAccessor.isHexHash(""));
		assertFalse(SQLiteSongDatabaseAccessor.isHexHash("a".repeat(65)));
		assertFalse(SQLiteSongDatabaseAccessor.isHexHash("deadbeef' OR '1'='1"));
	}

	@Test
	void reloadAllTableDataPreservesSavedTablesOnFetchFailureAndRemovesUnregistered(@TempDir Path dir) throws Exception {
		TableDataAccessor accessor = new TableDataAccessor(dir.toString());
		String keptUrl = "http://127.0.0.1:1/unreachable-table.html";
		String removedUrl = "http://127.0.0.1:1/removed-table.html";

		TableData kept = new TableData();
		kept.setName("Kept");
		kept.setUrl(keptUrl);
		SongData song = new SongData();
		song.setTitle("Song");
		song.setSha256("a".repeat(64));
		TableData.TableFolder folder = new TableData.TableFolder();
		folder.setName("lv1");
		folder.setSong(new SongData[] { song });
		kept.setFolder(new TableData.TableFolder[] { folder });
		accessor.write(kept);

		TableData removed = new TableData();
		removed.setName("Removed");
		removed.setUrl(removedUrl);
		removed.setFolder(new TableData.TableFolder[] { folder });
		accessor.write(removed);

		// keptUrl は取得失敗するが保存済みキャッシュは残り、登録から外れた removedUrl のみ削除される
		accessor.reloadAllTableData(new String[] { keptUrl });

		assertNotNull(accessor.readCache(keptUrl));
		assertEquals("Kept", accessor.readCache(keptUrl).getName());
		assertNull(accessor.readCache(removedUrl));
	}

	@Test
	void songUtilsCrc32RespectsNestedRootsAndPathBoundaries(@TempDir Path dir) throws Exception {
		Path rootA = dir.resolve("bms");
		Path subDir = rootA.resolve("pack");
		Path nestedRoot = subDir.resolve("sub");
		Path sibling = dir.resolve("bms2");
		Files.createDirectories(nestedRoot);
		Files.createDirectories(sibling);

		String[] roots = { rootA.toString(), nestedRoot.toString() };
		// rootA の親 (dir) は最上位 CRC になる
		assertEquals("e2977170", SongUtils.crc32(dir.toString(), roots, rootA.toString()));
		// nestedRoot の親 (subDir) は rootA 配下なので最上位 CRC にならない
		assertNotEquals("e2977170", SongUtils.crc32(subDir.toString(), roots, rootA.toString()));
		// sibling (".../bms2") は rootA (".../bms") のプレフィックス誤一致で切り落とされない
		String crcSibling = SongUtils.crc32(sibling.toString(), new String[0], rootA.toString());
		String crcDifferentBase = SongUtils.crc32(sibling.toString(), new String[0], dir.resolve("other").toString());
		assertEquals(crcDifferentBase, crcSibling);
	}

	@Test
	void getSongDatasDeduplicatesAndPreservesOrder(@TempDir Path dir) throws Exception {
		SQLiteSongDatabaseAccessor db = new SQLiteSongDatabaseAccessor(dir.resolve("song.db").toString(), new String[0]);
		SongData s0 = new SongData();
		s0.setTitle("s0");
		s0.setSha256("0".repeat(63) + "1");
		s0.setMd5("0".repeat(31) + "1");
		s0.setPath("p/0.bms");
		SongData s1 = new SongData();
		s1.setTitle("s1");
		s1.setSha256("0".repeat(63) + "2");
		s1.setMd5("0".repeat(31) + "2");
		s1.setPath("p/1.bms");
		db.setSongDatas(new SongData[] { s0, s1 });

		// s0 を SHA-256 と MD5 の両方で指定しても重複せず、小さい方の位置 (0) で降順ソートされる
		SongData[] result = db.getSongDatas(new String[] { s0.getSha256(), s1.getSha256(), s0.getMd5(), "invalid'sql" });
		assertEquals(2, result.length);
		assertEquals(s1.getSha256(), result[0].getSha256());
		assertEquals(s0.getSha256(), result[1].getSha256());
	}
}
