package com.shomer.authenticator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.shomer.authenticator.dpad.Dpad;
import com.shomer.authenticator.dpad.RowHighlight;
import com.shomer.authenticator.dpad.SoftKeys;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends ThemedActivity {

    private static final int REQ_UNLOCK   = 100;
    private static final String STATE_UNLOCK_PENDING = "unlock_pending";
    private static final String STATE_UNLOCK_OFFERED = "unlock_offered";

    private ListView listView;
    private View emptyState;
    private View recoveryState;
    private TextView recoveryTitle, recoveryMessage, recoveryAction;

    private final List<TotpEntry> entries = new ArrayList<>();
    private EntryAdapter adapter;
    private final RowHighlight highlight = new RowHighlight();
    private final SoftKeys.BackPress leftPress = new SoftKeys.BackPress();
    private final AccountPress<TotpEntry> accountPress = new AccountPress<>();
    private final AccountPress<VaultPresentation.State> optionsPress = new AccountPress<>();
    private final AccountPress<VaultPresentation.State> addPress = new AccountPress<>();
    private final AccountPress<VaultPresentation.State> recoveryPress = new AccountPress<>();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed || vaultState != VaultPresentation.State.ACCOUNTS) return;
            // Keep the scheduling boundary on the same display clock as the open dialog.
            long startedAt = codeDialogTimeMillis();
            adapter.refreshVisible(listView, startedAt);
            refreshCodeDialog();
            ui.postDelayed(this, DisplayRefreshDelay.afterRender(startedAt, codeDialogTimeMillis()));
        }
    };
    private boolean unlockPending;
    private boolean automaticUnlockOffered;
    private boolean resumed;
    private String pendingImport;
    private AlertDialog importDialog;
    private AlertDialog accountDialog;
    private TotpEntry codeDialogEntry;
    private VaultPresentation.State vaultState = VaultPresentation.State.CHECKING;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        listView   = findViewById(R.id.totp_list);
        emptyState = findViewById(R.id.empty_state);
        recoveryState = findViewById(R.id.vault_recovery);
        recoveryTitle = findViewById(R.id.vault_recovery_title);
        recoveryMessage = findViewById(R.id.vault_recovery_message);
        recoveryAction = findViewById(R.id.vault_recovery_action);
        recoveryAction.setOnClickListener(v -> recoverVault());
        installSoftAction(R.id.soft_left, this::performLeftAction);
        installSoftAction(R.id.soft_right, this::openAdd);
        findViewById(R.id.soft_left).setNextFocusRightId(R.id.soft_right);
        findViewById(R.id.soft_right).setNextFocusLeftId(R.id.soft_left);
        if (savedInstanceState != null) {
            unlockPending = savedInstanceState.getBoolean(STATE_UNLOCK_PENDING);
            automaticUnlockOffered = savedInstanceState.getBoolean(STATE_UNLOCK_OFFERED);
        }

        adapter = new EntryAdapter(this, entries, highlight);
        listView.setAdapter(adapter);
        highlight.attach(listView);
        // Physical OK is owned by the Activity while the native list has focus.
        // Do not rely on ListView's own touch-mode/key dispatch to deliver it.

        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                TotpEntry shown = visibleEntryAt(v, pos);
                if (shown != null) showCodeDialog(shown);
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
            recoveryPress.reset();
        }
        // Options is on the left soft key and Menu, Add on the right one.
        boolean optionsKey = SoftKeys.isLeft(event.getKeyCode()) || event.getKeyCode() == KeyEvent.KEYCODE_MENU;
        boolean addKey = event.getKeyCode() == KeyEvent.KEYCODE_SOFT_RIGHT;
        if (event.getAction() == KeyEvent.ACTION_DOWN && !optionsKey) optionsPress.reset();
        if (event.getAction() == KeyEvent.ACTION_DOWN && !addKey) addPress.reset();
        if (event.getAction() == KeyEvent.ACTION_DOWN && !SoftKeys.isLeft(event.getKeyCode())) {
            leftPress.clear();
        }
        if ((optionsKey || addKey) && !vaultState.recovery()) {
            AccountPress<VaultPresentation.State> press = optionsKey ? optionsPress : addPress;
            VaultPresentation.State target = hasWindowFocus() && vaultState.readable() ? vaultState : null;
            int key = event.getKeyCode(), device = event.getDeviceId();
            int scan = event.getScanCode(), source = event.getSource();
            long down = event.getDownTime();
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                press.arm(target, key, device, scan, source, down, event.isCanceled());
            } else if (event.getAction() == KeyEvent.ACTION_UP &&
                    press.release(target, key, device, scan, source, down, event.isCanceled())) {
                if (optionsKey) showOptions(); else openAdd();
            }
            return true;
        }
        if (leftPress.handle(event, hasWindowFocus() && !isFinishing() && vaultState.recovery(),
                this::performLeftAction)) return true;
        if (vaultState.recovery()) {
            if (Dpad.isOk(event.getKeyCode()) && recoveryAction.hasFocus()) return handleRecoveryKey(event);
            return super.dispatchKeyEvent(event);
        }
        if (Dpad.isOk(event.getKeyCode()) && listView.hasFocus()
                && vaultState == VaultPresentation.State.ACCOUNTS) return handleAccountKey(event);
        if (Dpad.stepList(listView, event)) return true;
        return super.dispatchKeyEvent(event);
    }

    private boolean handleRecoveryKey(KeyEvent event) {
        VaultPresentation.State target = recoveryAction.hasFocus() && hasWindowFocus() ? vaultState : null;
        int key = event.getKeyCode();
        int device = event.getDeviceId();
        int scan = event.getScanCode();
        int source = event.getSource();
        long down = event.getDownTime();
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            recoveryPress.arm(target, key, device, scan, source, down, event.isCanceled());
        } else if (event.getAction() == KeyEvent.ACTION_UP &&
                recoveryPress.release(target, key, device, scan, source, down, event.isCanceled())) {
            recoverVault();
        }
        return true;
    }

    private boolean handleAccountKey(KeyEvent event) {
        if (!Dpad.isOk(event.getKeyCode())) return false;
        TotpEntry target = listView.hasFocus() && hasWindowFocus()
                ? accountKeyTarget(event) : null;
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

    private TotpEntry accountKeyTarget(KeyEvent event) {
        int selected = listView.getSelectedItemPosition();
        if (selected >= 0) return selectedEntry();
        // A touch-mode ListView can accept focus before it exposes selection.
        // Establish a real native selection, not a guessed account index.
        int first = listView.getFirstVisiblePosition();
        TotpEntry firstDrawn = visibleEntryAt(listView.getChildAt(0), first);
        if (firstDrawn == null) return null;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            listView.requestFocusFromTouch();
            listView.setSelection(first);
        }
        // With multiple accounts an unselected list must establish a visible
        // selection before opening/copying. A sole visible account is
        // unambiguous, and the exact bound identity is checked again on release.
        return entries.size() == 1 ? firstDrawn : selectedEntry();
    }

    private void ensureKeypadSelection() {
        if (isFinishing() || !hasWindowFocus() || !listView.hasFocus()
                || vaultState != VaultPresentation.State.ACCOUNTS) return;
        if (listView.getSelectedItemPosition() < 0) {
            listView.requestFocusFromTouch();
            listView.setSelection(Math.max(0, Math.min(listView.getFirstVisiblePosition(), entries.size()-1)));
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            clearCopiedCodeIfExpired(this);
            if (listView != null) listView.post(this::ensureKeypadSelection);
        }
        if (!focused) {
            leftPress.clear();
            accountPress.reset();
            recoveryPress.reset();
            optionsPress.reset();
            addPress.reset();
        }
    }

    void openAdd() {
        if (!vaultState.readable()) return;
        startActivity(new Intent(this, AddActivity.class));
    }

    /** Left soft key (and Menu): everything that used to be an on-screen button. */
    void showOptions() {
        if (!vaultState.readable()) return;
        boolean noSelection = listView.getSelectedItemPosition() == AdapterView.INVALID_POSITION;
        final TotpEntry current = noSelection
                ? visibleEntryAt(listView.getChildAt(0), listView.getFirstVisiblePosition())
                : selectedEntry();
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        if (current != null && TotpGenerator.isGeneratedCode(TotpGenerator.code(current))) {
            labels.add(noSelection ? getString(R.string.opt_copy_named_code, current.name)
                    : getString(R.string.opt_copy_code));
            actions.add(new Runnable() { @Override public void run() { copyCode(current); } });
        }
        if(current!=null){
            labels.add("Edit account");actions.add(()->editAccount(current));
            if(current.isHotp()){labels.add("Next HOTP code");actions.add(()->advanceHotp(current));}
        }
        if (vaultState.readable() && !entries.isEmpty()) {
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

    private void editAccount(TotpEntry entry){
        if(!isCurrentCard(entry))return;
        AddActivity.editNext(entry);
        try{startActivity(new Intent(this,AddActivity.class));}
        catch(RuntimeException bad){AddActivity.clearEdit();}
    }
    private void advanceHotp(TotpEntry entry){
        if(!isCurrentCard(entry)||!entry.isHotp()||entry.counter==Long.MAX_VALUE)return;
        TotpEntry expected=entry.copy();
        trackAccountDialog(new AlertDialog.Builder(this).setTitle("Next HOTP code?")
            .setMessage("Advance this account's counter by one?").setNegativeButton(R.string.btn_cancel,null)
            .setPositiveButton("Advance",(d,w)->{
                TotpEntry next=expected.copy();next.counter++;
                try{if(!EntryStore.replaceIfUnchanged(this,expected,next))Toast.makeText(this,"Account changed. Try again.",Toast.LENGTH_LONG).show();reload();}
                catch(Exception ex){Toast.makeText(this,R.string.vault_save_failed,Toast.LENGTH_LONG).show();}
            }).show());
    }
    private void performLeftAction() {
        if (vaultState.recovery()) finish();
        else showOptions();
    }

    private void installSoftAction(int id, Runnable action) {
        TextView label = findViewById(id);
        ViewGroup.LayoutParams size = label.getLayoutParams();
        size.height = ViewGroup.LayoutParams.MATCH_PARENT;
        label.setLayoutParams(size);
        label.setGravity((label.getGravity() & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL);
        label.setOnClickListener(tapped -> {
            if (tapped.isClickable() && resumed && hasWindowFocus() && !isFinishing()) {
                action.run();
            }
        });
        label.setBackgroundResource(R.drawable.dialog_softkey_bg);
        label.setFocusable(true);
        label.setOnFocusChangeListener((v, focused) -> updateSoftBar());
        label.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (host.isClickable()) info.setClassName(Button.class.getName());
            }
        });
        setSoftActionAvailable(id, false);
    }

    private void setSoftActionAvailable(int id, boolean available) {
        View label = findViewById(id);
        SoftKeys.actionAvailable(label, available);
    }

    private void updateSoftBar() {
        setSoftActionAvailable(R.id.soft_left, vaultState.recovery() || vaultState.readable());
        setSoftActionAvailable(R.id.soft_right, vaultState.readable());
        boolean footerFocused = findViewById(R.id.soft_left).hasFocus()
                || findViewById(R.id.soft_right).hasFocus();
        if (vaultState.recovery()) {
            SoftKeys.label(this, R.string.soft_back, footerFocused ? R.string.soft_select :
                    vaultState == VaultPresentation.State.LOCKED ? R.string.soft_unlock : R.string.vault_retry, 0);
        } else if (vaultState.readable()) {
            SoftKeys.label(this, R.string.soft_options, footerFocused ? R.string.soft_select :
                    entries.isEmpty() ? 0 : R.string.soft_open, R.string.soft_add);
        } else {
            SoftKeys.label(this, 0, 0, 0);
        }
    }

    private TotpEntry selectedEntry() {
        int pos = listView.getSelectedItemPosition();
        return visibleEntryAt(listView.getChildAt(pos - listView.getFirstVisiblePosition()), pos);
    }

    private TotpEntry visibleEntryAt(View row, int pos) {
        if (!vaultState.readable() || row == null || row.getParent() != listView || !row.isShown() ||
                pos < 0 || pos >= entries.size()) return null;
        // The adapter can publish a different account before ListView has rebound the
        // visible child. Do not open or copy the new account while the old one is drawn.
        TotpEntry current = entries.get(pos);
        return EntryAdapter.boundEntry(row) == current ? current : null;
    }

    private boolean isCurrentCard(TotpEntry entry) {
        return entry != null && vaultState.readable() && entries.contains(entry) && !isFinishing() &&
                (!EntryStore.isPasswordEnabled(this) || EntryStore.hasActivePassword());
    }

    private void trackAccountDialog(AlertDialog dialog) {
        codeDialogEntry = null;
        accountDialog = SoftKeys.wire(dialog);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface closed) {
                if (accountDialog == closed) {
                    accountDialog = null;
                    codeDialogEntry = null;
                }
            }
        });
    }

    private void copyCode(TotpEntry e) {
        if (!isCurrentCard(e)) return;
        String c = TotpGenerator.code(e);
        if (!TotpGenerator.isGeneratedCode(c)) {
            Toast.makeText(this, R.string.code_unavailable, Toast.LENGTH_LONG).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("totp", c));
        scheduleClipClear(getApplicationContext(), c);
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    // Android 11 never clears the clipboard, so remove a copied code once it is stale.
    private static final long CLIP_CLEAR_MS = 45_000L;
    private static final Handler CLIP_HANDLER = new Handler(Looper.getMainLooper());
    private static String copiedCode;
    private static long copiedCodeExpiry;

    private static void scheduleClipClear(final Context app, String code) {
        copiedCode = code;
        copiedCodeExpiry = SystemClock.uptimeMillis() + CLIP_CLEAR_MS;
        CLIP_HANDLER.removeCallbacksAndMessages(null);
        CLIP_HANDLER.postDelayed(() -> clearCopiedCodeIfExpired(app), CLIP_CLEAR_MS);
    }

    /** Clears the clipboard only if it still holds the code this app copied. */
    private static void clearCopiedCodeIfExpired(Context ctx) {
        String code = copiedCode;
        if (code == null || SystemClock.uptimeMillis() < copiedCodeExpiry) return;
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(CLIPBOARD_SERVICE);
        ClipData clip;
        try {
            clip = cm == null ? null : cm.getPrimaryClip();
        } catch (RuntimeException ignored) {
            return;
        }
        // Android 10+ hides the clipboard from background apps: try again on next focus.
        if (clip == null) return;
        copiedCode = null;
        if (clip.getItemCount() > 0 && TextUtils.equals(code, clip.getItemAt(0).getText())) {
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
            else cm.setPrimaryClip(ClipData.newPlainText("", ""));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        queueViewIntent(intent);
    }

    private void queueViewIntent(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data != null && Intent.ACTION_VIEW.equals(intent.getAction())
                && ("otpauth".equalsIgnoreCase(data.getScheme()) || "otpauth-migration".equalsIgnoreCase(data.getScheme()))) {
            // Don't retain the URI (which contains the seed) in this activity's
            // intent or accidentally reprocess it on recreation.
            intent.setData(null);
            if (pendingImport == null) {
                pendingImport = data.toString();
            } else {
                Toast.makeText(this, R.string.import_already_pending, Toast.LENGTH_LONG).show();
            }
        }
    }

    private void confirmPendingImport() {
        if (!resumed || isFinishing() || !vaultState.readable() || pendingImport == null || importDialog != null) return;
        if(pendingImport.toLowerCase(java.util.Locale.ROOT).startsWith("otpauth-migration://")){
            String link=pendingImport;pendingImport=null;
            try{importDialog=ImportReview.show(this,GoogleMigration.parse(link),this::reload);
                if(importDialog!=null)importDialog.setOnDismissListener(d->{importDialog=null;confirmPendingImport();});}
            catch(Exception bad){Toast.makeText(this,"Invalid transfer link",Toast.LENGTH_LONG).show();}
            return;
        }
        final TotpEntry entry = OtpAuthUri.parse(pendingImport);
        pendingImport = null;
        if (entry == null) {
            Toast.makeText(this, R.string.import_invalid_link,
                    Toast.LENGTH_LONG).show();
            return;
        }
        importDialog = OtpImportDialog.show(this, entry, new Runnable() {
            @Override public void run() {
                try {
                    int added=EntryStore.appendReviewed(MainActivity.this,java.util.Collections.singletonList(entry));
                    reload();Toast.makeText(MainActivity.this,added>0?R.string.import_added:R.string.backup_no_new_accounts,Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, R.string.import_save_failed,
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        importDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dialog) {
                if (importDialog == dialog) {
                    importDialog = null;
                    confirmPendingImport();
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        reload();
        if (VaultPresentation.offerAutomaticUnlock(vaultState, unlockPending, automaticUnlockOffered)) {
            launchUnlock();
        }
        confirmPendingImport();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean(STATE_UNLOCK_PENDING, unlockPending);
        state.putBoolean(STATE_UNLOCK_OFFERED, automaticUnlockOffered);
        super.onSaveInstanceState(state);
    }

    private void launchUnlock() {
        if (vaultState != VaultPresentation.State.LOCKED || unlockPending || isFinishing()) return;
        automaticUnlockOffered = true;
        unlockPending = true;
        Intent i = new Intent(this, PasswordActivity.class);
        i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_UNLOCK);
        try {
            startActivityForResult(i, REQ_UNLOCK);
        } catch (RuntimeException e) {
            // Keep the locked pane visible; the user can explicitly try Unlock again.
            unlockPending = false;
            recoveryMessage.setText(R.string.vault_unlock_failed);
        }
    }

    private void recoverVault() {
        if (!vaultState.recovery() || unlockPending || isFinishing()) return;
        reload();
        if (vaultState == VaultPresentation.State.LOCKED) launchUnlock();
        confirmPendingImport();
    }

    @Override
    protected void onPause() {
        resumed = false;
        ui.removeCallbacks(tick);
        leftPress.clear();
        accountPress.reset();
        recoveryPress.reset();
        optionsPress.reset();
        addPress.reset();
        if (accountDialog != null) accountDialog.dismiss();
        if (importDialog != null) importDialog.dismiss();
        super.onPause();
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

    private static int uniqueAccountPosition(List<TotpEntry> accounts, TotpEntry target) {
        if (target == null) return -1;
        int found = -1;
        for (int i = 0; i < accounts.size(); i++) {
            TotpEntry entry = accounts.get(i);
            if (java.util.Objects.equals(entry.name, target.name)
                    && entry.sameAccount(target)) {
                if (found >= 0) return -1;
                found = i;
            }
        }
        return found;
    }

    private void reload() {
        TotpEntry previouslyVisible = selectedEntry();
        int previousPosition = uniqueAccountPosition(entries, previouslyVisible);
        leftPress.clear();
        accountPress.reset();
        recoveryPress.reset();
        optionsPress.reset();
        addPress.reset();
        ui.removeCallbacks(tick);
        VaultPresentation result = VaultPresentation.reopen(() -> EntryStore.openForDisplay(this));
        vaultState = result.state;
        entries.clear();
        entries.addAll(result.entries);
        if (vaultState.readable()) automaticUnlockOffered = false;
        if (!vaultState.readable()) {
            if (accountDialog != null) accountDialog.dismiss();
            if (importDialog != null) importDialog.dismiss();
        }
        adapter.notifyDataSetChanged();
        boolean hasAccounts = vaultState == VaultPresentation.State.ACCOUNTS;
        listView.setVisibility(hasAccounts ? View.VISIBLE : View.GONE);
        emptyState.setVisibility(vaultState == VaultPresentation.State.EMPTY ? View.VISIBLE : View.GONE);
        recoveryState.setVisibility(vaultState.recovery() ? View.VISIBLE : View.GONE);
        if (vaultState.recovery()) {
            boolean locked = vaultState == VaultPresentation.State.LOCKED;
            recoveryTitle.setText(locked ? R.string.vault_locked_title : R.string.vault_unreadable_title);
            recoveryMessage.setText(locked ? R.string.vault_locked_message : R.string.vault_unreadable_message);
            recoveryAction.setText(locked ? R.string.soft_unlock : R.string.vault_retry);
            recoveryAction.requestFocus();
        }
        updateSoftBar();
        if (hasAccounts) {
            if (!listView.hasFocus() || listView.isInTouchMode()) listView.requestFocusFromTouch();
            int currentPosition = previousPosition < 0 ? -1 : uniqueAccountPosition(entries, previouslyVisible);
            if (currentPosition >= 0 && listView.getSelectedItemPosition() != currentPosition) {
                listView.setSelection(currentPosition);
            } else if (listView.getSelectedItemPosition() < 0) {
                listView.setSelection(Math.max(0, Math.min(listView.getFirstVisiblePosition(), entries.size() - 1)));
            }
            listView.post(this::ensureKeypadSelection);
            if (resumed) ui.post(tick);
        }
    }

    private void showCodeDialog(final TotpEntry e) {
        if (!isCurrentCard(e)) return;
        long now = codeDialogTimeMillis();
        String code = TotpGenerator.codeAt(e, now);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(e.name)
            .setNegativeButton("Close", null);
        if (TotpGenerator.isGeneratedCode(code)) {
            builder.setMessage(codeDialogMessage(code, now, e))
                .setPositiveButton("Copy", (dialog, which) -> copyCode(e));
        } else {
            builder.setMessage(R.string.code_unavailable);
        }
        trackAccountDialog(builder.show());
        if (TotpGenerator.isGeneratedCode(code)) codeDialogEntry = e;
    }

    long codeDialogTimeMillis() {
        return System.currentTimeMillis();
    }

    private String codeDialogMessage(String code,long now,TotpEntry entry){
        return "Code: "+TotpGenerator.format(code)+(entry.isHotp()?"\nCounter: "+entry.counter:"\nExpires in: "+TotpGenerator.secondsRemainingAt(entry,now)+"s");
    }

    private void refreshCodeDialog() {
        if (accountDialog == null || codeDialogEntry == null || !accountDialog.isShowing()) return;
        if (!isCurrentCard(codeDialogEntry)) {
            accountDialog.dismiss();
            return;
        }
        long now = codeDialogTimeMillis();
        String code = TotpGenerator.codeAt(codeDialogEntry, now);
        boolean available = TotpGenerator.isGeneratedCode(code);
        accountDialog.setMessage(available ? codeDialogMessage(code, now, codeDialogEntry) : getString(R.string.code_unavailable));
        accountDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(available);
    }

    private void showRemoveDialog() {
        if (!vaultState.readable() || entries.isEmpty()) return;
        final List<TotpEntry> shown = new ArrayList<>(entries.size());
        for (TotpEntry entry : entries) shown.add(entry.copy());
        final String[] names = new String[shown.size()];
        for (int i = 0; i < shown.size(); i++) names[i] = shown.get(i).name;
        final String[] labels = RemoveLabels.disambiguate(names,
                (name, position, count) -> getString(R.string.remove_duplicate_name_label, name, position, count));
        final boolean[] checked = new boolean[shown.size()];

        AlertDialog d = new AlertDialog.Builder(this)
            .setTitle(R.string.btn_remove)
            .setMultiChoiceItems(labels, checked,
                new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean b) {
                        checked[which] = b;
                        ((AlertDialog) d).getButton(AlertDialog.BUTTON_POSITIVE)
                                .setEnabled(hasCheckedAccount(checked));
                    }
                })
            .setPositiveButton(R.string.btn_delete, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (!hasCheckedAccount(checked)) return;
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
        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        trackAccountDialog(d);
    }

    private static boolean hasCheckedAccount(boolean[] checked) {
        for (boolean selected : checked) if (selected) return true;
        return false;
    }
}
