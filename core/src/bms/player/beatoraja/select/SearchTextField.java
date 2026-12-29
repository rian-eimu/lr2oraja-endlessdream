package bms.player.beatoraja.select;

import bms.player.beatoraja.ScoreLnmode;
import bms.player.beatoraja.Resolution;
import bms.player.beatoraja.SpriteBatchHelper;
import bms.player.beatoraja.input.KeyBoardInputProcesseor.ControlKeys;
import bms.player.beatoraja.input.text.ImeBridge;
import bms.player.beatoraja.input.text.TextInputDiagnostics;
import bms.player.beatoraja.input.text.TextInputSession;
import bms.player.beatoraja.input.text.ime.ImeBridgeFactory;
import bms.player.beatoraja.input.text.ime.WindowsGameplayIme;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.SearchWordBar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.select.bar.GradeBar;
import bms.player.beatoraja.skin.SkinTextClipboard;
import bms.player.beatoraja.CourseData;
import bms.player.beatoraja.song.SongData;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.*;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.ui.TextField.TextFieldListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.FocusListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.GdxRuntimeException;
import com.badlogic.gdx.utils.viewport.FitViewport;

/**
 * 楽曲検索用テキストフィールド
 *
 * @author exch
 */
public class SearchTextField extends Stage {
	private static final Logger logger = LoggerFactory.getLogger(SearchTextField.class);
	
	// TOTO ユーザー定義のBitmapFontも使えるようにしたい
	
	/**
	 * フォント生成用クラス
	 */
	private FreeTypeFontGenerator generator;
	/**
	 * フォント
	 */
	private BitmapFont searchfont;

	private TextField search;
	private TextField.TextFieldStyle textFieldStyle;
	private Texture cursorTexture;
	private Texture selectionTexture;
	/**
	 * 画面クリック感知用Actor
	 */
	private Group screen;

	private final MusicSelector selector;
	private ImeBridge bridge;
	private TextInputSession session;
	private Runnable publishImeCaret;
	private boolean imeAttached;
	private boolean closingSession;

	public SearchTextField(MusicSelector selector, Resolution resolution) {
		super(new FitViewport(resolution.width, resolution.height), SpriteBatchHelper.createSpriteBatch());
		this.selector = selector;
		this.bridge = ImeBridgeFactory.create(selector.main.getConfig().isImeBridgeEnabled());

		final Rectangle r = ((MusicSelectSkin) selector.getSkin()).getSearchTextRegion();

		try {
			generator = new FreeTypeFontGenerator(Gdx.files.internal(selector.main.getConfig().getSystemfontpath()));
			FreeTypeFontGenerator.FreeTypeFontParameter parameter = new FreeTypeFontGenerator.FreeTypeFontParameter();
			parameter.size = (int) r.height;
			parameter.incremental = true;
			searchfont = generator.generateFont(parameter);

			textFieldStyle = new TextField.TextFieldStyle(); // background
			textFieldStyle.font = searchfont;
			textFieldStyle.fontColor = Color.WHITE;
			
			Pixmap cursorp = new Pixmap(8, 8, Pixmap.Format.RGBA8888);
			cursorp.setColor(Color.toIntBits(255, 255, 255, 255));
			cursorp.fill();
			cursorTexture = new Texture(cursorp);
			textFieldStyle.cursor = new TextureRegionDrawable(new TextureRegion(cursorTexture));
			cursorp.dispose();

			Pixmap selectionp = new Pixmap(2, 8, Pixmap.Format.RGBA8888);
			selectionp.setColor(Color.toIntBits(255, 255, 255, 255));
			selectionp.fill();
			selectionTexture = new Texture(selectionp);
			textFieldStyle.selection = new TextureRegionDrawable(new TextureRegion(selectionTexture));
			selectionp.dispose();
			
			textFieldStyle.messageFont = searchfont;
			textFieldStyle.messageFontColor = Color.GRAY;

			search = new TextField("", textFieldStyle) {
				private final Vector2 caretBottom = new Vector2();
				private final Vector2 caretTop = new Vector2();
				private float caretX, caretY;
				{ publishImeCaret = this::publishCaret; }

				private void publishCaret() {
					if (session == null || !session.usesIme() || getStage() == null) return;
					calculateOffsets();
					BitmapFont font = getStyle().font;
					var background = getBackgroundDrawable();
					caretX = textOffset + glyphPositions.get(cursor) - glyphPositions.get(visibleTextStart)
							+ fontOffset + font.getData().cursorX + (background != null ? background.getLeftWidth() : 0);
					caretY = getTextY(font, background) - textHeight - font.getDescent();
					localToStageCoordinates(caretBottom.set(caretX, caretY));
					localToStageCoordinates(caretTop.set(caretX + 2, caretY + textHeight));
					getStage().stageToScreenCoordinates(caretBottom);
					getStage().stageToScreenCoordinates(caretTop);
					bridge.caret(session.id(), Math.min(caretBottom.x, caretTop.x), Math.min(caretBottom.y, caretTop.y),
							Math.abs(caretTop.x - caretBottom.x), Math.abs(caretTop.y - caretBottom.y),
							Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
				}

				@Override
				public void draw(Batch batch, float alpha) {
					super.draw(batch, alpha);
					if (session == null || !session.usesIme() || getStage() == null) return;
					publishCaret();
					// 変換中（プリエディット）文字列の下に下線を描画する
					if (session.isComposing()) {
						int from = Math.min(glyphPositions.size - 1, session.preeditStart());
						int to = Math.min(glyphPositions.size - 1, from + session.preedit().length());
						float left = Math.max(0, caretX + glyphPositions.get(from) - glyphPositions.get(cursor));
						float right = Math.min(getWidth(), caretX + glyphPositions.get(to) - glyphPositions.get(cursor));
						if (right > left) {
							getStyle().cursor.draw(batch, getX() + left, getY() + caretY, right - left, 1);
						}
					}
				}

				@Override
				public void act(float delta) {
					super.act(delta);
					updateImeSession();
				}

				@Override
				protected InputListener createInputListener() {
					return new TextFieldClickListener() {
						@Override
						public boolean keyDown(InputEvent event, int keycode) {
							// ネイティブ IME 利用時は Scene2D 側の生キー処理を無効化し重複入力を防ぐ
							if (session != null && session.usesIme()) return true;
							try {
								return super.keyDown(event, keycode);
							} catch (SkinTextClipboard.WriteFailure e) {
								return true;
							}
						}

						@Override
						public boolean keyTyped(InputEvent event, char character) {
							if (session != null && session.usesIme()) return true;
							int position = getCursorPosition();
							String value = getText();
							if (getSelection().isEmpty()) {
								if (character == '\b' && position >= 2
										&& Character.isSurrogatePair(value.charAt(position - 2), value.charAt(position - 1))) {
									setSelection(position - 2, position);
								} else if (character == 127 && position + 1 < value.length()
										&& Character.isSurrogatePair(value.charAt(position), value.charAt(position + 1))) {
									setSelection(position, position + 2);
								}
							}
							return super.keyTyped(event, character);
						}
					};
				}
			};
			search.setOnlyFontChars(false);
			search.setClipboard(new SkinTextClipboard(() -> Gdx.app.getClipboard()));
			search.setMessageText("search song");
			search.setTextFieldListener(new TextFieldListener() {

				public void keyTyped(TextField textField, char key) {
					if (key == '\n' || key == 13) {
						submitSearch(textField, textField.getText());
						textField.getOnscreenKeyboard().show(false);
						setKeyboardFocus(null);
					}
				}

			});
			search.setBounds(r.x, r.y, r.width, r.height);
			search.setMaxLength(50);
			search.setFocusTraversal(false);

			search.setVisible(true);
			search.addListener(new FocusListener() {
				@Override
				public void keyboardFocusChanged(FocusEvent event, Actor actor, boolean focused) {
					if (focused) {
						beginImeSession();
					} else {
						endImeSession();
					}
				}
			});

			screen = new Group();
			screen.setBounds(0, 0, resolution.width, resolution.height);
			screen.addListener(new ClickListener() {
				public boolean touchDown(InputEvent event, float x, float y, int pointer, int button) {
					if (getKeyboardFocus() != null && !r.contains(x, y)) {
						unfocus(selector);
					}
					return false;
				}
			});
			screen.addActor(search);
			addActor(screen);
		} catch (GdxRuntimeException e) {
			logger.warn("Search Text読み込み失敗");
		}
	}

	private void submitSearch(TextField textField, String query) {
		if (query != null && query.length() > 0) {
			if (query.equalsIgnoreCase("/deletescore")) {
				Bar current = selector.getBarManager().getSelected();
				if (current instanceof SongBar && ((SongBar) current).existsSong()) {
					SongData song = ((SongBar) current).getSongData();
					int lnmode = selector.main.getPlayerResource().getPlayerConfig().getLnmode(song.getMode());
					selector.main.getPlayDataAccessor().deleteScoreData(song.getSha256(), true, ScoreLnmode.of(song, lnmode));
					selector.getScoreDataCache().update(song, lnmode);
					((SongBar) current).setScore(selector.getScoreDataCache().readScoreData(song, lnmode));
					textField.setText("");
					textField.setMessageText("Score Deleted (Mode " + ScoreLnmode.of(song, lnmode) + ")");
					textFieldStyle.messageFontColor = Color.RED;
					selector.selectedBarMoved();
					selector.main.getInputProcessor().isControlKeyPressed(ControlKeys.ENTER);
				} else if (current instanceof GradeBar && ((GradeBar) current).existsAllSongs()) {
					GradeBar grade = (GradeBar) current;
					CourseData course = grade.getCourseData();
					int lnmode = selector.main.getPlayerResource().getPlayerConfig().getCourseLnmode(grade.getSongDatas());
					selector.main.getPlayDataAccessor().deleteScoreData(grade.getSongDatas(), lnmode, course.getConstraint());
					grade.setScore(null);
					grade.setMirrorScore(null);
					grade.setRandomScore(null);
					for(int i = 0;i < MusicSelector.REPLAY;i++) {
						grade.setExistsReplay(i, false);
					}
					textField.setText("");
					textField.setMessageText("Course Score Deleted");
					textFieldStyle.messageFontColor = Color.RED;
					selector.selectedBarMoved();
					selector.main.getInputProcessor().isControlKeyPressed(ControlKeys.ENTER);
				} else {
					textField.setText("");
					textField.setMessageText("Song/Course not selected");
					textFieldStyle.messageFontColor = Color.GRAY;
					selector.main.getInputProcessor().isControlKeyPressed(ControlKeys.ENTER);
				}
			} else {
				SearchWordBar swb = new SearchWordBar(selector, query);
				int count = swb.getChildren().length;
				if (count > 0) {
					selector.getBarManager().addSearch(swb);
					selector.getBarManager().updateBar(null);
					selector.getBarManager().setSelected(swb);
					textField.setText("");
					textField.setMessageText(count + " song(s) found");
					textFieldStyle.messageFontColor = Color.valueOf("00c0c0");
				} else {
					textField.setText("");
					textField.setMessageText("no song found");
					textFieldStyle.messageFontColor = Color.DARK_GRAY;
					selector.main.getInputProcessor().isControlKeyPressed(ControlKeys.ENTER);
				}
			}
		}
	}

	private void beginImeSession() {
		if (search == null || session != null) return;
		attachIme();
		try {
			session = new TextInputSession(bridge, editorState());
		} catch (RuntimeException | Error e) {
			if (ImeBridgeFactory.isNativeBridge(bridge)) {
				logger.warn("Native IME attachment failed; using GLFW text input", e);
				bridge = ImeBridge.NONE;
				session = new TextInputSession(bridge, editorState());
			} else {
				detachIme();
				throw e;
			}
		}
		selector.main.getInputProcessor().getKeyBoardInputProcesseor().setTextInputMode(true, session.usesIme());
		TextInputDiagnostics.editor("editor-focus", session, search.getText(), null);
		if (session.usesIme() && publishImeCaret != null) {
			publishImeCaret.run();
		}
	}

	private void endImeSession() {
		if (closingSession) return;
		closingSession = true;
		try {
			if (session != null) {
				try {
					session.close();
				} finally {
					session = null;
				}
			}
			selector.main.getInputProcessor().getKeyBoardInputProcesseor().setTextInputMode(false);
		} finally {
			closingSession = false;
			detachIme();
		}
	}

	private void updateImeSession() {
		if (session == null || !session.usesIme() || search == null) return;
		syncEditor();
		bridge.poll(session.id());
		session.drain();
		if (session.usesIme()) {
			if (session.isFinished()) {
				String committed = session.state().text();
				endImeSession();
				submitSearch(search, committed);
				search.getOnscreenKeyboard().show(false);
				setKeyboardFocus(null);
				return;
			}
			String display = session.displayText();
			if (!search.getText().equals(display)) {
				search.setText(display);
			}
			var value = session.state();
			if (!session.isComposing() && value.anchor() != value.cursor()) {
				search.setSelection(value.anchor(), value.cursor());
			} else {
				search.setCursorPosition(session.displayCursor());
			}
		}
	}

	private void syncEditor() {
		if (session != null && session.usesIme() && !session.isComposing() && !session.isFinishing()) {
			session.updateEditor(editorState());
		}
	}

	private TextInputSession.EditorState editorState() {
		String value = search.getText();
		int cursor = textBoundary(value, search.getCursorPosition());
		return new TextInputSession.EditorState(value,
				search.getSelection().isEmpty() ? cursor : textBoundary(value, search.getSelectionStart()),
				cursor);
	}

	private static int textBoundary(String text, int offset) {
		return offset > 0 && offset < text.length()
				&& Character.isSurrogatePair(text.charAt(offset - 1), text.charAt(offset))
				? offset - 1 : offset;
	}

	private void attachIme() {
		if (imeAttached) return;
		imeAttached = true;
		WindowsGameplayIme.textInputBegin();
	}

	private void detachIme() {
		if (!imeAttached) return;
		imeAttached = false;
		WindowsGameplayIme.textInputEnd();
	}

	public void unfocus(MusicSelector selector) {
		endImeSession();
		if(search != null) {
			search.setText("");
			search.setMessageText("search song");
			search.getStyle().messageFontColor = Color.GRAY;
			search.getOnscreenKeyboard().show(false);			
		}
		setKeyboardFocus(null);
		selector.main.getInputProcessor().getKeyBoardInputProcesseor().setTextInputMode(false);
	}

	public void dispose() {
//		super.dispose();
		endImeSession();
		publishImeCaret = null;
		if(generator != null) {
			generator.dispose();
			generator = null;
		}
		if(searchfont != null) {
			searchfont.dispose();
			searchfont = null;
		}
		if(cursorTexture != null) {
			cursorTexture.dispose();
			cursorTexture = null;
		}
		if(selectionTexture != null) {
			selectionTexture.dispose();
			selectionTexture = null;
		}
	}

	public Rectangle getSearchBounds() {
		return search != null ? new Rectangle(search.getX(), search.getY(), search.getWidth(), search.getHeight()) : null;
	}
}
