package com.shomer.authenticator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.Toast;

import com.shomer.authenticator.dpad.Dpad;
import com.shomer.authenticator.dpad.RowHighlight;
import com.shomer.authenticator.dpad.SoftKeys;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_UNLOCK   = 100;

    private ListView listView;
    private View emptyState;

    private final List<TotpEntry> entries = new ArrayList<>();
    private EntryAdapter adapter;
    private final RowHighlight highlight = new RowHighlight();
    private final AccountPress<TotpEntry> accountPress = new AccountPress<>();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (adapter != null) adapter.notifyDataSetChanged();
            ui.postDelayed(this, 1000);
        }
    };
    private boolean unlockPending = false;
    private String pendingImport;
    private AlertDialog importDialog;
    private AlertDialog accountDialog;
    private boolean vaultReadable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        listView   = findViewById(R.id.totp_list);
        emptyState = findViewById(R.id.empty_state);

        adapter = new EntryAdapter(this, entries, highlight);
        listView.setAdapter(adapter);
        highlight.attach(listView);
        // OK opens the code on release; holding OK copies it straight away.
        listView.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent event) {
                return handleAccountKey(event);
            }
        });

        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos >= 0 && pos < entries.size()) showCodeDialog(entries.get(pos));
            }
        });

        // Unlock check happens in onResume so it covers both cold start and
        // returning from background.

        // Hold otpauth input in memory only until the vault is unlocked.
        queueViewIntent(getIntent());
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && !Dpad.isOk(event.getKeyCode())) {
            accountPress.reset();
        }
        if (SoftKeys.handle(event,
                new Runnable() { @Override public void run() { openAdd(); } },
                new Runnable() { @Override public void run() { showOptions(); } })) return true;
        if (Dpad.stepList(listView, event)) return true;
        return super.dispatchKeyEvent(event);
    }

    private boolean handleAccountKey(KeyEvent event) {
        if (!Dpad.isOk(event.getKeyCode())) return false;
        TotpEntry target = listView.hasFocus() && hasWindowFocus() ? selectedEntry() : null;
        int key = event.getKeyCode();
        int device = event.getDeviceId();
        int scan = event.getScanCode();
        int source = event.getSource();
        long down = event.getDownTime();
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                accountPress.arm(target, key, device, scan, source, down, event.isCanceled());
            } else if (accountPress.hold(target, key, device, scan, source, down, event.isCanceled())) {
                copyCode(target);
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP &&
                accountPress.release(target, key, device, scan, source, down, event.isCanceled())) {
            showCodeDialog(target);
        }
        return true;
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) accountPress.reset();
    }

    void openAdd() {
        if (!vaultReadable) return;
        startActivity(new Intent(this, AddActivity.class));
    }

    /** Right soft key: everything that used to be an on-screen button. */
    void showOptions() {
        final TotpEntry current = selectedEntry();
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        if (current != null) {
            labels.add(getString(R.string.opt_copy_code));
            actions.add(new Runnable() { @Override public void run() { copyCode(current); } });
        }
        if (vaultReadable && !entries.isEmpty()) {
            labels.add(getString(R.string.btn_remove));
            actions.add(new Runnable() { @Override public void run() { showRemoveDialog(); } });
        }
        labels.add(getString(R.string.btn_settings));
        actions.add(new Runnable() { @Override public void run() {
            startActivity(new Intent(MainActivity.this, SettingsActivity.class)); } });
        labels.add(getString(R.string.btn_about));
        actions.add(new Runnable() { @Override public void run() {
            startActivity(new Intent(MainActivity.this, InfoActivity.class)); } });
        AlertDialog d = new AlertDialog.Builder(this)
            .setTitle(R.string.options_title)
            .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface di, int which) {
                    actions.get(which).run();
                }
            })
            .setNegativeButton(R.string.soft_back, null)
            .show();
        trackAccountDialog(d);
    }

    private void updateSoftBar() {
        SoftKeys.label(this, vaultReadable ? R.string.soft_add : 0,
            entries.isEmpty() ? 0 : R.string.soft_open,
            R.string.soft_options);
    }

    private TotpEntry selectedEntry() {
        if (!vaultReadable || !listView.isShown()) return null;
        int pos = listView.getSelectedItemPosition();
        if (pos < 0 || pos >= entries.size()) return null;
        // An off-screen selection (or an unselected list) is not a card the user can see.
        View row = listView.getChildAt(pos - listView.getFirstVisiblePosition());
        return row != null && row.isShown() ? entries.get(pos) : null;
    }

    private boolean isCurrentCard(TotpEntry entry) {
        return entry != null && vaultReadable && entries.contains(entry) && !isFinishing() &&
                (!EntryStore.isPasswordEnabled(this) || EntryStore.hasActivePassword());
    }

    private void trackAccountDialog(AlertDialog dialog) {
        accountDialog = SoftKeys.wire(dialog);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface closed) {
                if (accountDialog == closed) accountDialog = null;
            }
        });
    }

    private void copyCode(TotpEntry e) {
        if (!isCurrentCard(e)) return;
        String c = TotpGenerator.code(e.seed);
        android.content.ClipboardManager cm =
            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("totp", c));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        queueViewIntent(intent);
    }

    private void queueViewIntent(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data != null && Intent.ACTION_VIEW.equals(intent.getAction())
                && "otpauth".equalsIgnoreCase(data.getScheme())) {
            pendingImport = data.toString();
            // Don't retain the URI (which contains the seed) in this activity's
            // intent or accidentally reprocess it on recreation.
            intent.setData(null);
        }
    }

    private void confirmPendingImport() {
        if (!vaultReadable || pendingImport == null || importDialog != null) return;
        final TotpEntry entry = OtpAuthUri.parse(pendingImport);
        pendingImport = null;
        if (entry == null) {
            Toast.makeText(this, "Invalid or unsupported authenticator link.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        importDialog = OtpImportDialog.show(this, entry, new Runnable() {
            @Override public void run() {
                try {
                    List<TotpEntry> updated = EntryStore.load(MainActivity.this);
                    updated.add(entry);
                    EntryStore.save(MainActivity.this, updated);
                    reload();
                    Toast.makeText(MainActivity.this, "Account added.", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Could not save the account.",
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        importDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dialog) {
                if (importDialog == dialog) importDialog = null;
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (EntryStore.isPasswordEnabled(this) && !EntryStore.hasActivePassword()) {
            vaultReadable = false;
            accountPress.reset();
            // Do not leave account names, codes or their actions behind the unlock screen.
            entries.clear();
            adapter.notifyDataSetChanged();
            listView.setVisibility(View.GONE);
            emptyState.setVisibility(View.GONE);
            updateSoftBar();
            if (!unlockPending) {
                unlockPending = true;
                Intent i = new Intent(this, PasswordActivity.class);
                i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_UNLOCK);
                startActivityForResult(i, REQ_UNLOCK);
            }
            return;
        }
        reload();
        confirmPendingImport();
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
        accountPress.reset();
        if (accountDialog != null) accountDialog.dismiss();
        if (importDialog != null) importDialog.dismiss();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_UNLOCK) {
            unlockPending = false;
            if (res != RESULT_OK) {
                finish();
                return;
            }
        }
    }

    private void reload() {
        accountPress.reset();
        entries.clear();
        try {
            entries.addAll(EntryStore.load(this));
            vaultReadable = true;
        } catch (Exception e) {
            vaultReadable = false;
            Toast.makeText(this, "Could not open the vault. Accounts were not changed.",
                    Toast.LENGTH_LONG).show();
        }
        adapter.notifyDataSetChanged();
        boolean empty = entries.isEmpty();
        listView.setVisibility(empty ? View.GONE : View.VISIBLE);
        emptyState.setVisibility(empty && vaultReadable ? View.VISIBLE : View.GONE);
        updateSoftBar();
        if (!empty) {
            if (!listView.hasFocus()) listView.requestFocus();
            if (listView.getSelectedItemPosition() < 0) {
                listView.setSelection(Math.max(0, Math.min(listView.getFirstVisiblePosition(), entries.size() - 1)));
            }
        }
    }

    private void showCodeDialog(final TotpEntry e) {
        if (!isCurrentCard(e)) return;
        String code = TotpGenerator.code(e.seed);
        if (code.length() == 6) code = code.substring(0, 3) + " " + code.substring(3);
        AlertDialog d = new AlertDialog.Builder(this)
            .setTitle(e.name)
            .setMessage("Code: " + code +
                "\nExpires in: " + TotpGenerator.secondsRemaining() + "s")
            .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    copyCode(e);
                }
            })
            .setNegativeButton("Close", null)
            .show();
        trackAccountDialog(d);
    }

    private void showRemoveDialog() {
        if (!vaultReadable || entries.isEmpty()) return;
        final List<TotpEntry> shown = new ArrayList<>(entries.size());
        for (TotpEntry entry : entries) shown.add(new TotpEntry(entry.name, entry.seed));
        final String[] names = new String[shown.size()];
        for (int i = 0; i < shown.size(); i++) names[i] = shown.get(i).name;
        final boolean[] checked = new boolean[shown.size()];

        AlertDialog d = new AlertDialog.Builder(this)
            .setTitle(R.string.btn_remove)
            .setMultiChoiceItems(names, checked,
                new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean b) {
                        checked[which] = b;
                    }
                })
            .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        if (!EntryStore.removeIfUnchanged(MainActivity.this, shown, checked)) {
                            Toast.makeText(MainActivity.this, R.string.vault_changed_before_remove,
                                    Toast.LENGTH_LONG).show();
                        }
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this, R.string.vault_save_failed, Toast.LENGTH_LONG).show();
                    }
                    reload();
                }
            })
            .setNegativeButton(R.string.btn_cancel, null)
            .show();
        trackAccountDialog(d);
    }
}
