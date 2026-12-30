package com.shomer.authenticator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w240dp-h320dp-mdpi")
public class BackupFlowTest {
    public static class PickerSettings extends SettingsActivity {
        boolean unavailable;
        int attempts;
        int request;

        @Override public void startActivityForResult(Intent intent, int requestCode) {
            attempts++;
            request = requestCode;
            if (unavailable) throw new ActivityNotFoundException("No fixture picker");
        }
    }

    @Test public void unavailableBackupDocumentsDontLeakSubIntentBookkeeping() {
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        activity.unavailable = true;
        int previous = ReflectionHelpers.getStaticField(App.class, "sSubIntents");
        assertTrue(activity.findViewById(R.id.btn_import).performClick());
        assertEquals(1, activity.attempts);
        assertEquals(previous, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
        assertEquals(activity.getString(R.string.backup_picker_unavailable),
                ShadowToast.getTextOfLatestToast());
        assertTrue(activity.findViewById(R.id.btn_export_plain).performClick());
        AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(prompt.isShowing());
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(2, activity.attempts);
        assertEquals(previous, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
        assertEquals(activity.getString(R.string.backup_picker_unavailable),
                ShadowToast.getTextOfLatestToast());
    }

    @Test public void emptyBackupPasswordStaysInPromptThenCancelClearsAcceptedPassword() {
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        int previous = ReflectionHelpers.getStaticField(App.class, "sSubIntents");
        try {
            assertTrue(activity.findViewById(R.id.btn_export_enc).performClick());
            AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
            EditText input = findInput(prompt.getWindow().getDecorView());
            assertNotNull(input);
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertTrue(prompt.isShowing());
            assertEquals(activity.getString(R.string.backup_password_required), input.getError());
            assertEquals(0, activity.attempts);

            input.setText("synthetic-fixture");
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(1, activity.attempts);
            assertFalse(prompt.isShowing());
            assertEquals(0, input.length());
            char[] held = ReflectionHelpers.getField(activity, "pendingExportPw");
            assertNotNull(held);
            assertEquals(previous + 1, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
            activity.onActivityResult(activity.request, Activity.RESULT_CANCELED, null);
            assertArrayEquals(new char[held.length], held);
            assertNull(ReflectionHelpers.getField(activity, "pendingExportPw"));
            assertEquals(previous, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
        } finally {
            ReflectionHelpers.setStaticField(App.class, "sSubIntents", previous);
        }
    }

    @Test public void backupPasswordImeDoneUsesFocusedDialogAndExistingValidation() {
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        int previous = ReflectionHelpers.getStaticField(App.class, "sSubIntents");
        try {
            assertTrue(activity.findViewById(R.id.btn_export_enc).performClick());
            AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
            View decor = prompt.getWindow().getDecorView();
            EditText input = findInput(decor);
            assertNotNull(input);
            assertEquals(activity.getString(R.string.backup_password_hint), input.getHint());
            assertEquals(EditorInfo.IME_ACTION_DONE, input.getImeOptions() & EditorInfo.IME_MASK_ACTION);

            VaultSafetyTest.setWindowFocus(decor, true);
            assertTrue(input.requestFocus());
            input.onEditorAction(EditorInfo.IME_ACTION_DONE);
            assertEquals(activity.getString(R.string.backup_password_required), input.getError());
            assertTrue(prompt.isShowing());
            input.setText("synthetic-fixture");

            VaultSafetyTest.setWindowFocus(decor, false);
            input.onEditorAction(EditorInfo.IME_ACTION_DONE);
            assertEquals(0, activity.attempts);
            assertTrue(prompt.isShowing());

            VaultSafetyTest.setWindowFocus(decor, true);
            assertTrue(input.requestFocus());
            input.onEditorAction(EditorInfo.IME_ACTION_DONE);
            assertEquals(1, activity.attempts);
            assertFalse(prompt.isShowing());
            activity.onActivityResult(activity.request, Activity.RESULT_CANCELED, null);
            assertEquals(previous, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
        } finally {
            ReflectionHelpers.setStaticField(App.class, "sSubIntents", previous);
        }
    }

    @Test public void interruptedEncryptedExportAsksToRestartWithoutOpeningOutput() {
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        int request = ReflectionHelpers.getStaticField(SettingsActivity.class, "REQ_EXPORT_ENC");
        App.beginSubIntent();
        activity.onActivityResult(request, Activity.RESULT_OK,
                new Intent().setData(Uri.parse("content://fixture.invalid/backup")));
        assertEquals(activity.getString(R.string.backup_export_restart),
                ShadowToast.getTextOfLatestToast());
        assertNull(ReflectionHelpers.getField(activity, "pendingExportPw"));
    }

    @Test public void emptyAndDuplicateBackupsDontRewriteTheExistingVault() throws Exception {
        ScreensShotTest.seed(1);
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        File vault = new File(activity.getFilesDir(), "entries.enc");
        byte[] before = Files.readAllBytes(vault.toPath());
        String duplicate = JsonCodec.serialize(EntryStore.load(activity));
        merge(activity, duplicate);
        assertEquals(activity.getString(R.string.backup_no_new_accounts), ShadowToast.getTextOfLatestToast());
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));

        merge(activity, JsonCodec.serialize(Collections.emptyList()));
        assertEquals(activity.getString(R.string.backup_no_accounts), ShadowToast.getTextOfLatestToast());
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
        assertEquals(1, EntryStore.load(activity).size());
    }

    @Test public void backupReportsUnparseableDataSeparatelyAndStillImportsSupportedBackup() throws Exception {
        ScreensShotTest.seed(1);
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        File vault = new File(activity.getFilesDir(), "entries.enc");
        byte[] before = Files.readAllBytes(vault.toPath());
        merge(activity, "not a backup");
        assertEquals(activity.getString(R.string.backup_format_unreadable), ShadowToast.getTextOfLatestToast());
        assertArrayEquals(before, Files.readAllBytes(vault.toPath()));

        String valid = JsonCodec.serialize(Collections.singletonList(
                new TotpEntry("Synthetic additional account", "JBSWY3DPEHPK3PXP")));
        merge(activity, valid);
        assertEquals(activity.getResources().getQuantityString(R.plurals.backup_imported, 1, 1),
                ShadowToast.getTextOfLatestToast());
        assertEquals(2, EntryStore.load(activity).size());
    }

    @Test public void encryptedRestoreAllowsCorrectingPasswordWithoutPickingTheFileAgain() throws Exception {
        ScreensShotTest.seed(1);
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        File vault = new File(activity.getFilesDir(), "entries.enc");
        byte[] before = Files.readAllBytes(vault.toPath());
        char[] fixturePassword = "synthetic-backup-fixture".toCharArray();
        try {
            String json = JsonCodec.serialize(Collections.singletonList(
                    new TotpEntry("Synthetic additional account", "JBSWY3DPEHPK3PXP")));
            String wire = CryptoUtil.encryptWithPassword(json, fixturePassword);
            ReflectionHelpers.callInstanceMethod(activity, "promptEncryptedImport",
                    ReflectionHelpers.ClassParameter.from(String.class, wire));
            AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
            EditText input = findInput(prompt.getWindow().getDecorView());
            assertNotNull(input);
            input.setText("synthetic-typo");
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertTrue(prompt.isShowing());
            assertSame(prompt, ShadowDialog.getLatestDialog());
            assertEquals(0, input.length());
            assertEquals(activity.getString(R.string.backup_unlock_failed), input.getError());
            assertArrayEquals(before, Files.readAllBytes(vault.toPath()));
            assertEquals(0, activity.attempts);

            input.setText("synthetic-backup-fixture");
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertFalse(prompt.isShowing());
            assertEquals(0, input.length());
            assertEquals(0, activity.attempts);
            AlertDialog review=(AlertDialog)ShadowDialog.getLatestDialog();
            assertNotSame(prompt,review);
            review.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertEquals(2, EntryStore.load(activity).size());
        } finally {
            Arrays.fill(fixturePassword, '\0');
        }
    }

    @Test public void decryptedBackupDoesNotCallUnreadableVaultAWrongPassword() throws Exception {
        PickerSettings activity = Robolectric.buildActivity(PickerSettings.class).setup().get();
        File vault = new File(activity.getFilesDir(), "entries.enc");
        byte[] unreadable = "synthetic unavailable vault".getBytes(StandardCharsets.UTF_8);
        Files.write(vault.toPath(), unreadable);
        char[] password = "synthetic-backup-fixture".toCharArray();
        try {
            int decryptionError = ReflectionHelpers.callInstanceMethod(activity, "importEncryptedBackup",
                    ReflectionHelpers.ClassParameter.from(String.class, "not an encrypted backup"),
                    ReflectionHelpers.ClassParameter.from(char[].class, password));
            assertEquals(R.string.backup_unlock_failed, decryptionError);

            String json = JsonCodec.serialize(Collections.singletonList(
                    new TotpEntry("Synthetic account", "JBSWY3DPEHPK3PXP")));
            String wire = CryptoUtil.encryptWithPassword(json, password);
            int noPasswordError = ReflectionHelpers.callInstanceMethod(activity, "importEncryptedBackup",
                    ReflectionHelpers.ClassParameter.from(String.class, wire),
                    ReflectionHelpers.ClassParameter.from(char[].class, password));
            assertEquals(0,noPasswordError);
            ShadowLooper.idleMainLooper();
            assertEquals(activity.getString(R.string.backup_vault_write_failed),
                    ShadowToast.getTextOfLatestToast());
            assertArrayEquals(unreadable, Files.readAllBytes(vault.toPath()));
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static void merge(PickerSettings activity, String json) {
        Object prior=ShadowDialog.getLatestDialog();
        ReflectionHelpers.callInstanceMethod(activity,"mergeImported",ReflectionHelpers.ClassParameter.from(String.class,json));
        Object review=ShadowDialog.getLatestDialog();
        if(review!=prior && review instanceof AlertDialog && ((AlertDialog)review).isShowing())
            ((AlertDialog)review).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    }

    private static EditText findInput(View view) {
        if (view instanceof EditText) return (EditText) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = findInput(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
