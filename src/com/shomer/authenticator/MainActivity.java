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
import com.shomer.authenticator.dpad.OkHold;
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
    private final OkHold okHold = new OkHold();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (adapter != null) adapter.notifyDataSetChanged();
            ui.postDelayed(this, 1000);
        }
    };
    private boolean unlockPending = false;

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
                return okHold.onKey(event,
                    new Runnable() { @Override public void run() {
                        TotpEntry e = selectedEntry();
                        if (e != null) showCodeDialog(e);
                    } },
                    new Runnable() { @Override public void run() {
                        TotpEntry e = selectedEntry();
                        if (e != null) copyCode(e);
                    } });
            }
        });

        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                showCodeDialog(entries.get(pos));
            }
        });

        // Unlock check happens in onResume so it covers both cold start and
        // returning from background.

        // Handle otpauth:// intents from QR scanners
        handleViewIntent(getIntent());
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (SoftKeys.handle(event,
                new Runnable() { @Override public void run() { openAdd(); } },
                new Runnable() { @Override public void run() { showOptions(); } })) return true;
        if (Dpad.stepList(listView, event)) return true;
        return super.dispatchKeyEvent(event);
    }

    void openAdd() {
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
        if (!entries.isEmpty()) {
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
        SoftKeys.wire(d);
    }

    private void updateSoftBar() {
        SoftKeys.label(this, R.string.soft_add, entries.isEmpty() ? 0 : R.string.soft_open,
            R.string.soft_options);
    }

    private TotpEntry selectedEntry() {
        int pos = listView.getSelectedItemPosition();
        // No highlighted row yet (just opened, or touch mode): the list is the only stop,
        // so take the top visible row rather than hiding Copy code.
        if (pos < 0 && !entries.isEmpty()) pos = Math.max(0, listView.getFirstVisiblePosition());
        return pos >= 0 && pos < entries.size() ? entries.get(pos) : null;
    }

    private void copyCode(TotpEntry e) {
        String c = TotpGenerator.code(e.seed);
        android.content.ClipboardManager cm =
            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("totp", c));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleViewIntent(intent);
    }

    private void handleViewIntent(Intent intent) {
        if (intent == null) return;
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            Uri data = intent.getData();
            if ("otpauth".equalsIgnoreCase(data.getScheme())) {
                TotpEntry e = OtpAuthUri.parse(data.toString());
                if (e != null) {
                    entries.add(e);
                    saveAndRefresh();
                    Toast.makeText(this, "Added: " + e.name, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Could not parse otpauth URI",
                        Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (EntryStore.isPasswordEnabled(this) && !EntryStore.hasActivePassword()) {
            if (!unlockPending) {
                unlockPending = true;
                Intent i = new Intent(this, PasswordActivity.class);
                i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_UNLOCK);
                startActivityForResult(i, REQ_UNLOCK);
            }
            return;
        }
        reload();
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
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
            reload();
        }
    }

    private void reload() {
        List<TotpEntry> loaded = EntryStore.load(this);
        entries.clear();
        entries.addAll(loaded);
        adapter.notifyDataSetChanged();
        boolean empty = entries.isEmpty();
        listView.setVisibility(empty ? View.GONE : View.VISIBLE);
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        updateSoftBar();
        if (!empty && !listView.hasFocus()) listView.requestFocus();
    }

    private void saveAndRefresh() {
        try {
            EntryStore.save(this, entries);
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(),
                Toast.LENGTH_LONG).show();
        }
        reload();
    }

    private void showCodeDialog(final TotpEntry e) {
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
        SoftKeys.wire(d);
    }

    private void showRemoveDialog() {
        if (entries.isEmpty()) return;
        final String[] names = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) names[i] = entries.get(i).name;
        final boolean[] checked = new boolean[entries.size()];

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
                    List<TotpEntry> kept = new ArrayList<>();
                    for (int i = 0; i < entries.size(); i++) {
                        if (!checked[i]) kept.add(entries.get(i));
                    }
                    entries.clear();
                    entries.addAll(kept);
                    saveAndRefresh();
                }
            })
            .setNegativeButton(R.string.btn_cancel, null)
            .show();
        SoftKeys.wire(d);
    }
}
