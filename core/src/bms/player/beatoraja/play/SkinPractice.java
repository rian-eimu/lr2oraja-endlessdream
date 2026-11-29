package bms.player.beatoraja.play;

import java.util.function.IntToDoubleFunction;

import bms.model.Mode;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.SkinNoteDistributionGraph;
import bms.player.beatoraja.skin.SkinObject;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.GdxRuntimeException;
import com.badlogic.gdx.utils.IntMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * プラクティス項目表示用オブジェクト
 *
 * @author exch
 */
public final class SkinPractice extends SkinObject {
	private static final Logger logger = LoggerFactory.getLogger(SkinPractice.class);
	private static final int MAX_VISIBLE_ITEMS = 16;
	/** スキン未定義時の表示の文字の大きさ（以下の距離は全てこの大きさのときの値） */
	static final int LEGACY_FONT_SIZE = 18;
	/** 表示が枠に収まらないときに、文字を縮める下限 */
	static final int LEGACY_MIN_FONT_SIZE = 12;
	/** 行の間隔 */
	static final float LEGACY_LINE_SPACING = 22;
	/** 項目名の左端から値までの距離 */
	static final float LEGACY_VALUE_OFFSET = 150;
	/** 項目名の左端から判定数までの距離 */
	static final float LEGACY_JUDGE_OFFSET = 250;
	/** 項目の最後の行とキー説明の間にあける幅 */
	static final float LEGACY_HELP_MARGIN = 12;
	/**
	 * 項目の先頭からキー説明の2行目の下端までの高さ（行の間隔などから計算した値）。
	 * キー説明は、項目の数と同じ行数だけ下から描く
	 */
	static final float LEGACY_CONTENT_HEIGHT = LEGACY_LINE_SPACING * (PracticeConfiguration.elements.length + 1)
			+ LEGACY_HELP_MARGIN + LEGACY_FONT_SIZE;
	/**
	 * キー説明を描かないとき（演奏中）の、項目の先頭から最後の項目の下端までの高さ
	 */
	static final float LEGACY_CONTENT_HEIGHT_WITHOUT_HELP = LEGACY_LINE_SPACING * (PracticeConfiguration.elements.length - 1)
			+ LEGACY_FONT_SIZE;
	/** 判定数の行の見出し。どれも同じ文字数にそろえてある */
	private static final String[] LEGACY_JUDGE_LABELS = {"PGREAT :", "GREAT  :", "GOOD   :", "BAD    :", "POOR   :", "KPOOR  :"};
	/** 判定数の行の書式（見出しと3つの判定数） */
	private static final String LEGACY_JUDGE_FORMAT = "%s %d %d %d";
	/** 判定数の幅を見積もるための文字列（判定数が各4桁のとき）。描く行と同じ見出しと書式で作る */
	private static final String LEGACY_JUDGE_SAMPLE = String.format(LEGACY_JUDGE_FORMAT, LEGACY_JUDGE_LABELS[0], 9999, 9999, 9999);

	private final int visibleItems;
	private final SkinNoteDistributionGraph[] graphs = {
			new SkinNoteDistributionGraph(SkinNoteDistributionGraph.TYPE_NORMAL, 500, 0, 0, 0, 0),
			new SkinNoteDistributionGraph(SkinNoteDistributionGraph.TYPE_JUDGE, 500, 0, 0, 0, 0),
			new SkinNoteDistributionGraph(SkinNoteDistributionGraph.TYPE_EARLYLATE, 500, 0, 0, 0, 0),
	};

	/** 作ったフォント（文字の大きさごと）。dispose まで持っておき、選び直すときに作り直さない */
	private final IntMap<BitmapFont> legacyFonts = new IntMap<>();
	/** 表示の大きさを測るための、基準の大きさのフォント */
	private BitmapFont legacyBaseFont;
	/** 描くためのフォント */
	private BitmapFont legacyFont;
	private int legacyFontSize;
	/** 文字の大きさを選ぶ間だけ使う。必要になったときに作り、選び終えたら解放する */
	private FreeTypeFontGenerator legacyFontGenerator;
	/** フォントを作れなかったら、dispose まで作り直さない */
	private boolean legacyFontGenerationFailed;
	/** 基準のフォントに対する、描くフォントの字幅の比。値と判定数の位置に掛ける */
	private float legacyWidthScale = 1;
	private String legacyFontPath;
	private final GlyphLayout legacyLayout = new GlyphLayout();
	/** 前回、文字の大きさを決めたときの枠の大きさとキー説明。同じなら決め直さない */
	private float fittedRegionWidth = -1;
	private float fittedRegionHeight = -1;
	private String fittedHelpLine1;
	private String fittedHelpLine2;
	private boolean legacyResourcesInitialized;
	private BMSPlayer player;
	private long time;

	public SkinPractice(int visibleItems) {
		this.visibleItems = Math.max(0, Math.min(visibleItems, MAX_VISIBLE_ITEMS));
	}

	@Override
	public void prepare(long time, MainState state) {
		super.prepare(time, state);
		if (state instanceof BMSPlayer player) {
			this.player = player;
			this.time = time;
			if (visibleItems > 0) {
				player.getPracticeConfiguration().setVisibleItemCount(visibleItems);
			} else {
				initializeLegacyResources(player.main.getConfig());
			}
		}
	}

	/**
	 * Prepares the legacy Practice UI to be drawn in a BGA object's area.
	 */
	void prepareFallback(long time, BMSPlayer player, Rectangle region) {
		this.player = player;
		this.time = time;
		this.region.set(region);
		this.draw = true;
		initializeLegacyResources(player.main.getConfig());
	}

	@Override
	public void draw(SkinObjectRenderer sprite) {
		if (visibleItems == 0 && player != null) {
			drawLegacy(sprite);
		}
	}

	private void initializeLegacyResources(Config config) {
		if (legacyResourcesInitialized) {
			return;
		}
		legacyResourcesInitialized = true;
		legacyFontPath = config.getSystemfontpath();
		legacyFontGenerationFailed = false;
		try {
			legacyBaseFont = legacyFontAt(LEGACY_FONT_SIZE);
		} finally {
			disposeLegacyFontGenerator();
		}
		legacyFont = legacyBaseFont;
		legacyFontSize = LEGACY_FONT_SIZE;
		legacyWidthScale = 1;
		fittedRegionWidth = -1;
		fittedRegionHeight = -1;

		for (SkinNoteDistributionGraph graph : graphs) {
			graph.setDestination(0, 0, 0, 0, 0, 0, 255, 255, 255, 255, 0, 0, 0, 0, 0, 0, new int[0]);
		}
	}

	/**
	 * 指定した大きさのフォントを返す。まだ作っていなければ作って持っておく。作れなければ null。
	 */
	private BitmapFont legacyFontAt(int size) {
		BitmapFont font = legacyFonts.get(size);
		if (font != null || legacyFontGenerationFailed) {
			return font;
		}
		try {
			if (legacyFontGenerator == null) {
				legacyFontGenerator = new FreeTypeFontGenerator(Gdx.files.internal(legacyFontPath));
			}
			FreeTypeFontParameter parameter = new FreeTypeFontParameter();
			parameter.size = size;
			font = legacyFontGenerator.generateFont(parameter);
			legacyFonts.put(size, font);
			return font;
		} catch (GdxRuntimeException e) {
			logger.warn("Practice Font読み込み失敗");
			legacyFontGenerationFailed = true;
			return null;
		}
	}

	private void disposeLegacyFontGenerator() {
		if (legacyFontGenerator != null) {
			legacyFontGenerator.dispose();
			legacyFontGenerator = null;
		}
	}

	/**
	 * 表示が枠に収まる文字の大きさを選び、描くフォントをその大きさにする。
	 * 字幅は大きさに比例せず整数に丸められるので、候補の大きさごとに実際のフォントで測る。
	 * 枠の大きさとキー説明が前回と同じなら選び直さない。
	 */
	private void fitLegacyFontToRegion(String helpLine1, String helpLine2) {
		if (legacyBaseFont == null || region.width <= 0 || region.height <= 0
				|| (region.width == fittedRegionWidth && region.height == fittedRegionHeight
						&& helpLine1.equals(fittedHelpLine1) && helpLine2.equals(fittedHelpLine2))) {
			return;
		}
		fittedRegionWidth = region.width;
		fittedRegionHeight = region.height;
		fittedHelpLine1 = helpLine1;
		fittedHelpLine2 = helpLine2;

		final LegacyTextWidths widths = (size, text) -> {
			BitmapFont font = legacyFontAt(size);
			return font != null ? measure(font, text) : -1;
		};
		try {
			int size = legacyFontSize(region.width, region.height, widths, helpLine1, helpLine2);
			BitmapFont font = legacyFontAt(size);
			if (font == null) {
				size = LEGACY_FONT_SIZE;
				font = legacyBaseFont;
			}
			legacyFont = font;
			legacyFontSize = size;
			legacyWidthScale = measure(font, LEGACY_JUDGE_SAMPLE) / measure(legacyBaseFont, LEGACY_JUDGE_SAMPLE);
		} finally {
			disposeLegacyFontGenerator();
		}
	}

	/**
	 * 文字の大きさごとに文字列の幅を測る。その大きさのフォントを作れないときは負の値を返す。
	 */
	@FunctionalInterface
	interface LegacyTextWidths {
		float width(int size, String text);
	}

	/**
	 * 表示が枠に収まる最大の文字の大きさを返す。各大きさの幅は、その大きさのフォントで実際に測る。
	 * 判定数の位置は、基準の大きさとの字幅の比で縮めて見積もる（drawLegacy と同じ）。
	 */
	static int legacyFontSize(float regionWidth, float regionHeight, LegacyTextWidths widths, String helpLine1, String helpLine2) {
		final float baseSampleWidth = widths.width(LEGACY_FONT_SIZE, LEGACY_JUDGE_SAMPLE);
		final float contentHeight = helpLine1.isEmpty() && helpLine2.isEmpty()
				? LEGACY_CONTENT_HEIGHT_WITHOUT_HELP : LEGACY_CONTENT_HEIGHT;
		return legacyFontSize(regionWidth, regionHeight, contentHeight, size -> {
			final float sampleWidth = widths.width(size, LEGACY_JUDGE_SAMPLE);
			if (sampleWidth < 0) {
				return Double.MAX_VALUE;
			}
			return legacyContentWidth(sampleWidth / baseSampleWidth, sampleWidth,
					widths.width(size, helpLine1), widths.width(size, helpLine2));
		});
	}

	/**
	 * 項目名の左端から表示の右端までの幅を返す。判定数の行とキー説明のうち長いほう。
	 * 判定数の位置は drawLegacy と同じ {@link #legacyJudgeOffset(float)} で求める。
	 *
	 * @param widthScale 基準のフォントに対する字幅の比
	 * @param judgeSampleWidth 判定数が各4桁の行の幅
	 */
	static float legacyContentWidth(float widthScale, float judgeSampleWidth, float helpLine1Width, float helpLine2Width) {
		return Math.max(legacyJudgeOffset(widthScale) + judgeSampleWidth, Math.max(helpLine1Width, helpLine2Width));
	}

	/**
	 * 項目名の左端から値までの距離を返す。文字数で見た並びを基準の大きさのときと同じに保つため、字幅の比で縮める。
	 */
	static float legacyValueOffset(float widthScale) {
		return LEGACY_VALUE_OFFSET * widthScale;
	}

	/**
	 * 項目名の左端から判定数までの距離を返す。値と同じく字幅の比で縮める。
	 */
	static float legacyJudgeOffset(float widthScale) {
		return LEGACY_JUDGE_OFFSET * widthScale;
	}

	private float measure(BitmapFont font, String text) {
		legacyLayout.setText(font, text);
		return legacyLayout.width;
	}

	/**
	 * 表示が枠に収まる最大の文字の大きさを返す。基準の大きさから1ずつ小さくして調べる。
	 * どの大きさでも収まらないときは下限の大きさを返す（小さくしすぎると読めないため）。
	 *
	 * @param contentWidthAt 文字の大きさを受け取り、その大きさで描いたときの、項目名の左端から表示の右端までの幅を返す。
	 *                       高さが収まる大きさについてだけ呼ぶ
	 */
	static int legacyFontSize(float regionWidth, float regionHeight, IntToDoubleFunction contentWidthAt) {
		return legacyFontSize(regionWidth, regionHeight, LEGACY_CONTENT_HEIGHT, contentWidthAt);
	}

	/**
	 * @param contentHeight 基準の大きさで描いたときの、項目の先頭から表示の下端までの高さ
	 */
	static int legacyFontSize(float regionWidth, float regionHeight, float contentHeight, IntToDoubleFunction contentWidthAt) {
		for (int size = LEGACY_FONT_SIZE; size > LEGACY_MIN_FONT_SIZE; size--) {
			if (legacyFitsHeight(regionHeight, size, contentHeight) && legacyFitsWidth(regionWidth, contentWidthAt.applyAsDouble(size))) {
				return size;
			}
		}
		return LEGACY_MIN_FONT_SIZE;
	}

	/**
	 * 縦は、項目の先頭（枠の上から8分の1）からノーツ分布のグラフ（枠の下4分の1）の上までに収める。
	 */
	static boolean legacyFitsHeight(float regionHeight, int size, float contentHeight) {
		return contentHeight * size / LEGACY_FONT_SIZE <= regionHeight * 5 / 8;
	}

	/**
	 * 横は、項目名の左端（枠の左から8分の1）から枠の右端までに収める。
	 */
	static boolean legacyFitsWidth(float regionWidth, double contentWidth) {
		return contentWidth <= regionWidth * 7 / 8;
	}

	private void drawLegacy(SkinObjectRenderer sprite) {
		PracticeConfiguration practice = player.getPracticeConfiguration();
		final Color unfocusedColor = practice.isHorizontalInputMode() ? Color.GRAY : Color.CYAN;
		final Color focusedColor = practice.isInputTurbo() ? Color.ORANGE : Color.YELLOW;
		float x = region.x + region.width / 8;
		float y = region.y + region.height * 7 / 8;
		if (legacyFont != null) {
			String helpLine1 = "";
			String helpLine2 = "";
			Mode mode = practice.getModel().getMode();
			if (mode == Mode.POPN_9K) {
				helpLine1 = "KEYS: 2/8=UP, 3/7=DOWN, 4=LEFT, 6=RIGHT,";
				helpLine2 = "5=TURBO";
			} else if (mode == Mode.KEYBOARD_24K || mode == Mode.KEYBOARD_24K_DOUBLE) {
				helpLine1 = "KEYS: F#1/A#1=UP, G1/A1=DOWN, F1=LEFT,";
				helpLine2 = "B1=RIGHT, D#1/G#1=TURBO";
			} else {
				helpLine1 = "KEYS: SCR=UP/DOWN, 2+SCR=LEFT/RIGHT, 4=TURBO";
			}
			// キー説明は練習メニューの画面でだけ描く。演奏中は練習メニューを操作できないので、その分の高さを項目に使う
			if (player.getState() != BMSPlayer.STATE_PRACTICE) {
				helpLine1 = "";
				helpLine2 = "";
			} else if (player.resource.mediaLoadFinished()) {
				if (!helpLine2.isEmpty()) {
					helpLine2 += ". ";
				}
				helpLine2 += mode == Mode.KEYBOARD_24K || mode == Mode.KEYBOARD_24K_DOUBLE
						? "PRESS C1 TO PLAY" : "PRESS 1KEY TO PLAY";
			}

			fitLegacyFontToRegion(helpLine1, helpLine2);
			// 縦の位置は文字の大きさの比で、横の位置は字幅の比で縮める
			final float scale = (float) legacyFontSize / LEGACY_FONT_SIZE;
			final float ySpacing = LEGACY_LINE_SPACING * scale;
			int row = 0;
			for (int i = 0; i < PracticeConfiguration.elements.length; i++) {
				if (practice.isElementAvailable(i)) {
					Color color = practice.getCursorPosition() == i ? focusedColor : unfocusedColor;
					float itemY = y - ySpacing * row++;
					sprite.draw(legacyFont, practice.getItemLabel(i), x, itemY, color);
					sprite.draw(legacyFont, practice.getItemValue(i), x + legacyValueOffset(legacyWidthScale), itemY, color);
				}
			}
			final int helpRow = PracticeConfiguration.elements.length;
			sprite.draw(legacyFont, helpLine1, x, y - ySpacing * helpRow - LEGACY_HELP_MARGIN * scale, Color.ORANGE);
			sprite.draw(legacyFont, helpLine2, x, y - ySpacing * (helpRow + 1) - LEGACY_HELP_MARGIN * scale, Color.ORANGE);

			for (int i = 0; i < LEGACY_JUDGE_LABELS.length; i++) {
				sprite.draw(legacyFont,
						String.format(LEGACY_JUDGE_FORMAT, LEGACY_JUDGE_LABELS[i], player.getJudgeCount(i, true) + player.getJudgeCount(i, false),
								player.getJudgeCount(i, true), player.getJudgeCount(i, false)),
						x + legacyJudgeOffset(legacyWidthScale), y - (i * ySpacing), Color.WHITE);
			}
		}

		PracticeConfiguration.PracticeProperty property = practice.getPracticeProperty();
		graphs[property.graphtype].draw(sprite, time, player,
				new Rectangle(region.x, region.y, region.width, region.height / 4), property.starttime,
				property.endtime, property.freq / 100f);
	}

	@Override
	public void dispose() {
		for (BitmapFont font : legacyFonts.values()) {
			font.dispose();
		}
		legacyFonts.clear();
		legacyFont = null;
		legacyBaseFont = null;
		disposeLegacyFontGenerator();
		fittedRegionWidth = -1;
		fittedRegionHeight = -1;
		for (SkinNoteDistributionGraph graph : graphs) {
			graph.dispose();
		}
		legacyResourcesInitialized = false;
	}
}

