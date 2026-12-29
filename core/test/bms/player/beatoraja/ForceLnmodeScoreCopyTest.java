package bms.player.beatoraja;

import bms.player.beatoraja.song.SongData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Force LNMODE: CN/HCN 指定譜面の枠 0 のスコアを枠 1/2 へ複写する処理のテスト
 */
class ForceLnmodeScoreCopyTest {

    @TempDir
    Path dir;

    private static ScoreData score(String sha256, int mode, int epg) {
        ScoreData score = new ScoreData();
        score.setSha256(sha256);
        score.setMode(mode);
        score.setNotes(100);
        score.setEpg(epg);
        return score;
    }

    private static SongData song(String sha256, int feature) {
        SongData song = new SongData();
        song.setSha256(sha256);
        song.setFeature(feature);
        song.setNotes(100);
        return song;
    }

    @Test
    void copiesSlot0ScoresOfChargeNoteChartsOnce() throws Exception {
        Files.createDirectories(dir.resolve("p"));
        Config config = new Config();
        config.setPlayerpath(dir.toString());
        config.setPlayername("p");
        PlayDataAccessor accessor = new PlayDataAccessor(config);
        ScoreDatabaseAccessor db = new ScoreDatabaseAccessor(dir.resolve("p").resolve("score.db").toString());

        final String cn = "a".repeat(64);
        final String hcn = "b".repeat(64);
        final String ln = "c".repeat(64);
        final String undefined = "d".repeat(64);
        final String existing = "e".repeat(64);
        final String playedAsLn = "f".repeat(64);
        ScoreData fewerNotes = score(playedAsLn, 0, 60);
        fewerNotes.setNotes(80);
        db.setScoreData(fewerNotes);
        db.setScoreData(new ScoreData[] {
                score(cn, 0, 10), score(hcn, 0, 20), score(ln, 0, 30), score(undefined, 0, 40),
                score(existing, 0, 50), score(existing, 1, 5) });
        Map<String, SongData> songs = Map.of(
                cn, song(cn, SongData.FEATURE_CHARGENOTE),
                hcn, song(hcn, SongData.FEATURE_HELLCHARGENOTE),
                ln, song(ln, SongData.FEATURE_LONGNOTE),
                undefined, song(undefined, SongData.FEATURE_UNDEFINEDLN),
                existing, song(existing, SongData.FEATURE_CHARGENOTE),
                playedAsLn, song(playedAsLn, SongData.FEATURE_CHARGENOTE));

        assertEquals(-1, accessor.copyDefinedChargeNoteScores(hashes -> new SongData[0]),
                "曲データを参照できない場合は未完了");

        int copied = accessor.copyDefinedChargeNoteScores(
                hashes -> Arrays.stream(hashes).map(songs::get).toArray(SongData[]::new));

        assertEquals(2, copied);
        assertEquals(10, db.getScoreData(cn, 1).getEpg());
        assertEquals(20, db.getScoreData(hcn, 2).getEpg());
        assertEquals(10, db.getScoreData(cn, 0).getEpg(), "枠 0 は残す");
        assertNull(db.getScoreData(ln, 1));
        assertNull(db.getScoreData(playedAsLn, 1), "ノーツ数が合わない記録は複写しない");
        assertNull(db.getScoreData(undefined, 1));
        assertEquals(5, db.getScoreData(existing, 1).getEpg(), "既存の記録は上書きしない");
        assertEquals(0, accessor.copyDefinedChargeNoteScores(
                hashes -> Arrays.stream(hashes).map(songs::get).toArray(SongData[]::new)), "2 回目は何もしない");
    }
}
