package bms.player.beatoraja.play;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SkinPractice のスキン未定義時の表示で、文字の大きさを選ぶ処理の単体テスト
 */
class SkinPracticeTest {

    /** 基準の大きさ（18px）で描いたときの表示の幅（判定数の位置 250 + 判定数が各4桁の行の幅 205） */
    private static final double BASE_CONTENT_WIDTH = 455;

    /** 幅が文字の大きさに比例するとしたときの幅 */
    private static double proportionalWidth(int size) {
        return BASE_CONTENT_WIDTH * size / SkinPractice.LEGACY_FONT_SIZE;
    }

    /** 字送りが文字の大きさの半分を切り上げた整数になるフォント（VL Gothic の半角）での幅 */
    private static double roundedWidth(int size) {
        return BASE_CONTENT_WIDTH * Math.ceil(size / 2.0) / 9;
    }

    @Test
    @DisplayName("枠が十分に大きいときは、基準の大きさのままであること")
    void testKeepsDefaultSizeInLargeRegion() {
        assertEquals(SkinPractice.LEGACY_FONT_SIZE,
                SkinPractice.legacyFontSize(760, 760, SkinPracticeTest::proportionalWidth));
    }

    @Test
    @DisplayName("比例を仮定せず、大きさごとに渡された幅で収まる大きさを選ぶこと")
    void testUsesGivenWidthAtEachSize() {
        // 幅 382 の枠に収められる幅は 334.25。比例なら 13 で 328.6 に収まるが、
        // 字送りを切り上げる近似では 13 の字送りが 7 になり 353.9 で収まらず、13 以上はどれも収まらないので下限の 12 になる
        assertEquals(13, SkinPractice.legacyFontSize(382, 656, SkinPracticeTest::proportionalWidth));
        assertEquals(12, SkinPractice.legacyFontSize(382, 656, SkinPracticeTest::roundedWidth));
    }

    @Test
    @DisplayName("ちょうど収まる大きさを選び、それより大きい大きさは選ばないこと")
    void testPicksLargestSizeThatFits() {
        // 幅 400 の枠に収められる幅は 350。14 * 25 = 350 は収まり、15 * 25 = 375 は収まらない
        assertEquals(14, SkinPractice.legacyFontSize(400, 1000, size -> size * 25.0));
    }

    @Test
    @DisplayName("枠の高さが足りないときは、高さに収まる大きさまで縮め、高さが収まらない大きさの幅は測らないこと")
    void testShrinksToFitHeightWithoutMeasuringTooLargeSizes() {
        // 収められる高さ（枠の高さの 5/8）を、13.5px のときの表示の高さにする。13px は収まり、14px は収まらない
        // （項目の数が変わって表示の高さが変わっても成り立つように、枠の高さを表示の高さから求める）
        float regionHeight = SkinPractice.LEGACY_CONTENT_HEIGHT * 13.5f / SkinPractice.LEGACY_FONT_SIZE * 8 / 5;
        List<Integer> measured = new ArrayList<>();
        int size = SkinPractice.legacyFontSize(1000, regionHeight, s -> {
            measured.add(s);
            return proportionalWidth(s);
        });
        assertEquals(13, size);
        assertEquals(List.of(13), measured);
    }

    @Test
    @DisplayName("枠が小さすぎるときは、下限の大きさより小さくしないこと")
    void testDoesNotGoBelowMinimum() {
        assertEquals(SkinPractice.LEGACY_MIN_FONT_SIZE,
                SkinPractice.legacyFontSize(180, 260, SkinPracticeTest::roundedWidth));
    }

    /** すべての字の字送りが「大きさの半分を切り上げた整数」になるフォント（VL Gothic の半角と同じ）で測った幅 */
    private static float monospaceWidth(int size, String text) {
        return text.length() * (float) Math.ceil(size / 2.0);
    }

    private static final String HELP_LINE1 = "KEYS: SCR=UP/DOWN, 2+SCR=LEFT/RIGHT, 4=TURBO";
    private static final String HELP_LINE2 = "PRESS 1KEY TO PLAY";

    @Test
    @DisplayName("大きさごとに測った幅と字幅の比で、判定数が各4桁でも収まる最大の大きさを選ぶこと")
    void testChoosesSizeByMeasuredWidths() {
        // 幅 382 の枠に収められる幅は 334.25。判定数の行は 23 文字
        // 13px: 字送り 7。判定数の位置 250 * 7 / 9 = 194.4、行の幅 161 で 355.4 となり収まらない
        // 13 以上はどれも収まらないので下限の 12 になる（12px なら判定数の位置 166.7、行の幅 138 で 304.7 となり収まる）
        assertEquals(12, SkinPractice.legacyFontSize(382, 656, SkinPracticeTest::monospaceWidth, HELP_LINE1, HELP_LINE2));
    }

    @Test
    @DisplayName("判定数の位置を字幅の比で縮めて見積もること")
    void testEstimatesJudgeOffsetByWidthScale() {
        // 幅 458 の枠に収められる幅は 400.75
        // 15px（字送り 8）: 判定数の位置 250 * 8 / 9 = 222.2、行の幅 184 で 406.2 となり収まらない
        // 14px（字送り 7）: 判定数の位置 250 * 7 / 9 = 194.4、行の幅 161 で 355.4 となり収まる
        // （位置を文字の大きさの比で縮めると 15px が、縮めないと 12px が選ばれる）
        assertEquals(14, SkinPractice.legacyFontSize(458, 656, SkinPracticeTest::monospaceWidth, HELP_LINE1, HELP_LINE2));
    }

    @Test
    @DisplayName("キー説明が判定数の行より長いときは、キー説明が収まる大きさを選ぶこと")
    void testChoosesSizeByLongerHelpLine() {
        // 幅 600 の枠に収められる幅は 525。60 文字のキー説明は 18px・17px（字送り 9）で 540、16px（字送り 8）で 480
        String longHelpLine = "X".repeat(60);
        assertEquals(16, SkinPractice.legacyFontSize(600, 1000, SkinPracticeTest::monospaceWidth, longHelpLine, HELP_LINE2));
    }

    @Test
    @DisplayName("キー説明を描かないとき（演奏中）は、キー説明の分の高さを除いて大きさを選ぶこと")
    void testChoosesLargerSizeWithoutHelpLines() {
        // 高さ 400 の枠に収められる高さは 250
        // キー説明あり: 表示の高さ 360 の 13/18 = 260 で収まらず、下限の 12 になる
        // キー説明なし: 表示の高さ 304 の 14/18 = 236.4 で収まり、15/18 = 253.3 は収まらない
        assertEquals(12, SkinPractice.legacyFontSize(1000, 400, SkinPracticeTest::monospaceWidth, HELP_LINE1, HELP_LINE2));
        assertEquals(14, SkinPractice.legacyFontSize(1000, 400, SkinPracticeTest::monospaceWidth, "", ""));
    }

    @Test
    @DisplayName("フォントを作れない大きさは選ばないこと")
    void testSkipsSizesThatCannotBeCreated() {
        // 幅 420 の枠に収められる幅は 367.5。14px（字送り 7）は 355.4 で収まるが、作れないとして 13px を選ぶ
        // （選び方の関数としての約束事。ゲームの中では、一度フォントを作れないとそれ以降は作らず、18px に戻る）
        SkinPractice.LegacyTextWidths widths = (size, text) -> size == 14 ? -1 : monospaceWidth(size, text);
        assertEquals(14, SkinPractice.legacyFontSize(420, 656, SkinPracticeTest::monospaceWidth, HELP_LINE1, HELP_LINE2));
        assertEquals(13, SkinPractice.legacyFontSize(420, 656, widths, HELP_LINE1, HELP_LINE2));
    }

    @Test
    @DisplayName("見積もる幅は、legacyJudgeOffset で求めた判定数の位置に判定数の行の幅を足したものであること")
    void testContentWidthUsesSameJudgeOffsetAsDrawing() {
        // 13px の VL Gothic（字幅の比 158 / 205）。キー説明は判定数の行より短い
        float widthScale = 158f / 205f;
        assertEquals(SkinPractice.legacyJudgeOffset(widthScale) + 158f,
                SkinPractice.legacyContentWidth(widthScale, 158f, 100f, 120f));
    }

    @Test
    @DisplayName("キー説明が判定数の行より長いときは、キー説明の幅になること")
    void testContentWidthUsesLongerHelpLine() {
        assertEquals(500f, SkinPractice.legacyContentWidth(1f, 205f, 500f, 120f));
    }

    @Test
    @DisplayName("基準の大きさでは、値と判定数の位置が変更前と同じであること")
    void testOffsetsAtDefaultSizeAreUnchanged() {
        assertEquals(150f, SkinPractice.legacyValueOffset(1f));
        assertEquals(250f, SkinPractice.legacyJudgeOffset(1f));
    }
}
