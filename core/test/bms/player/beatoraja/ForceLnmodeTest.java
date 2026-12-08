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

    /** 書き換えたモデルから作った SongData も譜面本来の LN 種別を保持し、スコアの参照先は設定に従う */
    @Test
    void rewrittenChartUsesPlayerLnmodeSlotAndKeepsOriginalFeature() {
        PlayerConfig config = new PlayerConfig();
        config.validate();
        config.setLnmode(Mode.BEAT_7K, BMSModel.LNTYPE_CHARGENOTE);
        LongNote[] notes = new LongNote[2];
        BMSModel model = chart(BMSModel.LNTYPE_CHARGENOTE, LongNote.TYPE_LONGNOTE, LongNote.TYPE_LONGNOTE, notes);
        model.setWavList(new String[0]);
        PlayerResource.applyForceLnmode(model, PlayerConfig.FORCE_LNMODE_LN_TO_CN);
        assertTrue(model.containsUndefinedLongNote(), "スコアは本体の LN モードの枠に保存される");

        SongData song = new SongData(model, false, false);
        assertEquals(SongData.FEATURE_LONGNOTE, song.getFeature() & SongData.longNoteFeatureMask());
        try {
            SongData.setForceLnmodeConfig(config);
            assertFalse(song.hasUndefinedLongNote(), "OFF");
            config.setForceLnmode(PlayerConfig.FORCE_LNMODE_LN_TO_CN);
            assertTrue(song.hasUndefinedLongNote(), "LN TO CN/HCN");
            config.setLnmode(Mode.BEAT_7K, BMSModel.LNTYPE_LONGNOTE);
            assertFalse(song.hasUndefinedLongNote(), "本体が LN なら書き換えない");
            config.setForceLnmode(PlayerConfig.FORCE_LNMODE_ALWAYS);
            assertTrue(song.hasUndefinedLongNote(), "ALWAYS");
        } finally {
            SongData.setForceLnmodeConfig(null);
        }
    }
}
