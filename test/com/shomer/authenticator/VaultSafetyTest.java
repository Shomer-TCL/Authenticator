package com.shomer.authenticator;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.app.AlertDialog;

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
        assertNull(OtpAuthUri.parse(LINK.replace("//totp/", "//hotp/") + "&counter=1"));
        assertNull(OtpAuthUri.parse(LINK + "&algorithm=SHA256"));
        assertNull(OtpAuthUri.parse(LINK + "&digits=8"));
        assertNull(OtpAuthUri.parse(LINK + "&period=60"));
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
