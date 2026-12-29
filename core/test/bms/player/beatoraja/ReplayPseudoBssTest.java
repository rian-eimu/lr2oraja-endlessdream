package bms.player.beatoraja;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.badlogic.gdx.utils.Json;

import bms.model.BMSModel;
import bms.model.ChartInformation;
import bms.player.beatoraja.play.PseudoBssConverter;
import bms.player.beatoraja.song.SongData;

/**
 * リプレイ再生時に、記録時の疑似BSS/MSS変換の有無で譜面を読み込むことのテスト
 */
class ReplayPseudoBssTest {

    /** 16 分の裏で終わるスクラッチ LN + 拍頭のスクラッチノーツ (疑似 BSS) */
    private static final String CHART = String.join("\n",
            "#PLAYER 1", "#TITLE replay pseudo bss", "#BPM 150",
            "#WAV01 a.wav", "#WAV03 c.wav", "#WAV04 d.wav",
            "#00118:01000000",
            "#00156:03000000000000030000000000000000",
            "#00116:00000000000000000400000000000000",
            "");

    @Test
    void replayDataKeepsPseudoBssFlagAndOldReplaysAreUnknown() {
        Json json = new Json();
        json.setIgnoreUnknownFields(true);
        // この項目がない古いリプレイは記録時の状態が不明 (null) → 再生時は現在の設定値に従う
        ReplayData old = json.fromJson(ReplayData.class, new ByteArrayInputStream(
                "{\"sha256\":\"abc\",\"mode\":1}".getBytes(StandardCharsets.UTF_8)));
        assertNull(old.pseudoBss);
        // 保存した値はそのまま読み戻せる
        ReplayData rd = new ReplayData();
        rd.pseudoBss = true;
        ReplayData back = json.fromJson(ReplayData.class, json.toJson(rd));
        assertTrue(back.pseudoBss);
    }

    @Test
    void overrideReloadsChartWhenConversionStateDiffers(@TempDir Path dir) throws Exception {
        Path bms = dir.resolve("chart.bme");
        Files.writeString(bms, CHART, StandardCharsets.US_ASCII);

        PlayerConfig pconfig = new PlayerConfig();
        pconfig.setPseudoBssAsBss(false);
        PlayerResource resource = newResource(pconfig);

        // 設定は変換なしで読み込んだ状態 (CN モード)
        BMSModel loaded = resource.loadBMSModel(new ChartInformation(bms, BMSModel.LNTYPE_CHARGENOTE, null));
        assertNotNull(loaded);
        assertFalse(PseudoBssConverter.isConverted(loaded));
        set(resource, "model", loaded);
        set(resource, "pseudoBssOptionEnabled", false);
        assertFalse(resource.isPseudoBssEffective());
        SongData songdata = new SongData(loaded, false);
        set(resource, "songdata", songdata);

        // 変換ありで記録したリプレイを再生する → 変換して読み直す
        BMSModel replayModel = resource.setPseudoBssOverride(true);
        assertNotSame(loaded, replayModel);
        assertTrue(resource.isPseudoBssEffective());
        assertTrue(PseudoBssConverter.isConverted(replayModel));
        assertTrue(resource.isPseudoBssApplied());
        assertEquals(loaded.getTotalNotes() - 1, replayModel.getTotalNotes());
        assertEquals(replayModel.getTotalNotes(), songdata.getNotes(), "曲データのノーツ数も追従する");

        // 同じ状態ならば読み直さない
        assertSame(replayModel, resource.setPseudoBssOverride(true));

        // 通常プレイに戻る (上書きを解除) → 設定値 (変換なし) で読み直す
        BMSModel normal = resource.setPseudoBssOverride(null);
        assertNotSame(replayModel, normal);
        assertFalse(resource.isPseudoBssEffective());
        assertFalse(PseudoBssConverter.isConverted(normal));
        assertFalse(resource.isPseudoBssApplied());
    }

    @Test
    void overrideCanDisableConversionWhenConfigEnablesIt(@TempDir Path dir) throws Exception {
        Path bms = dir.resolve("chart.bme");
        Files.writeString(bms, CHART, StandardCharsets.US_ASCII);

        PlayerConfig pconfig = new PlayerConfig();
        pconfig.setPseudoBssAsBss(true);
        PlayerResource resource = newResource(pconfig);
        BMSModel loaded = resource.loadBMSModel(new ChartInformation(bms, BMSModel.LNTYPE_CHARGENOTE, null));
        assertTrue(PseudoBssConverter.isConverted(loaded));
        set(resource, "model", loaded);
        set(resource, "pseudoBssOptionEnabled", true);

        // 変換なしで記録したリプレイを再生する → 変換せずに読み直す
        BMSModel replayModel = resource.setPseudoBssOverride(false);
        assertFalse(PseudoBssConverter.isConverted(replayModel));
        assertFalse(resource.isPseudoBssEffective());

        // 記録時の状態が不明な古いリプレイ (null) は設定値 (変換あり) に従う
        BMSModel oldReplayModel = resource.setPseudoBssOverride(null);
        assertTrue(PseudoBssConverter.isConverted(oldReplayModel));
        assertTrue(resource.isPseudoBssEffective());
    }

    @Test
    void doesNotReloadWhenChartHasNothingToConvert(@TempDir Path dir) throws Exception {
        // 疑似 BSS のない譜面 (LN 終端から 8 分後にノーツ)
        Path bms = dir.resolve("plain.bme");
        Files.writeString(bms, CHART.replace("#00116:00000000000000000400000000000000",
                "#00116:00000000000000000000040000000000"), StandardCharsets.US_ASCII);

        PlayerConfig pconfig = new PlayerConfig();
        pconfig.setPseudoBssAsBss(true);
        PlayerResource resource = newResource(pconfig);
        BMSModel loaded = resource.loadBMSModel(new ChartInformation(bms, BMSModel.LNTYPE_CHARGENOTE, null));
        assertFalse(PseudoBssConverter.isConverted(loaded));
        set(resource, "model", loaded);
        set(resource, "pseudoBssOptionEnabled", true);

        // 変換なしのリプレイでも、変換されていない譜面は読み直さない
        assertSame(loaded, resource.setPseudoBssOverride(false));
        assertFalse(resource.isPseudoBssEffective());
    }

    /**
     * PlayerResource のコンストラクタは BGA 用テクスチャ (OpenGL コンテキスト) を必要とするため、
     * コンストラクタを通さずに生成し、テストで使うフィールドだけを設定する。
     */
    private static PlayerResource newResource(PlayerConfig pconfig) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) f.get(null);
        PlayerResource resource = (PlayerResource) unsafe.allocateInstance(PlayerResource.class);
        set(resource, "pconfig", pconfig);
        return resource;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = PlayerResource.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
