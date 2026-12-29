package bms.player.beatoraja.skin;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.input.text.ImeBridge;
import bms.player.beatoraja.input.text.TextInputDiagnostics;
import bms.player.beatoraja.input.text.TextInputSession;
import bms.player.beatoraja.input.text.ime.ImeBridgeFactory;
import bms.player.beatoraja.input.text.ime.WindowsGameplayIme;
import bms.player.beatoraja.skin.property.StringWriter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.ui.TextField.TextFieldListener;
import com.badlogic.gdx.scenes.scene2d.utils.FocusListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.viewport.StretchViewport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

/**
 * 編集可能な {@link SkinText} 向けのインラインテキスト入力およびネイティブ IME セッション管理クラス。
 */
class SkinTextInput {
	private static final Logger logger = LoggerFactory.getLogger(SkinTextInput.class);

	private MainState state;
	private SkinText target;
	private StringWriter writer;
	private TextField textField;
	private TextField.TextFieldStyle style;
	private FreeTypeFontGenerator generator;
	private BitmapFont font;
	private int fontSize;
	private Texture cursorTexture;
	private Texture selectionTexture;
	private boolean committing;
	private boolean commitRequested;
	private ImeBridge bridge;
	private TextInputSession session;
	private Runnable pendingFocus;
	private Runnable publishImeCaret;
	/** このフィールドがゲームウィンドウの IME コンテキストを保持しているか（Windows は通常時切り離す） */
	private boolean imeAttached;

	SkinTextInput(boolean configured) {
		this(ImeBridgeFactory.create(configured));
	}

	SkinTextInput(ImeBridge bridge) {
		this.bridge = Objects.requireNonNull(bridge);
	}

	boolean focus(MainState state, SkinText target) {
		if (target.getWriter() == null || committing) {
			return false;
		}
		if (this.target == target && this.state == state && textField != null && textField.isVisible()
				&& state.getStage() != null && state.getStage().getKeyboardFocus() == textField) {
			updateBounds(target);
			return true;
		}
		if (this.target != null) {
			pendingFocus = () -> focus(state, target);
			commit();
			return true;
		}
		StringWriter bound = target.getWriter();
		this.state = state;
		this.target = target;
		this.writer = bound;
		commitRequested = false;

		Stage stage = ensureStage(state);
		ensureTextField(state, stage, target);
		updateBounds(target);
		style.fontColor = target.color;
		textField.setAlignment(SkinText.ALIGN[Math.max(0, Math.min(SkinText.ALIGN.length - 1, target.getAlign()))]);
		String initialText = target.getCurrentText();
		textField.setText(initialText != null ? initialText : "");
		textField.setVisible(true);
		stage.setKeyboardFocus(textField);
		textField.setCursorPosition(textField.getText().length());

		// ネイティブ IME アタッチおよび GLFW フォールバック変換のために IME コンテキストを先に有効化する
		attachIme();
		try {
			session = new TextInputSession(bridge, editorState());
		} catch (RuntimeException | Error e) {
			if (ImeBridgeFactory.isNativeBridge(bridge)) {
				logger.warn("Native IME attachment failed; using GLFW text input", e);
				bridge = ImeBridge.NONE;
				session = new TextInputSession(bridge, editorState());
			} else {
				this.target = null;
				this.writer = null;
				textField.setVisible(false);
				stage.setKeyboardFocus(null);
				detachIme();
				throw e;
			}
		}
		textField.getOnscreenKeyboard().show(true);
		state.main.getInputProcessor().getKeyBoardInputProcesseor().setTextInputMode(true, session.usesIme());
		TextInputDiagnostics.editor("editor-focus", session, textField.getText(), null);
		if (session.usesIme() && publishImeCaret != null) {
			publishImeCaret.run();
		}
		return true;
	}

	void commit() {
		if (target == null || textField == null || committing) return;
		TextInputDiagnostics.editor("editor-finish-request", session, textField.getText(), null);
		if (session != null) {
			try {
				syncEditor();
				session.requestFinish();
				session.drain();
				if (!session.isFinished()) return;
			} catch (RuntimeException | Error e) {
				pendingFocus = null;
				try {
					completeCommit();
				} catch (RuntimeException | Error cleanup) {
					e.addSuppressed(cleanup);
				}
				throw e;
			}
		}
		completeCommit();
	}

	private void completeCommit() {
		if (target == null || textField == null || committing) {
			return;
		}
		committing = true;
		commitRequested = false;
		SkinText current = target;
		MainState owner = state;
		TextField field = textField;
		Runnable next = pendingFocus;
		pendingFocus = null;
		String value = session != null && session.usesIme() ? session.state().text() : field.getText();
		TextInputDiagnostics.editor("writer-submit", session, field.getText(), value);
		try {
			writer.set(owner, value);
			TextInputDiagnostics.editor("writer-returned", session, field.getText(), value);
			current.setText(value);
		} catch (RuntimeException | Error failure) {
			TextInputDiagnostics.failure("writer-failure", session != null ? session.id() : 0, failure);
			throw failure;
		} finally {
			target = null;
			writer = null;
			try {
				try {
					if (session != null) session.close();
				} finally {
					session = null;
					field.setVisible(false);
					field.getOnscreenKeyboard().show(false);
					Stage stage = owner != null ? owner.getStage() : null;
					if (stage != null && stage.getKeyboardFocus() == field) {
						stage.setKeyboardFocus(null);
					}
				}
			} finally {
				try {
					if (owner != null) {
						owner.main.getInputProcessor().getKeyBoardInputProcesseor().setTextInputMode(false);
					}
				} finally {
					committing = false;
					detachIme();
				}
			}
		}
		if (next != null) {
			next.run();
		}
	}

	boolean isFinishing() {
		return session != null && session.isFinishing() && !session.isFinished();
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

	private TextInputSession.EditorState editorState() {
		String value = textField.getText();
		int cursor = textBoundary(value, textField.getCursorPosition());
		return new TextInputSession.EditorState(value,
				textField.getSelection().isEmpty() ? cursor : textBoundary(value, textField.getSelectionStart()),
				cursor);
	}

	private static int textBoundary(String text, int offset) {
		return offset > 0 && offset < text.length()
				&& Character.isSurrogatePair(text.charAt(offset - 1), text.charAt(offset))
				? offset - 1 : offset;
	}

	private void syncEditor() {
		if (session != null && session.usesIme() && !session.isComposing() && !session.isFinishing()) {
			session.updateEditor(editorState());
		}
	}

	private void updateSession() {
		if (session == null || !session.usesIme() || target == null) return;
		syncEditor();
		bridge.poll(session.id());
		session.drain();
		if (session.usesIme()) {
			if (session.isFinished()) {
				completeCommit();
				return;
			}
			String display = session.displayText();
			if (!textField.getText().equals(display)) {
				TextInputDiagnostics.editor("editor-before-display-update", session, textField.getText(), null);
				textField.setText(display);
				TextInputDiagnostics.editor("editor-display-update", session, textField.getText(), null);
			}
			var value = session.state();
			if (!session.isComposing() && value.anchor() != value.cursor()) {
				textField.setSelection(value.anchor(), value.cursor());
			} else {
				textField.setCursorPosition(session.displayCursor());
			}
		}
	}

	void commitIfOutside(int x, int y) {
		if (target != null && !getBounds(target).contains(x, y)) {
			commit();
		}
	}

	boolean isFocused(SkinText text) {
		return target == text;
	}

	boolean isActive() {
		return target != null;
	}

	void dispose() {
		pendingFocus = null;
		try {
			// 画面破棄時はネイティブ終了応答を待たずに確定済みテキストのみ反映して即座に解放する
			if (session != null && session.usesIme()) {
				try {
					session.drain();
				} finally {
					completeCommit();
				}
			} else {
				commit();
			}
		} finally {
			disposeResources();
		}
	}

	private void disposeResources() {
		if (textField != null) {
			textField.remove();
			textField = null;
			publishImeCaret = null;
		}
		if (font != null) {
			font.dispose();
			font = null;
		}
		if (generator != null) {
			generator.dispose();
			generator = null;
		}
		if (cursorTexture != null) {
			cursorTexture.dispose();
			cursorTexture = null;
		}
		if (selectionTexture != null) {
			selectionTexture.dispose();
			selectionTexture = null;
		}
	}

	private Stage ensureStage(MainState state) {
		Stage stage = state.getStage();
		if (stage == null) {
			var resolution = state.main.getConfig().getResolution();
			stage = new Stage(new StretchViewport(resolution.width, resolution.height));
			state.setStage(stage);
		}
		stage.getViewport().update(Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), true);
		Gdx.input.setInputProcessor(new InputMultiplexer(
				state.main.getInputProcessor().getSkinMouseInput(),
				stage,
				state.main.getInputProcessor().getKeyBoardInputProcesseor()));
		return stage;
	}

	private void ensureTextField(MainState state, Stage stage, SkinText target) {
		final int size = Math.max(1, Math.round(target.region.height));
		if (generator == null) {
			generator = new FreeTypeFontGenerator(Gdx.files.internal(state.main.getConfig().getSystemfontpath()));
		}
		if (font == null || fontSize != size) {
			FreeTypeFontGenerator.FreeTypeFontParameter parameter = new FreeTypeFontGenerator.FreeTypeFontParameter();
			parameter.size = size;
			parameter.incremental = true;
			BitmapFont replacement = generator.generateFont(parameter);
			if (font != null) font.dispose();
			font = replacement;
			fontSize = size;
		}
		if (style == null) {
			style = new TextField.TextFieldStyle();
			style.cursor = new TextureRegionDrawable(new TextureRegion(createTexture(2, 8, Color.WHITE, true)));
			style.selection = new TextureRegionDrawable(new TextureRegion(
					createTexture(2, 8, new Color(1, 1, 1, 0.35f), false)));
		}
		style.font = font;
		if (textField == null) {
			textField = new TextField("", style) {
				private final Vector2 caretBottom = new Vector2();
				private final Vector2 caretTop = new Vector2();
				private float caretX, caretY;
				{ publishImeCaret = this::publishCaret; }

				private void publishCaret() {
					if (session == null || !session.usesIme() || getStage() == null) return;
					calculateOffsets();
					BitmapFont f = getStyle().font;
					var background = getBackgroundDrawable();
					caretX = textOffset + glyphPositions.get(cursor) - glyphPositions.get(visibleTextStart)
							+ fontOffset + f.getData().cursorX + (background != null ? background.getLeftWidth() : 0);
					caretY = getTextY(f, background) - textHeight - f.getDescent();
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
					updateSession();
					// Enter の後に届く文字も含め、入力バッチ全体を反映してから確定する
					if (commitRequested) commit();
				}

				@Override
				protected InputListener createInputListener() {
					return new TextFieldClickListener() {
						@Override
						public boolean keyDown(InputEvent event, int keycode) {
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
			textField.setOnlyFontChars(false);
			textField.setClipboard(new SkinTextClipboard(() -> Gdx.app.getClipboard()));
			textField.setFocusTraversal(false);
			textField.setTextFieldListener(new TextFieldListener() {
				@Override
				public void keyTyped(TextField textField, char key) {
					if (key == '\n' || key == '\r') {
						TextInputDiagnostics.editor("editor-enter", session, textField.getText(), null);
						commitRequested = true;
					}
				}
			});
			textField.addListener(new FocusListener() {
				@Override
				public void keyboardFocusChanged(FocusEvent event, Actor actor, boolean focused) {
					if (!focused) {
						TextInputDiagnostics.editor("editor-focus-lost", session, textField.getText(), null);
						commit();
					}
				}
			});
			stage.addActor(textField);
		} else if (textField.getStage() != stage) {
			textField.remove();
			stage.addActor(textField);
		}
		textField.setStyle(style);
	}

	private Texture createTexture(int width, int height, Color color, boolean cursor) {
		Pixmap pixmap = new Pixmap(width, height, Pixmap.Format.RGBA8888);
		pixmap.setColor(color);
		pixmap.fill();
		Texture texture;
		try {
			texture = new Texture(pixmap);
		} finally {
			pixmap.dispose();
		}
		if (cursor) {
			cursorTexture = texture;
		} else {
			selectionTexture = texture;
		}
		return texture;
	}

	private void updateBounds(SkinText text) {
		Rectangle bounds = getBounds(text);
		textField.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
	}

	private Rectangle getBounds(SkinText text) {
		return text.getInputBounds();
	}
}
