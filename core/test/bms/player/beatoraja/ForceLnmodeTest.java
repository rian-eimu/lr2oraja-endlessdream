package bms.player.beatoraja;

import bms.model.BMSModel;
import bms.model.ChartInformation;
import bms.model.LongNote;
import bms.model.Mode;
import bms.model.TimeLine;
import bms.player.beatoraja.song.SongData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Force LNMODE: 譜面側の LN 種別を破棄する処理の単体テスト
 */
// ScoreLnmode の静的な設定を書き換えるため、他のテストクラスと並列に実行しない
@org.junit.jupiter.api.parallel.Isolated
class ForceLnmodeTest {

    @Test
    void clearChartLnmodeResetsModelAndNoteTypes() {
        BMSModel model = new BMSModel();
        model.setMode(Mode.BEAT_7K);
        model.setLnmode(LongNote.TYPE_CHARGENOTE);

        TimeLine start = new TimeLine(0, 0, 8);
        TimeLine end = new TimeLine(1, 1000000, 8);
        LongNote head = new LongNote(1);
        LongNote tail = new LongNote(1);
        head.setType(LongNote.TYPE_HELLCHARGENOTE);
        tail.setType(LongNote.TYPE_HELLCHARGENOTE);
        start.setNote(0, head);
        end.setNote(0, tail);
        model.setAllTimeLine(new TimeLine[] { start, end });

        PlayerResource.applyForceLnmode(model, PlayerConfig.FORCE_LNMODE_ALWAYS);

        assertEquals(LongNote.TYPE_UNDEFINED, model.getLnmode());
        assertEquals(LongNote.TYPE_UNDEFINED, head.getType());
        assertEquals(LongNote.TYPE_UNDEFINED, tail.getType());
    }

    private static BMSModel chart(int playerLntype, int chartLnmode, int noteType, LongNote[] notes) {
        BMSModel model = new BMSModel();
        model.setMode(Mode.BEAT_7K);
        model.setChartInformation(new ChartInformation((java.nio.file.Path) null, playerLntype, null));
        model.setLnmode(chartLnmode);
        TimeLine start = new TimeLine(0, 0, 8);
        TimeLine end = new TimeLine(1, 1000000, 8);
        notes[0] = new LongNote(1);
        notes[1] = new LongNote(1);
        notes[0].setType(noteType);
        notes[1].setType(noteType);
        start.setNote(0, notes[0]);
        end.setNote(0, notes[1]);
        model.setAllTimeLine(new TimeLine[] { start, end });
        return model;
    }

    @Test
    void offKeepsChartLnmode() {
        LongNote[] notes = new LongNote[2];
        BMSModel model = chart(BMSModel.LNTYPE_CHARGENOTE, LongNote.TYPE_LONGNOTE, LongNote.TYPE_LONGNOTE, notes);
        PlayerResource.applyForceLnmode(model, PlayerConfig.FORCE_LNMODE_OFF);
        assertEquals(LongNote.TYPE_LONGNOTE, model.getLnmode());
        assertEquals(LongNote.TYPE_LONGNOTE, notes[0].getType());
    }

    @Test
    void lnToCnConvertsChartLnAndHlnWhenPlayerIsCnOrHcn() {
        for (int player : new int[] { BMSModel.LNTYPE_CHARGENOTE, BMSModel.LNTYPE_HELLCHARGENOTE }) {
            for (int chartType : new int[] { LongNote.TYPE_LONGNOTE, LongNote.TYPE_HELLLONGNOTE }) {
                LongNote[] notes = new LongNote[2];
                BMSModel model = chart(player, chartType, chartType, notes);
                PlayerResource.applyForceLnmode(model, PlayerConfig.FORCE_LNMODE_LN_TO_CN);
                assertEquals(LongNote.TYPE_UNDEFINED, model.getLnmode());
                assertEquals(LongNote.TYPE_UNDEFINED, notes[0].getType());
                assertEquals(LongNote.TYPE_UNDEFINED, notes[1].getType());
            }
        }
    }

    @Test
    void lnToCnRespectsChartCnAndHcn() {
        for (int chartType : new int[] { LongNote.TYPE_CHARGENOTE, LongNote.TYPE_HELLCHARGENOTE }) {
            LongNote[] notes = new LongNote[2];
            BMSModel model = chart(BMSModel.LNTYPE_CHARGENOTE, chartType, chartType, notes);
            PlayerResource.applyForceLnmode(model, PlayerConfig.FORCE_LNMODE_LN_TO_CN);
            assertEquals(chartType, model.getLnmode());
            assertEquals(chartType, notes[0].getType());
        }
    }

    @Test
    void lnToCnDoesNothingWhenPlayerIsLnOrHln() {
        for (int player : new int[] { BMSModel.LNTYPE_LONGNOTE, BMSModel.LNTYPE_HELLLONGNOTE }) {
            LongNote[] notes = new LongNote[2];
            BMSModel model = chart(player, LongNote.TYPE_LONGNOTE, LongNote.TYPE_LONGNOTE, notes);
            PlayerResource.applyForceLnmode(model, PlayerConfig.FORCE_LNMODE_LN_TO_CN);
            assertEquals(LongNote.TYPE_LONGNOTE, model.getLnmode());
            assertEquals(LongNote.TYPE_LONGNOTE, notes[0].getType());
        }
    }

    @Test
    void forceLnmodeIsDisabledByDefault() {
        assertEquals(PlayerConfig.FORCE_LNMODE_OFF, new PlayerConfig().getForceLnmode());
    }

    @Test
    void irScoreDataPropagatesForceLnmodeFlag() {
        ScoreData score = new ScoreData();
        score.setSha256("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");

        bms.player.beatoraja.ir.IRScoreData defaultScore = new bms.player.beatoraja.ir.IRScoreData(score);
        assertFalse(defaultScore.forceLnmode);

        bms.player.beatoraja.ir.IRScoreData forcedScore = new bms.player.beatoraja.ir.IRScoreData(
                score, BMSModel.LNTYPE_CHARGENOTE, false, false, true);
        assertTrue(forcedScore.forceLnmode);
        assertEquals(bms.player.beatoraja.ir.IRScoreData.LNTYPE_CN, forcedScore.lntype);
    }

    /** 開発中ビルドが boolean の forceLnmode を保存していても、読み込みに失敗しない */
    @Test
    void legacyBooleanForceLnmodeKeyIsIgnored() {
        com.badlogic.gdx.utils.Json json = new com.badlogic.gdx.utils.Json();
        json.setIgnoreUnknownFields(true);
        PlayerConfig config = json.fromJson(PlayerConfig.class, "{\"forceLnmode\":true}");
        config.validate();
        assertEquals(PlayerConfig.FORCE_LNMODE_OFF, config.getForceLnmode());
    }

    @Test
    void forceLnmodeTypeIsClampedAndPersisted() {
        com.badlogic.gdx.utils.Json json = new com.badlogic.gdx.utils.Json();
        json.setIgnoreUnknownFields(true);
        PlayerConfig config = json.fromJson(PlayerConfig.class, "{\"forceLnmodeType\":9}");
        config.validate();
        assertEquals(PlayerConfig.FORCE_LNMODE_LN_TO_CN, config.getForceLnmode());
    }

    private static PlayerConfig config(int force, int lnmode) {
        PlayerConfig config = new PlayerConfig();
        config.validate();
        config.setLnmode(Mode.BEAT_7K, lnmode);
        config.setForceLnmode(force);
        return config;
    }

    /** 曲データから決める枠と、読み込んだ譜面から決める枠が、実際にプレイした LN の種類で一致する */
    @Test
    void scoreSlotIsPlayedLnTypeWhenForced() {
        final int off = PlayerConfig.FORCE_LNMODE_OFF;
        final int always = PlayerConfig.FORCE_LNMODE_ALWAYS;
        final int lnToCn = PlayerConfig.FORCE_LNMODE_LN_TO_CN;
        // { force, 本体の LN モード, 譜面の LN 種別 (0:指定なし), 期待する枠 }
        final int[][] cases = {
                { off, 2, 0, 2 }, { off, 2, 2, 0 }, { off, 2, 3, 0 },
                { always, 0, 2, 0 }, { always, 1, 2, 1 }, { always, 2, 1, 2 }, { always, 3, 3, 3 },
                { lnToCn, 1, 1, 1 }, { lnToCn, 2, 4, 2 }, { lnToCn, 1, 2, 1 }, { lnToCn, 1, 3, 2 }, { lnToCn, 2, 2, 1 },
                { lnToCn, 0, 1, 0 }, { lnToCn, 0, 2, 1 }, { lnToCn, 0, 3, 2 }, { lnToCn, 3, 4, 3 }, { lnToCn, 3, 0, 3 },
        };
        try {
            for (int[] c : cases) {
                final String name = java.util.Arrays.toString(c);
                ScoreLnmode.setPlayerConfig(config(c[0], c[1]));
                LongNote[] notes = new LongNote[2];
                BMSModel model = chart(c[1], c[2], c[2], notes);
                model.setWavList(new String[0]);
                SongData original = new SongData(model, false, false);
                assertEquals(c[3], ScoreLnmode.of(original, c[1]), "曲データ " + name);

                PlayerResource.applyForceLnmode(model, c[0]);
                assertEquals(c[3], ScoreLnmode.of(model, c[1]), "譜面 " + name);
                SongData reloaded = new SongData(model, false, false);
                assertEquals(c[3], ScoreLnmode.of(reloaded, c[1]), "読み込み後の曲データ " + name);
            }
        } finally {
            ScoreLnmode.setPlayerConfig(null);
        }
    }

    /** 譜面の指定から LN 種別が変わる場合だけ、書き換わったと判定する */
    @Test
    void rewrittenOnlyWhenPlayedLnTypeDiffersFromChart() {
        final int off = PlayerConfig.FORCE_LNMODE_OFF;
        final int always = PlayerConfig.FORCE_LNMODE_ALWAYS;
        final int lnToCn = PlayerConfig.FORCE_LNMODE_LN_TO_CN;
        // { force, 本体の LN モード, 譜面の LN 種別, 書き換わるか (0/1) }
        final int[][] cases = {
                { off, 0, 2, 0 }, { always, 1, 0, 0 }, { always, 1, 2, 0 }, { always, 0, 2, 1 }, { always, 2, 1, 1 },
                { lnToCn, 0, 2, 0 }, { lnToCn, 1, 1, 1 }, { lnToCn, 1, 3, 0 }, { lnToCn, 2, 4, 1 },
        };
        for (int[] c : cases) {
            BMSModel model = chart(c[1], c[2], c[2], new LongNote[2]);
            PlayerResource.applyLnOptions(model, c[0], false);
            assertEquals(c[3] == 1, PlayerResource.isForceLnmodeRewritten(model), java.util.Arrays.toString(c));
        }
    }

    /** 指定が破棄された状態で作られる分岐後モデルも、元の #LNMODE から判定する */
    @Test
    void rewrittenIsJudgedByOriginalLnmodeForBranchedModel() {
        BMSModel branched = chart(0, 0, 0, new LongNote[2]);
        branched.getValues().put("forcelnmode.chartLnmode", "2");
        PlayerResource.applyLnOptions(branched, PlayerConfig.FORCE_LNMODE_ALWAYS, false);
        assertTrue(PlayerResource.isForceLnmodeRewritten(branched));
    }

    @Test
    void forceLnmodeScoreIsSentOnlyToRianIr() {
        assertTrue(bms.player.beatoraja.ir.IRUtil.shouldSkipForceLnmodeScoreSend("Bokutachi", true));
        assertFalse(bms.player.beatoraja.ir.IRUtil.shouldSkipForceLnmodeScoreSend("rianIR", true));
        assertFalse(bms.player.beatoraja.ir.IRUtil.shouldSkipForceLnmodeScoreSend("Bokutachi", false));
    }

    /** 読み込み後にアシストで LN を削除しても、枠は変わらない */
    @Test
    void scoreSlotIsKeptAfterAssistRemovesLongNotes() {
        try {
            ScoreLnmode.setPlayerConfig(config(PlayerConfig.FORCE_LNMODE_ALWAYS, 1));
            BMSModel model = chart(1, 2, 2, new LongNote[2]);
            PlayerResource.applyLnOptions(model, PlayerConfig.FORCE_LNMODE_ALWAYS, false);
            for (TimeLine tl : model.getAllTimeLines()) {
                tl.setNote(0, null);
            }
            assertEquals(1, ScoreLnmode.of(model, 1));
        } finally {
            ScoreLnmode.setPlayerConfig(null);
        }
    }

    /** コマンドフォルダの SQL 式が、Java 側の枠の決定と一致する */
    @Test
    void sqlExpressionMatchesScoreSlot() throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (java.sql.Connection connection = java.sql.DriverManager.getConnection("jdbc:sqlite::memory:");
                java.sql.Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE song (mode INTEGER, feature INTEGER)");
            statement.execute("INSERT INTO song VALUES (7, " + SongData.FEATURE_CHARGENOTE + ")");
            PlayerConfig config = config(PlayerConfig.FORCE_LNMODE_LN_TO_CN, BMSModel.LNTYPE_LONGNOTE);
            String sql = ScoreLnmode.sqlExpression(config, "0", java.util.List.of(7, 14));
            try (java.sql.ResultSet result = statement.executeQuery("SELECT " + sql + " FROM song")) {
                assertTrue(result.next());
                assertEquals(BMSModel.LNTYPE_CHARGENOTE, result.getInt(1));
            }
        }
    }
}
