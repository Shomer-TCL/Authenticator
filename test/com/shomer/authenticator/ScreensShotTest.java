package com.shomer.authenticator;

import android.app.Activity;
import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

/**
 * Pictures of every screen at 240x320. Uses nothing but activity classes, so
 * it builds against the code before and after the Flip changes alike.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w240dp-h320dp-mdpi")
public class ScreensShotTest {

    static void seed(int n) throws Exception {
        String[] names = {"GitHub", "Google", "Microsoft", "Dropbox", "Amazon", "Bank of Shomer"};
        List<TotpEntry> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(new TotpEntry(names[i % names.length], "JBSWY3DPEHPK3PXP"));
        // The Android Keystore does not exist under Robolectric, so seed in password mode
        // (PBKDF2 + AES, plain JCE) with the password already unlocked in memory.
        android.content.Context c = RuntimeEnvironment.getApplication();
        char[] password = "test1234".toCharArray();
        java.io.File vault = new java.io.File(c.getFilesDir(), "entries.enc");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(vault)) {
            out.write(CryptoUtil.encryptWithPassword(JsonCodec.serialize(l), password)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        EntryStore.unlock(c, password);
    }

    private static void shoot(Class<? extends Activity> c, Intent i, String name) throws Exception {
        Activity a = (i == null ? Robolectric.buildActivity(c) : Robolectric.buildActivity(c, i))
                .setup().get();
        ShadowLooper.idleMainLooper();
        Shots.take(a.getWindow().getDecorView(), name);
    }

    @Test public void mainEmpty() throws Exception { shoot(MainActivity.class, null, "main-empty"); }

    @Test public void mainList() throws Exception { seed(6); shoot(MainActivity.class, null, "main-list"); }

    @Test public void add() throws Exception { shoot(AddActivity.class, null, "add"); }

    @Test public void settings() throws Exception { shoot(SettingsActivity.class, null, "settings"); }

    @Test public void info() throws Exception { shoot(InfoActivity.class, null, "info"); }

    @Test public void passwordSet() throws Exception {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), PasswordActivity.class);
        i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_SET);
        shoot(PasswordActivity.class, i, "password-set");
    }

    @Test public void passwordUnlock() throws Exception {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), PasswordActivity.class);
        i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_UNLOCK);
        shoot(PasswordActivity.class, i, "password-unlock");
    }
}
