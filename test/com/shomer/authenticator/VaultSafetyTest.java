package com.shomer.authenticator;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.app.AlertDialog;
import android.view.View;
import android.view.KeyEvent;
import android.view.InputDevice;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.shadows.ShadowViewRootImpl;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w240dp-h320dp-mdpi")
public class VaultSafetyTest {
    private final char[] password = "vault-test-password".toCharArray();
    private static final String SECRET = "JBSWY3DPEHPK3PXP";
    private static final String LINK = "otpauth://totp/Issuer:Account?secret=" + SECRET;
    private Context context;
    private File vault;

    @Before public void reset() {
        context = RuntimeEnvironment.getApplication();
        vault = new File(context.getFilesDir(), "entries.enc");
        EntryStore.clearActivePassword();
    }

    @Test public void importConfirmationIgnoresStaleSoftKeyAndAcceptsOneFreshPress() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        int[] confirmations = {0};
        AlertDialog first = OtpImportDialog.show(activity, new TotpEntry("First", SECRET),
                () -> confirmations[0]++);
        View previous = first.getWindow().getDecorView();
        setWindowFocus(previous, true);
        previous.dispatchKeyEvent(softKey(10, KeyEvent.ACTION_DOWN, 0, 0));
        first.dismiss();

        AlertDialog next = OtpImportDialog.show(activity, new TotpEntry("Next", SECRET),
                () -> confirmations[0]++);
        View decor = next.getWindow().getDecorView();
        setWindowFocus(decor, true);
        assertTrue("test must exercise the focused confirmation window", decor.hasWindowFocus());
        decor.dispatchKeyEvent(softKey(10, KeyEvent.ACTION_DOWN, 1, 0));
        decor.dispatchKeyEvent(softKey(10, KeyEvent.ACTION_UP, 0, 0));
        ShadowLooper.idleMainLooper();
        assertEquals("release from the previous window must not confirm", 0, confirmations[0]);
        assertTrue(next.isShowing());
        decor.dispatchKeyEvent(softKey(20, KeyEvent.ACTION_DOWN, 0, 0));
        decor.dispatchKeyEvent(softKey(20, KeyEvent.ACTION_UP, 0, KeyEvent.FLAG_CANCELED));
        decor.dispatchKeyEvent(softKey(30, KeyEvent.ACTION_DOWN, 0, 0));
        decor.dispatchKeyEvent(softKey(31, KeyEvent.ACTION_UP, 0, 0));
        decor.dispatchKeyEvent(softKey(35, KeyEvent.ACTION_DOWN, 0, 0));
        setWindowFocus(decor, false);
        setWindowFocus(decor, true);
        decor.dispatchKeyEvent(softKey(35, KeyEvent.ACTION_UP, 0, 0));
        ShadowLooper.idleMainLooper();
        assertEquals(0, confirmations[0]);
        assertTrue(next.isShowing());

        decor.dispatchKeyEvent(softKey(40, KeyEvent.ACTION_DOWN, 0, 0));
        decor.dispatchKeyEvent(softKey(40, KeyEvent.ACTION_DOWN, 1, 0));
        decor.dispatchKeyEvent(softKey(40, KeyEvent.ACTION_UP, 0, 0));
        decor.dispatchKeyEvent(softKey(40, KeyEvent.ACTION_UP, 0, 0));
        ShadowLooper.idleMainLooper();
        assertEquals(1, confirmations[0]);
        assertFalse(next.isShowing());
    }

    @Test public void freshLeftSoftKeyStillCancelsConfirmation() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        AlertDialog dialog = OtpImportDialog.show(activity, new TotpEntry("Synthetic", SECRET),
                () -> fail("Cancel must not confirm"));
        View decor = dialog.getWindow().getDecorView();
        setWindowFocus(decor, true);
        decor.dispatchKeyEvent(new KeyEvent(10, 10, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT, 0));
        decor.dispatchKeyEvent(new KeyEvent(10, 11, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_LEFT, 0));
        ShadowLooper.idleMainLooper();
        assertFalse(dialog.isShowing());
    }

    static void setWindowFocus(View decor, boolean focused) {
        ShadowLooper.idleMainLooper();
        Object root = ReflectionHelpers.callInstanceMethod(decor, "getViewRootImpl");
        ShadowViewRootImpl shadow = Shadow.extract(root);
        shadow.callWindowFocusChanged(focused);
        ShadowLooper.idleMainLooper();
    }

    private static KeyEvent softKey(long down, int action, int repeat, int flags) {
        return new KeyEvent(down, down + repeat + 1, action, KeyEvent.KEYCODE_SOFT_RIGHT,
                repeat, 0, 3, 7, flags, InputDevice.SOURCE_KEYBOARD);
    }

    @Test public void corruptVaultCannotBeOverwrittenOrRekeyed() throws Exception {
        write("unknown or damaged");
        byte[] before = Files.readAllBytes(vault.toPath());
        expectFailure(() -> EntryStore.load(context));
        expectFailure(() -> EntryStore.save(context, Collections.emptyList()));
        expectFailure(() -> EntryStore.enablePassword(context, password));
        expectFailure(() -> EntryStore.disablePassword(context));
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
    }

    @Test public void staleRemoveCannotDropReplacementAndLockedRemoveCannotWrite() throws Exception {
        writePasswordVault();
        EntryStore.unlock(context, password);
        java.util.List<TotpEntry> oldPrompt = EntryStore.load(context);
        EntryStore.save(context, Collections.singletonList(new TotpEntry("Replacement", SECRET)));
        byte[] replacement = Files.readAllBytes(vault.toPath());
        assertFalse(EntryStore.removeIfUnchanged(context, oldPrompt, new boolean[] {true}));
        assertArrayEquals(replacement, Files.readAllBytes(vault.toPath()));
        java.util.List<TotpEntry> newPrompt = EntryStore.load(context);
        EntryStore.clearActivePassword();
        expectFailure(() -> EntryStore.removeIfUnchanged(context, newPrompt, new boolean[] {true}));
        assertArrayEquals(replacement, Files.readAllBytes(vault.toPath()));
        EntryStore.unlock(context, password);
        assertTrue(EntryStore.removeIfUnchanged(context, newPrompt, new boolean[] {true}));
        assertTrue(EntryStore.load(context).isEmpty());
    }

    @Test public void malformedEncryptedJsonCannotBeOverwritten() throws Exception {
        write(CryptoUtil.encryptWithPassword("{}", password));
        byte[] before = Files.readAllBytes(vault.toPath());
        expectFailure(() -> EntryStore.unlock(context, password));
        expectFailure(() -> EntryStore.save(context, Collections.emptyList()));
        assertFalse(EntryStore.hasActivePassword());
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
    }

    @Test public void committedHeaderWinsOverStalePreferenceAndWrongPasswordCannotWrite()
            throws Exception {
        writePasswordVault();
        context.getSharedPreferences("totp", Context.MODE_PRIVATE)
                .edit().putBoolean("has_password", false).commit();
        assertTrue(EntryStore.isPasswordEnabled(context));
        byte[] before = Files.readAllBytes(vault.toPath());
        expectFailure(() -> EntryStore.unlock(context, "wrong".toCharArray()));
        expectFailure(() -> EntryStore.save(context, Collections.emptyList()));
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
        EntryStore.unlock(context, password);
        assertEquals("Existing", EntryStore.load(context).get(0).name);
    }

    @Test public void failedRekeyLeavesOriginalModeAndContentsReadable() throws Exception {
        writePasswordVault();
        EntryStore.unlock(context, password);
        byte[] before = Files.readAllBytes(vault.toPath());
        // Android 11's AtomicFile cannot open the staging path as a file.
        File blocked = new File(vault.getPath() + ".new");
        assertTrue(blocked.mkdir());
        // A nonempty staging directory also survives AtomicFile.openRead's stale-file cleanup.
        assertTrue(new File(blocked, "block").createNewFile());
        expectFailure(() -> EntryStore.enablePassword(context, "replacement".toCharArray()));
        assertTrue(EntryStore.isPasswordEnabled(context));
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
        assertEquals("Existing", EntryStore.load(context).get(0).name);
    }

    @Test public void unsupportedOtpParametersAreRejected() {
        assertNotNull(OtpAuthUri.parse(LINK));
        assertNotNull(OtpAuthUri.parse(LINK + "&algorithm=sha1&digits=6&period=30"));
        assertNotNull(OtpAuthUri.parse(LINK.replace("//totp/", "//hotp/") + "&counter=1"));
        assertNotNull(OtpAuthUri.parse(LINK + "&algorithm=SHA256"));
        assertNotNull(OtpAuthUri.parse(LINK + "&digits=8"));
        assertNotNull(OtpAuthUri.parse(LINK + "&period=60"));
        assertNull(OtpAuthUri.parse(LINK + "&digits=6&digits=8"));
        assertNull(OtpAuthUri.parse(LINK + "&Period=60"));
    }

    @Test public void externalLinkRequiresUnlockAndAnExplicitConfirmation() throws Exception {
        writePasswordVault();
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(LINK));
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class, intent).setup();
        MainActivity activity = controller.get();
        Intent unlock = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(unlock);
        assertEquals(PasswordActivity.class.getName(), unlock.getComponent().getClassName());
        assertNull(ShadowDialog.getLatestDialog());

        EntryStore.unlock(context, password);
        controller.pause();
        activity.onActivityResult(100, android.app.Activity.RESULT_OK, null);
        controller.resume();
        ShadowLooper.idleMainLooper();
        AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(prompt);
        assertTrue(prompt.isShowing());
        assertEquals(1, EntryStore.load(context).size());
        prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(1, EntryStore.load(context).size());

        controller.pause();
        activity.onNewIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(LINK)));
        controller.resume();
        ShadowLooper.idleMainLooper();
        prompt = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(prompt.isShowing());
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(2, EntryStore.load(context).size());
    }

    @Test public void pausedBurstKeepsFirstPendingImportAndReportsOverflow() throws Exception {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        controller.pause();
        Intent first = new Intent(Intent.ACTION_VIEW, Uri.parse(LINK));
        Intent second = new Intent(Intent.ACTION_VIEW, Uri.parse(LINK.replace(":Account", ":Later")));
        activity.onNewIntent(first);
        activity.onNewIntent(second);
        assertNull(first.getData());
        assertNull(second.getData());
        assertEquals(activity.getString(R.string.import_already_pending), ShadowToast.getTextOfLatestToast());

        controller.resume();
        ShadowLooper.idleMainLooper();
        AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(prompt.isShowing());
        assertEquals(OtpAuthUri.parse(LINK).name+"\n"+OtpAuthUri.parse(LINK).parameters(),
                ((TextView) prompt.findViewById(android.R.id.message)).getText().toString());
        assertTrue(EntryStore.load(context).isEmpty());
        prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(EntryStore.load(context).isEmpty());
    }

    @Test public void pendingImportAppearsAfterExistingPromptWithoutAnotherResume() throws Exception {
        Intent first = new Intent(Intent.ACTION_VIEW, Uri.parse(LINK));
        MainActivity activity = Robolectric.buildActivity(MainActivity.class, first).setup().get();
        ShadowLooper.idleMainLooper();
        AlertDialog original = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(original.isShowing());
        String next = LINK.replace(":Account", ":Later");
        Intent second = new Intent(Intent.ACTION_VIEW, Uri.parse(next));
        // Simulate an already queued delivery while the first modal owns the window.
        // This is not an assertion about Android's real onNewIntent lifecycle.
        activity.onNewIntent(second);
        assertNull(second.getData());
        assertSame(original, ShadowDialog.getLatestDialog());

        original.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(original, prompt);
        assertTrue(prompt.isShowing());
        assertEquals(OtpAuthUri.parse(next).name+"\n"+OtpAuthUri.parse(next).parameters(),
                ((TextView) prompt.findViewById(android.R.id.message)).getText().toString());
        assertTrue(EntryStore.load(context).isEmpty());
        prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(EntryStore.load(context).isEmpty());
    }

    @Test public void unreadableReopenShowsRecoveryRatherThanNoAccountsAndDoesNotWrite()
            throws Exception {
        write("unreadable synthetic vault");
        byte[] before = Files.readAllBytes(vault.toPath());
        context.getSharedPreferences("totp", Context.MODE_PRIVATE)
                .edit().putBoolean("has_password", true).commit();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();

        assertEquals(View.VISIBLE, activity.findViewById(R.id.vault_recovery).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.totp_list).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.empty_state).getVisibility());
        assertEquals(activity.getString(R.string.vault_unreadable_title),
                ((TextView) activity.findViewById(R.id.vault_recovery_title)).getText().toString());
        assertEquals(activity.getString(R.string.vault_retry),
                ((TextView) activity.findViewById(R.id.soft_center)).getText().toString());
        assertEquals(activity.getString(R.string.soft_back),
                ((TextView) activity.findViewById(R.id.soft_left)).getText().toString());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());

        activity.findViewById(R.id.vault_recovery_action).performClick();
        controller.pause().resume();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.vault_recovery).getVisibility());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        activity.openAdd();
        activity.showOptions();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
    }

    @Test public void lockedResultCannotLeaveARepeatedAutomaticUnlockLoop() throws Exception {
        writePasswordVault();
        byte[] before = Files.readAllBytes(vault.toPath());
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        assertEquals(PasswordActivity.class.getName(),
                Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
        assertEquals(activity.getString(R.string.vault_locked_title),
                ((TextView) activity.findViewById(R.id.vault_recovery_title)).getText().toString());

        controller.pause();
        // A successful result is not itself authentication if the active password was lost.
        activity.onActivityResult(100, android.app.Activity.RESULT_OK, null);
        controller.resume();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.vault_recovery).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.empty_state).getVisibility());
        activity.findViewById(R.id.vault_recovery_action).performClick();
        assertEquals(PasswordActivity.class.getName(),
                Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
    }

    @Test public void explicitRetryCanRecoverAValidSyntheticVault() throws Exception {
        write("unreadable synthetic vault");
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.vault_recovery).getVisibility());
        writePasswordVault();
        EntryStore.unlock(context, password);
        byte[] repaired = Files.readAllBytes(vault.toPath());

        activity.findViewById(R.id.vault_recovery_action).performClick();
        assertEquals(View.GONE, activity.findViewById(R.id.vault_recovery).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.empty_state).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.totp_list).getVisibility());
        assertArrayEquals(repaired, Files.readAllBytes(vault.toPath()));
    }

    private void writePasswordVault() throws Exception {
        String json = JsonCodec.serialize(Collections.singletonList(new TotpEntry("Existing", SECRET)));
        write(CryptoUtil.encryptWithPassword(json, password));
    }

    private void write(String text) throws Exception {
        try (FileOutputStream out = new FileOutputStream(vault)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private interface ThrowingAction { void run() throws Exception; }

    private static void expectFailure(ThrowingAction action) {
        try {
            action.run();
            fail("Expected vault operation to fail");
        } catch (Exception expected) {
            // Failure is the intended safe outcome.
        }
    }
}
