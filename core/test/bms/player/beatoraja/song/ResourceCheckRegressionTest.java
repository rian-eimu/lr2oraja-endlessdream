package bms.player.beatoraja.song;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import bms.model.BMSDecoder;
import bms.model.BMSModel;

/**
 * 欠損リソース検出（ResourceChecker / ResourceResolver / song_resource DB 連携）のテスト。
 */
class ResourceCheckRegressionTest {

	@Test
	void detectsMissingSoundAndBgaWithExtensionFallback(@TempDir Path dir) throws Exception {
		Path chart = dir.resolve("test.bms");
		Files.writeString(chart, """
				#PLAYER 1
				#TITLE Missing Test
				#BPM 120
				#WAV01 present.wav
				#WAV02 fallback.wav
				#WAV03 missing.wav
				#BMP01 present.png
				#BMP02 missing.bmp
				#00111:01020303
				#00104:0102
				""");
		Files.write(dir.resolve("present.wav"), new byte[] { 0 });
		Files.write(dir.resolve("fallback.ogg"), new byte[] { 0 });
		Files.write(dir.resolve("present.png"), new byte[] { 0 });

		BMSModel model = new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(chart);
		ResourceCheck check = ResourceChecker.check(model, new FolderLookup(dir));

		assertFalse(check.isComplete());
		assertEquals(4, check.getSoundEvents());
		assertEquals(2, check.getSoundMissingEvents());
		assertEquals(500, check.getSoundRatePermille());
		assertEquals(2, check.getBgaRefs());
		assertEquals(1, check.getBgaMissing());
		assertEquals(500, check.getBgaRatePermille());

		int content = check.applyContent(0);
		assertTrue((content & SongData.CONTENT_RESOURCE_CHECKED) != 0);
		assertTrue((content & SongData.CONTENT_MISSING_SOUND) != 0);
		assertTrue((content & SongData.CONTENT_MISSING_BGA) != 0);
	}

	@Test
	void storesAndQueriesMissingResourceInSongDatabase(@TempDir Path dir) throws Exception {
		Path bmsDir = dir.resolve("songs");
		Path songDir = bmsDir.resolve("pack");
		Files.createDirectories(songDir);
		Path chart = songDir.resolve("broken.bms");
		Files.writeString(chart, """
				#PLAYER 1
				#TITLE Broken Chart
				#BPM 120
				#WAV01 gone.wav
				#00111:01
				""");

		SQLiteSongDatabaseAccessor db = new SQLiteSongDatabaseAccessor(dir.resolve("song.db").toString(),
				new String[] { bmsDir.toString() });
		db.updateSongDatas(null, new String[] { bmsDir.toString() }, true, false, null);

		assertEquals(1, db.countMissingResourceSongs());
		Path scoreDb = dir.resolve("score.db");
		Path scoreLogDb = dir.resolve("scorelog.db");
		new bms.player.beatoraja.ScoreDatabaseAccessor(scoreDb.toString()).createTable();
		new bms.player.beatoraja.ScoreLogDatabaseAccessor(scoreLogDb.toString());
		SongData[] missing = db.getSongDatas("content & 24 != 0", scoreDb.toString(), scoreLogDb.toString(), null);
		assertEquals(1, missing.length);
		assertTrue(missing[0].isResourceChecked());
		assertTrue(missing[0].hasMissingSound());

		ResourceCheck stored = db.getResourceCheck(missing[0].getPath());
		assertNotNull(stored);
		assertEquals(1, stored.getSoundMissingEvents());
		assertEquals(0, stored.getSoundRatePermille());
	}
}
