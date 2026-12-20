package com.shomer.authenticator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.ScrollView;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;

import com.shomer.authenticator.dpad.Dpad;
import com.shomer.authenticator.dpad.SoftKeys;

public class SettingsActivity extends Activity {

    private static final int REQ_SET_PW       = 402;
    private static final int REQ_EXPORT_PLAIN = 410;
    private static final int REQ_EXPORT_ENC   = 411;
    private static final int REQ_IMPORT       = 412;
    private Switch swPassword;
    private char[] pendingExportPw;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        SoftKeys.label(this, R.string.soft_back, R.string.soft_select, 0);
        SoftKeys.exposeBackLabel(this);

        swPassword = findViewById(R.id.sw_password);
        swPassword.setChecked(EntryStore.isPasswordEnabled(this));

        ((TextView) findViewById(R.id.version_label))
            .setText("v" + App.versionName(this));

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        findViewById(R.id.row_password).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onTogglePassword(); }
        });
        findViewById(R.id.btn_export_plain).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exportPlain(); }
        });
        findViewById(R.id.btn_export_enc).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exportEncrypted(); }
        });
        findViewById(R.id.btn_import).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startImport(); }
        });
        findViewById(R.id.btn_about).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, InfoActivity.class));
            }
        });
    }

    // ── Password toggle ────────────────────────────────────────────────────
    private void onTogglePassword() {
        boolean enabled = EntryStore.isPasswordEnabled(this);
        if (!enabled) {
            // Set new password
            Intent i = new Intent(this, PasswordActivity.class);
            i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_SET);
            startActivityForResult(i, REQ_SET_PW);
        } else {
            // Ask for explicit confirmation before disabling
            SoftKeys.wire(new AlertDialog.Builder(this)
                .setTitle("Disable password?")
                .setMessage("Accounts stay encrypted on disk, but the password prompt will no longer be required. Continue?")
                .setPositiveButton("Disable", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            EntryStore.disablePassword(SettingsActivity.this);
                            swPassword.setChecked(false);
                            Toast.makeText(SettingsActivity.this,
                                "Password disabled.", Toast.LENGTH_SHORT).show();
                        } catch (Exception e) {
                            Toast.makeText(SettingsActivity.this,
                                "Failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show());
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SET_PW) {
            swPassword.setChecked(EntryStore.isPasswordEnabled(this));
            return;
        }
        if (req != REQ_EXPORT_PLAIN && req != REQ_EXPORT_ENC && req != REQ_IMPORT) return;
        App.endSubIntent();
        if (req == REQ_EXPORT_ENC) {
            char[] password = pendingExportPw;
            pendingExportPw = null;
            try {
                if (res != RESULT_OK) return;
                Uri destination = data == null ? null : data.getData();
                if (destination == null) {
                    Toast.makeText(this, R.string.backup_no_document, Toast.LENGTH_LONG).show();
                } else if (password == null) {
                    // An activity recreated while the picker was open can't recover the
                    // passphrase. Leave the provider destination untouched and retry.
                    Toast.makeText(this, R.string.backup_export_restart, Toast.LENGTH_LONG).show();
                } else {
                    doExportEncrypted(destination, password);
                }
            } finally {
                if (password != null) Arrays.fill(password, '\0');
            }
            return;
        }

        if (res != RESULT_OK) return;
        Uri uri = data == null ? null : data.getData();
        if (uri == null) {
            Toast.makeText(this, R.string.backup_no_document, Toast.LENGTH_LONG).show();
        } else if (req == REQ_EXPORT_PLAIN) {
            doExportPlain(uri);
        } else {
            doImport(uri);
        }
    }

    private boolean launchDocument(Intent intent, int request) {
        App.beginSubIntent();
        try {
            startActivityForResult(intent, request);
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            App.endSubIntent();
            Toast.makeText(this, R.string.backup_picker_unavailable, Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void clearExportPassword() {
        if (pendingExportPw != null) Arrays.fill(pendingExportPw, '\0');
        pendingExportPw = null;
    }

    @Override protected void onDestroy() {
        clearExportPassword();
        super.onDestroy();
    }

    // ── Export plain ───────────────────────────────────────────────────────
    private void exportPlain() {
        SoftKeys.wire(new AlertDialog.Builder(this)
            .setTitle("Export plaintext")
            .setMessage("This will save your seeds in unencrypted JSON. " +
                "Anyone with the file can read your codes. Continue?")
            .setPositiveButton("Continue", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.setType("application/json");
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.putExtra(Intent.EXTRA_TITLE, "totp_backup.json");
                    launchDocument(i, REQ_EXPORT_PLAIN);
                }
            })
            .setNegativeButton(R.string.btn_cancel, null)
            .show());
    }

    private void doExportPlain(Uri uri) {
        try {
            List<TotpEntry> entries = EntryStore.load(this);
            String json = JsonCodec.serialize(entries);
            PlainExportOutput.write(getContentResolver().openOutputStream(uri), json);
            Toast.makeText(this, "Exported " + entries.size() + " entries.",
                Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Export failed: " + e.getMessage(),
                Toast.LENGTH_LONG).show();
        }
    }

    // ── Export encrypted ───────────────────────────────────────────────────
    private void exportEncrypted() {
        promptPassword(R.string.backup_choose_password, false, true, new PwCallback() {
            @Override public int onPassword(char[] pw) {
                clearExportPassword();
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.setType("application/octet-stream");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.putExtra(Intent.EXTRA_TITLE, "totp_backup.totp1");
                pendingExportPw = pw.clone();
                if (!launchDocument(i, REQ_EXPORT_ENC)) clearExportPassword();
                return 0;
            }
        });
    }
    private void doExportEncrypted(Uri uri, char[] password) {
        try {
            List<TotpEntry> entries = EntryStore.load(this);
            String json = JsonCodec.serialize(entries);
            String wire = CryptoUtil.encryptWithPassword(json, password);
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new java.io.IOException("No output stream");
                os.write(wire.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            Toast.makeText(this, "Exported (encrypted).", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Export failed: " + e.getMessage(),
                Toast.LENGTH_LONG).show();
        }
    }

    // ── Import ─────────────────────────────────────────────────────────────
    private void startImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        launchDocument(i, REQ_IMPORT);
    }

    private void doImport(final Uri uri) {
        final String content;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("No input stream");
            content = EntryStore.readAll(in);
        } catch (Exception e) {
            Toast.makeText(this, R.string.backup_file_unreadable, Toast.LENGTH_LONG).show();
            return;
        }

        if (CryptoUtil.isPasswordEncrypted(content)) {
            promptEncryptedImport(content);
        } else {
            mergeImported(content);
        }
    }

    private void promptEncryptedImport(String wire) {
        promptPassword(R.string.backup_enter_password, true, false, pw -> importEncryptedBackup(wire, pw));
    }

    private int importEncryptedBackup(String wire, char[] password) {
        final String json;
        try {
            json = CryptoUtil.decryptWithPassword(wire, password);
        } catch (Exception e) {
            return R.string.backup_unlock_failed;
        }
        mergeImported(json);
        return 0;
    }

    private void mergeImported(String json) {
        final List<TotpEntry> incoming;
        try {
            // Keep compatibility with the existing backup parser and formats.
            incoming = JsonCodec.parse(json);
        } catch (Exception e) {
            Toast.makeText(this, R.string.backup_format_unreadable, Toast.LENGTH_LONG).show();
            return;
        }

        if (incoming.isEmpty()) {
            Toast.makeText(this, R.string.backup_no_accounts, Toast.LENGTH_LONG).show();
            return;
        }

        try {
            List<TotpEntry> existing = EntryStore.load(this);
            // Keep the existing duplicate policy.
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (TotpEntry e : existing) seen.add(e.name + "\u0001" + e.seed);
            int added = 0;
            for (TotpEntry e : incoming) {
                if (seen.add(e.name + "\u0001" + e.seed)) {
                    existing.add(e);
                    added++;
                }
            }
            if (added == 0) {
                Toast.makeText(this, R.string.backup_no_new_accounts, Toast.LENGTH_SHORT).show();
                return;
            }
            EntryStore.save(this, existing);
            Toast.makeText(this, getResources().getQuantityString(R.plurals.backup_imported, added, added),
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.backup_vault_write_failed, Toast.LENGTH_LONG).show();
        }
    }

    // ── Password prompt ────────────────────────────────────────────────────
    /** Returns an inline error resource to retry, or zero when the attempt is finished. */
    private interface PwCallback { int onPassword(char[] pw); }

    private void promptPassword(int title, boolean retryOnError, boolean confirm,
                                final PwCallback cb) {
        final EditText e = new EditText(this);
        e.setHint(R.string.backup_password_hint);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        int pad = (int)(16 * getResources().getDisplayMetrics().density);
        e.setPadding(pad, pad, pad, pad);

        final EditText confirmation = confirm ? new EditText(this) : null;
        final View fields;
        if (confirmation != null) {
            confirmation.setHint(R.string.hint_password_confirm);
            confirmation.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            confirmation.setImeOptions(EditorInfo.IME_ACTION_DONE);
            confirmation.setPadding(pad, pad, pad, pad);
            e.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            LinearLayout pair = new LinearLayout(this);
            pair.setOrientation(LinearLayout.VERTICAL);
            pair.addView(e);
            pair.addView(confirmation);
            ScrollView scroll = new ScrollView(this);
            scroll.addView(pair);
            fields = scroll;
        } else {
            fields = e;
        }

        AlertDialog dialog = SoftKeys.wire(new AlertDialog.Builder(this)
            .setTitle(title)
            .setView(fields)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(R.string.btn_cancel, null)
            .show());
        e.requestFocus();
        dialog.setOnDismissListener(ignored -> {
            e.getText().clear();
            if (confirmation != null) confirmation.getText().clear();
        });
        View accept = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        accept.setOnClickListener(v -> {
            if (e.length() == 0) {
                e.requestFocus();
                e.setError(getString(R.string.backup_password_required));
                return;
            }
            if (confirmation != null && !android.text.TextUtils.equals(e.getText(), confirmation.getText())) {
                confirmation.requestFocus();
                confirmation.setError("Passwords don't match.");
                return;
            }
            char[] password = new char[e.length()];
            e.getText().getChars(0, password.length, password, 0);
            e.getText().clear();
            if (!retryOnError) dialog.dismiss();
            int error;
            try {
                error = cb.onPassword(password);
            } finally {
                Arrays.fill(password, '\0');
            }
            if (retryOnError) {
                if (error == 0) {
                    dialog.dismiss();
                } else if (dialog.isShowing()) {
                    e.requestFocus();
                    e.setError(getString(error));
                }
            }
        });
        e.setOnEditorActionListener((field, action, event) -> {
            if (event != null || !dialog.isShowing() || !e.hasFocus() || !e.hasWindowFocus()) return false;
            if (confirmation != null && action == EditorInfo.IME_ACTION_NEXT) {
                confirmation.requestFocus();
                return true;
            }
            if (confirmation == null && action == EditorInfo.IME_ACTION_DONE) {
                accept.performClick();
                return true;
            }
            return false;
        });
        if (confirmation != null) {
            confirmation.setOnEditorActionListener((field, action, event) -> {
                if (event != null || action != EditorInfo.IME_ACTION_DONE) return false;
                if (dialog.isShowing() && confirmation.hasFocus() && confirmation.hasWindowFocus()) {
                    accept.performClick();
                }
                return true;
            });
        }
    }

    private final SoftKeys.BackPress backPress = new SoftKeys.BackPress();

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) backPress.clear();
    }

    // Up/Down step the page: next item if it is close, else a fixed scroll.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (backPress.handle(event, hasWindowFocus() && !isFinishing(), this::finish)) return true;
        if (Dpad.stepScroll((ScrollView) findViewById(R.id.page_scroll), event)) return true;
        return super.dispatchKeyEvent(event);
    }
}
