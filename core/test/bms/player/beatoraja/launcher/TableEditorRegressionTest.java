package bms.player.beatoraja.launcher;

import bms.player.beatoraja.LocalTableFileTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.*;

/**
 * beatoraja 0.9.0 から移植した難易度表エディター基盤（LocalTableFile / TableChartLookup）の回帰テスト。
 */
class TableEditorRegressionTest {

	@Test
	void localTableFileRegression() throws Exception {
		LocalTableFileTest.main(new String[0]);
	}

	@Test
	void tableChartLookupReadOnlyQuery(@TempDir Path tempDir) throws Exception {
		Path dbPath = tempDir.resolve("songdata.db");
		String md5 = "0123456789abcdef0123456789abcdef";
		String sha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
		try (var conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
				var stmt = conn.createStatement()) {
			stmt.execute("""
					CREATE TABLE song (
					  md5 TEXT, sha256 TEXT, title TEXT, subtitle TEXT,
					  genre TEXT, artist TEXT, subartist TEXT, path TEXT
					)""");
			stmt.execute("INSERT INTO song VALUES ('" + md5 + "','" + sha256
					+ "','Test Song','[7KEY]','Trance','Tester','','/songs/test.bms')");
		}

		TableChartLookup lookup = new TableChartLookup(dbPath.toString());
		var byMd5 = lookup.byHash(md5);
		assertEquals(1, byMd5.length);
		assertEquals("Test Song", byMd5[0].getTitle());

		var bySha = lookup.byHash(sha256);
		assertEquals(1, bySha.length);
		assertEquals(md5, bySha[0].getMd5());

		var byText = lookup.byText("Test Song");
		assertEquals(1, byText.length);
		assertEquals("Tester", byText[0].getArtist());

		assertEquals(0, lookup.byHash("not-a-hash").length);
	}
}
