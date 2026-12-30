package com.shomer.authenticator;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import com.shomer.authenticator.dpad.SoftKeys;

/**
 * Modes:
 *   MODE_UNLOCK — single password field; verifies it can decrypt entries.enc.
 *   MODE_SET    — password + confirm; sets up encryption, migrates plaintext.
 *   MODE_VERIFY — single password field; used to confirm before disabling.
 */
public class PasswordActivity extends ThemedActivity {

    public static final String EXTRA_MODE = "mode";
    public static final int MODE_UNLOCK = 0;
    public static final int MODE_SET    = 1;
    public static final int MODE_VERIFY = 2;

    private int mode;
    private TextView errView;
    private final SoftKeys.BackPress leftPress = new SoftKeys.BackPress();
    private final AccountPress<View> submitPress = new AccountPress<>();

    /** PBKDF2 takes seconds on the Flip 2, so it runs here, not on the UI thread. Tests may swap it. */
    static Executor vaultWorker = Executors.newSingleThreadExecutor();
    private boolean working;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_password);

        mode = getIntent().getIntExtra(EXTRA_MODE, MODE_UNLOCK);

        TextView title = findViewById(R.id.title_text);
        EditText pw    = findViewById(R.id.edit_password);
        EditText pw2   = findViewById(R.id.edit_password_confirm);
        Button btn     = findViewById(R.id.btn_unlock);
        final TextView err = findViewById(R.id.error_text);

        if (mode == MODE_SET) {
            title.setText(R.string.set_password_title);
            pw2.setVisibility(View.VISIBLE);
            btn.setText(R.string.btn_save);
        } else {
            title.setText(R.string.password_title);
            pw2.setVisibility(View.GONE);
            btn.setText(R.string.btn_unlock);
        }

        errView = err;
        SoftKeys.label(this, mode == MODE_UNLOCK ? R.string.soft_exit : R.string.soft_back,
                0, mode == MODE_SET ? R.string.soft_save : R.string.soft_unlock);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { submit(err); }
        });
        installVisibleSubmit(err);


        // Touch keyboards send a named action without a hardware KeyEvent.
        // Keep all physical Enter/OK handling in the existing owned press path.
        if (mode == MODE_SET) {
            pw.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            pw.setOnEditorActionListener((field, action, event) -> {
                if (event != null || action != EditorInfo.IME_ACTION_NEXT) return false;
                if (isActiveEditor(field)) pw2.requestFocus();
                return true;
            });
            pw2.setImeOptions(EditorInfo.IME_ACTION_DONE);
            pw2.setOnEditorActionListener((field, action, event) -> handleEditorSubmit(field, action, event));
        } else {
            pw.setImeOptions(EditorInfo.IME_ACTION_DONE);
            pw.setOnEditorActionListener((field, action, event) -> handleEditorSubmit(field, action, event));
        }

        pw.requestFocus();
    }

    private void installVisibleSubmit(TextView err) {
        TextView action = findViewById(R.id.soft_right);
        ViewGroup.LayoutParams size = action.getLayoutParams();
        size.height = ViewGroup.LayoutParams.MATCH_PARENT;
        action.setLayoutParams(size);
        action.setGravity((action.getGravity() & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL);
        action.setOnClickListener(view -> {
            if (view.isShown() && view.hasWindowFocus() && !isFinishing()) submit(err);
        });
        action.setFocusable(false); // Touch/accessibility action only; hardware OK and the right soft key own theirs.
        action.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        action.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
    }

    private boolean handleEditorSubmit(TextView field, int action, KeyEvent event) {
        if (event != null || action != EditorInfo.IME_ACTION_DONE) return false;
        if (isActiveEditor(field)) submit(errView);
        return true;
    }

    private boolean isActiveEditor(TextView field) {
        return hasWindowFocus() && !isFinishing() && field.hasFocus() && field.isShown();
    }

    private void submit(TextView err) {
        if (working) return;
        EditText pwField  = findViewById(R.id.edit_password);
        EditText pwField2 = findViewById(R.id.edit_password_confirm);

        String p1 = pwField.getText().toString();
        if (p1.isEmpty()) {
            pwField.requestFocus();
            showErr(err, "Enter a password.");
            return;
        }

        if (mode == MODE_SET) {
            String p2 = pwField2.getText().toString();
            if (!p1.equals(p2)) {
                pwField2.requestFocus();
                showErr(err, "Passwords don't match.");
                return;
            }
        }

        final char[] password = p1.toCharArray();
        final boolean set = mode == MODE_SET;
        final Context app = getApplicationContext();
        working = true;
        err.setVisibility(View.GONE);
        ((TextView) findViewById(R.id.soft_right))
                .setText(set ? R.string.soft_saving : R.string.soft_unlocking);
        vaultWorker.execute(() -> {
            boolean ok = false;
            try {
                if (set) EntryStore.enablePassword(app, password);
                else EntryStore.unlock(app, password);
                ok = true;
            } catch (Exception e) {
                ok = false;
            } finally {
                Arrays.fill(password, '\0');
            }
            final boolean success = ok;
            runOnUiThread(() -> finishSubmit(err, set, success));
        });
    }

    private void finishSubmit(TextView err, boolean set, boolean success) {
        working = false;
        if (isFinishing() || isDestroyed()) return;
        ((TextView) findViewById(R.id.soft_right))
                .setText(set ? R.string.soft_save : R.string.soft_unlock);
        if (!success) {
            showErr(err, getString(set ? R.string.vault_enable_password_failed
                    : R.string.vault_password_or_read_failed));
            return;
        }
        if (set) Toast.makeText(this, "Password enabled.", Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void showErr(TextView err, String msg) {
        err.setVisibility(View.VISIBLE);
        err.setText(msg);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean submitKey = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_SOFT_RIGHT;
        if (!submitKey && e.getAction() == KeyEvent.ACTION_DOWN) submitPress.reset();
        if (submitKey) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) leftPress.clear();
            View target = hasWindowFocus() ? getCurrentFocus() : null;
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                submitPress.arm(target, k, e.getDeviceId(), e.getScanCode(), e.getSource(),
                        e.getDownTime(), e.isCanceled());
            } else if (e.getAction() == KeyEvent.ACTION_UP &&
                    submitPress.release(target, k, e.getDeviceId(), e.getScanCode(), e.getSource(),
                            e.getDownTime(), e.isCanceled())) {
                submit(errView);
            }
            return true;
        }
        if (leftPress.handle(e, hasWindowFocus() && !isFinishing(), this::onBackPressed)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) {
            leftPress.clear();
            submitPress.reset();
        }
    }

    @Override
    protected void onPause() {
        leftPress.clear();
        submitPress.reset();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (mode == MODE_UNLOCK) {
            // Don't let the user bypass the lock — exit the app.
            finishAffinity();
        } else {
            super.onBackPressed();
        }
    }

}
