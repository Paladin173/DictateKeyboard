package dev.patrickgold.florisboard.ime.editor;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class CorrectionTestEditorActivity extends Activity {
    private LinearLayout layout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, Math.round(48 * getResources().getDisplayMetrics().density), 24, 24);
        label("Dictate synthetic session", getIntent().getStringExtra("session"));
        TextView count = label("Dictate synthetic send count", "0");
        TextView sent = label("Dictate synthetic sent text", "");
        EditText field = new EditText(this);
        field.setContentDescription("Dictate synthetic message");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_SEND);
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEND) return false;
            sent.setText(field.getText().toString());
            count.setText(Integer.toString(Integer.parseInt(count.getText().toString()) + 1));
            field.getText().clear();
            return true;
        });
        layout.addView(field);
        button("Dictate clear synthetic message", view -> {
            field.getText().clear();
            sent.setText("");
            count.setText("0");
            field.requestFocus();
        });
        button("Dictate private synthetic field", view -> {
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            field.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            field.requestFocus();
        });
        button("Dictate multiline synthetic field", view -> {
            field.setSingleLine(false);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            field.setImeOptions(EditorInfo.IME_ACTION_NONE);
            field.requestFocus();
        });
        button("Dictate place synthetic cursor", view -> {
            field.setSelection(field.getText().length() / 2);
            field.requestFocus();
        });
        setContentView(layout);
    }

    private TextView label(String description, String text) {
        TextView view = new TextView(this);
        view.setContentDescription(description);
        view.setText(text);
        layout.addView(view);
        return view;
    }

    private void button(String description, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setContentDescription(description);
        button.setText(description);
        button.setOnClickListener(listener);
        layout.addView(button);
    }
}
