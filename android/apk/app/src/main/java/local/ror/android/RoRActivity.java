package local.ror.android;

import android.app.NativeActivity;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

/**
 * Rigs of Rods' NativeActivity (libRoR.so, android/app-glue) plus soft-keyboard support.
 *
 * NativeActivity's own view is not a text editor, so input methods either do not open for it or have
 * nowhere to send text. This activity adds an invisible 1x1 editor view: RoR's thread calls
 * {@link #setTextInputActive} when its UI wants text (ImGui's WantTextInput), the view takes focus and
 * opens the keyboard, and committed text goes to native code ({@link #nativeOnText}), which RoR
 * receives as typed characters. Backspace/Enter key events still reach the native input queue.
 */
public class RoRActivity extends NativeActivity {

    // Registered by libRoR.so (RegisterNatives in android_main), not looked up by name.
    static native void nativeOnText(String text);
    static native void nativeOnDeleteBackward(int count);

    private TextInputView mTextView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mTextView = new TextInputView(this);
        addContentView(mTextView, new ViewGroup.LayoutParams(1, 1));
    }

    /** Called from RoR's native thread; does the work on the UI thread. */
    public void setTextInputActive(final boolean active) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm == null || mTextView == null) return;
                if (active) {
                    mTextView.resetComposing();
                    mTextView.setEditing(true);
                    mTextView.requestFocus();
                    imm.restartInput(mTextView);
                    imm.showSoftInput(mTextView, 0);
                } else {
                    imm.hideSoftInputFromWindow(mTextView.getWindowToken(), 0);
                    mTextView.clearFocus();
                    mTextView.setEditing(false);
                }
            }
        });
    }

    /** Invisible editor view that forwards input-method text to native code. */
    static final class TextInputView extends View {
        private int mComposingLength = 0;   // characters of uncommitted (composing) text already sent
        private boolean mEditing = false;   // only while RoR wants text; otherwise not a focus/IME target

        TextInputView(Context context) {
            super(context);
            // Not focusable until RoR asks for text: a focusable editor view gets the window's initial
            // focus and Android opens the keyboard for it at startup (covering the game's controls).
            setEditing(false);
        }

        void setEditing(boolean editing) {
            mEditing = editing;
            setFocusable(editing);
            setFocusableInTouchMode(editing);
        }

        void resetComposing() { mComposingLength = 0; }

        @Override
        public boolean onCheckIsTextEditor() { return mEditing; }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
            // Plain single-line text; ask for no suggestions/extract UI so keyboards commit as you type.
            outAttrs.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
            outAttrs.imeOptions = EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    | EditorInfo.IME_FLAG_NO_FULLSCREEN;
            return new BaseInputConnection(this, false) {
                // Composing text is sent as it changes (backspace over the previous version, then
                // the new one), because RoR's text fields have no notion of a composing region.
                private void replaceComposing(CharSequence text) {
                    if (mComposingLength > 0) nativeOnDeleteBackward(mComposingLength);
                    mComposingLength = 0;
                    if (text != null && text.length() > 0) nativeOnText(text.toString());
                }

                @Override
                public boolean commitText(CharSequence text, int newCursorPosition) {
                    replaceComposing(text);
                    return true;
                }

                @Override
                public boolean setComposingText(CharSequence text, int newCursorPosition) {
                    replaceComposing(text);
                    mComposingLength = text == null ? 0 : text.length();
                    return true;
                }

                @Override
                public boolean finishComposingText() {
                    mComposingLength = 0;
                    return true;
                }

                @Override
                public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                    if (beforeLength > 0) nativeOnDeleteBackward(beforeLength);
                    return true;
                }
            };
        }
    }
}
