package com.shomer.authenticator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.ArrayList;
import java.util.List;
import java.util.Collections;

import static org.junit.Assert.*;

/** D-pad and soft-key checks for the TCL Flip 2 (240x320, no touch). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w240dp-h320dp-mdpi")
public class FlipUiTest {

    @Before public void clear() { EntryStore.clearActivePassword(); }

    private static void press(Activity a, int code) {
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        ShadowLooper.idleMainLooper();
    }

    private static void press(View decor, int code) {
        VaultSafetyTest.setWindowFocus(decor, true);
        long now = android.os.SystemClock.uptimeMillis();
        decor.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        decor.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0));
        ShadowLooper.idleMainLooper();
    }

    private static String text(Activity a, int id) {
        return ((TextView) a.findViewById(id)).getText().toString();
    }

    private static <T extends Activity> T start(Class<T> c) {
        T a = Robolectric.buildActivity(c).setup().get();
        ShadowLooper.idleMainLooper();
        return a;
    }

    /** Every view the D-pad can stop on, that the user can see. */
    private static List<View> stops(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return out;
        if (v.isFocusable() && v.isEnabled()) out.add(v);
        if (v instanceof ViewGroup && !(v instanceof ListView)) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) stops(g.getChildAt(i), out);
        }
        return out;
    }

    private static void layout240(Activity a) {
        View d = a.getWindow().getDecorView();
        d.measure(View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
                  View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY));
        d.layout(0, 0, 240, 320);
    }

    @Test public void emptyMainHasSoftBarAndNoTapWording() {
        MainActivity a = start(MainActivity.class);
        assertEquals("Options", text(a, R.id.soft_left));
        assertEquals("", text(a, R.id.soft_center));
        assertEquals("Add", text(a, R.id.soft_right));
        String sub = a.getString(R.string.empty_sub);
        assertFalse(sub, sub.toLowerCase().contains("tap"));
        View window = a.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(window, true);
        long down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_RIGHT, 0));
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT, 0));
        VaultSafetyTest.setWindowFocus(window, false);
        VaultSafetyTest.setWindowFocus(window, true);
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_RIGHT, 0));
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        press(window, KeyEvent.KEYCODE_SOFT_RIGHT);
        Intent next = Shadows.shadowOf(a).getNextStartedActivity();
        assertNotNull("right soft key opens Add", next);
        assertEquals(AddActivity.class.getName(), next.getComponent().getClassName());
    }

    @Test public void firstRunAlsoExposesAddAndOptionsAsNonDpadActions() {
        MainActivity activity = start(MainActivity.class);
        View window = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(window, true);
        View add = activity.findViewById(R.id.soft_right);
        View options = activity.findViewById(R.id.soft_left);
        assertTrue(add.isClickable());
        assertTrue(options.isClickable());
        assertFalse(add.isFocusable());
        assertFalse(options.isFocusable());
        assertEquals(android.widget.Button.class.getName(),
                options.createAccessibilityNodeInfo().getClassName().toString());

        VaultSafetyTest.setWindowFocus(window, false);
        add.performClick();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());

        VaultSafetyTest.setWindowFocus(window, true);
        assertTrue(options.performClick());
        AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(prompt.isShowing());
        assertEquals(activity.getString(R.string.btn_settings), prompt.getListView().getItemAtPosition(0));
        prompt.dismiss();
        ShadowLooper.idleMainLooper();

        VaultSafetyTest.setWindowFocus(window, true);
        assertTrue(add.performClick());
        Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(next);
        assertEquals(AddActivity.class.getName(), next.getComponent().getClassName());
    }

    @Test public void filledPrimaryActionLabelHasContrastInEveryState() {
        Context context = RuntimeEnvironment.getApplication();
        android.content.res.ColorStateList labels = context.getColorStateList(R.color.primary_action_text);
        int enabled = android.R.attr.state_enabled;
        int focused = android.R.attr.state_focused;
        int pressed = android.R.attr.state_pressed;
        int[][] states = {{enabled}, {enabled, focused}, {enabled, pressed}, {-enabled}};
        int[] backgrounds = {R.color.btn_normal, R.color.btn_focused, R.color.btn_pressed, R.color.btn_disabled};
        for (int i = 0; i < backgrounds.length; i++) {
            double a = relativeLuminance(labels.getColorForState(states[i], labels.getDefaultColor()));
            double b = relativeLuminance(context.getColor(backgrounds[i]));
            assertTrue("label contrast at state " + i, (Math.max(a, b) + .05) / (Math.min(a, b) + .05) >= 4.5);
        }
    }

    private static double relativeLuminance(int color) {
        return .2126 * linearChannel(android.graphics.Color.red(color))
                + .7152 * linearChannel(android.graphics.Color.green(color))
                + .0722 * linearChannel(android.graphics.Color.blue(color));
    }

    private static double linearChannel(int value) {
        double c = value / 255.0;
        return c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4);
    }

    // Legacy Robolectric Paint uses the same 41 px metrics for every font size.
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void listShowsAtLeastFourAccountsAndOnlyTheListIsAStop() throws Exception {
        ScreensShotTest.seed(6);
        MainActivity a = start(MainActivity.class);
        layout240(a);
        ListView list = a.findViewById(R.id.totp_list);
        assertTrue("visible rows: " + list.getChildCount(), list.getChildCount() >= 4);
        List<View> s = stops(a.getWindow().getDecorView(), new ArrayList<View>());
        assertEquals("only the list takes D-pad focus on the main screen: " + s, 1, s.size());
        assertSame(list, s.get(0));
        assertEquals("Open", text(a, R.id.soft_center));
    }

    @Test public void accountReloadKeepsTheVisibleSelectionWhenAnEarlierRowIsRemoved() throws Exception {
        ScreensShotTest.seed(4);
        MainActivity activity = start(MainActivity.class);
        View decor = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        Object root = ReflectionHelpers.callInstanceMethod(decor, "getViewRootImpl");
        ReflectionHelpers.callInstanceMethod(root, "ensureTouchModeLocally",
                ClassParameter.from(boolean.class, false));
        layout240(activity);
        ListView accounts = activity.findViewById(R.id.totp_list);
        assertTrue(accounts.requestFocus());
        accounts.setSelectionFromTop(1, 0);
        ReflectionHelpers.callInstanceMethod(accounts, "layoutChildren");
        assertEquals(1, accounts.getSelectedItemPosition());
        assertEquals("Google", ((TextView) accounts.getSelectedView().findViewById(R.id.name)).getText());

        List<TotpEntry> stored = EntryStore.load(activity);
        stored.remove(0);
        EntryStore.save(activity, stored);
        ReflectionHelpers.callInstanceMethod(activity, "reload");
        ReflectionHelpers.callInstanceMethod(accounts, "layoutChildren");

        assertEquals(0, accounts.getSelectedItemPosition());
        assertEquals("Google", ((TextView) accounts.getSelectedView().findViewById(R.id.name)).getText());
    }

    @Test public void unhighlightedOptionsNamesTheFirstVisibleAccountAndKeepsItExplicit() throws Exception {
        ScreensShotTest.seed(3);
        MainActivity activity = start(MainActivity.class);
        layout240(activity);
        View window = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(window, true);
        Object root = ReflectionHelpers.callInstanceMethod(window, "getViewRootImpl");
        ReflectionHelpers.callInstanceMethod(root, "ensureTouchModeLocally",
                ClassParameter.from(boolean.class, true));
        ListView accounts = activity.findViewById(R.id.totp_list);
        ReflectionHelpers.callInstanceMethod(accounts, "layoutChildren");
        assertEquals(ListView.INVALID_POSITION, accounts.getSelectedItemPosition());
        View first = accounts.getChildAt(0);
        assertNotNull(first);
        assertTrue(first.isShown());
        String name = ((TextView) first.findViewById(R.id.name)).getText().toString();

        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("test", "unchanged"));
        activity.showOptions();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals(activity.getString(R.string.opt_copy_named_code, name),
                dialog.getListView().getItemAtPosition(0));
        assertEquals("unchanged", clipboard.getPrimaryClip().getItemAt(0).getText());
        dialog.dismiss();
    }

    @Test public void optionsMenuOpensAndClosesOnLeftSoftKey() throws Exception {
        ScreensShotTest.seed(3);
        MainActivity a = start(MainActivity.class);
        View window = a.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(window, true);
        Object root = ReflectionHelpers.callInstanceMethod(window, "getViewRootImpl");
        ReflectionHelpers.callInstanceMethod(root, "ensureTouchModeLocally",
                ClassParameter.from(boolean.class, false));
        layout240(a);
        ListView accounts = a.findViewById(R.id.totp_list);
        accounts.setSelectionFromTop(0, 0);
        ReflectionHelpers.callInstanceMethod(accounts, "layoutChildren");
        int selected = accounts.getSelectedItemPosition();
        View row = accounts.getChildAt(selected - accounts.getFirstVisiblePosition());
        assertTrue("fixture must select a real, visible account (selected=" + selected
                + ", first=" + accounts.getFirstVisiblePosition() + ", children=" + accounts.getChildCount()
                + ", touch=" + accounts.isInTouchMode() + ", list shown=" + accounts.isShown()
                + ", row shown=" + (row != null && row.isShown()) + ")",
                selected >= 0 && row != null && row.isShown());
        VaultSafetyTest.setWindowFocus(a.getWindow().getDecorView(), true);
        Object prior = ShadowDialog.getLatestDialog();
        long down = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_LEFT, 0));
        assertSame("an orphan left release must not open Options", prior, ShadowDialog.getLatestDialog());
        press(a.getWindow().getDecorView(), KeyEvent.KEYCODE_SOFT_LEFT);
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(d);
        assertTrue(d.isShowing());
        ListView items = d.getListView();
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < items.getAdapter().getCount(); i++) labels.add(String.valueOf(items.getAdapter().getItem(i)));
        assertEquals("[Copy code, Remove, Settings, About]", labels.toString());
        for (int w : new int[] {AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE}) {
            android.widget.Button b = d.getButton(w);
            assertTrue("dialog buttons are soft-key labels, not stops",
                    b == null || b.getVisibility() != View.VISIBLE || !b.isFocusable());
        }
        android.widget.Button back = d.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (back != null && back.getVisibility() == View.VISIBLE) {
            ViewGroup bar = (ViewGroup) back.getParent();
            assertSame("Back label sits over the left soft key", back, bar.getChildAt(0));
        }
        Shots.take(d.getWindow().getDecorView(), "options-dialog");
        press(d.getWindow().getDecorView(), KeyEvent.KEYCODE_SOFT_LEFT);
        assertFalse("left soft key closes the menu", d.isShowing());
    }

    @Test public void heldOkCannotCopyReplacementBeforeItsRowIsDrawn() throws Exception {
        ScreensShotTest.seed(1);
        MainActivity a = start(MainActivity.class);
        View window = a.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(window, true);
        Object root = ReflectionHelpers.callInstanceMethod(window, "getViewRootImpl");
        ReflectionHelpers.callInstanceMethod(root, "ensureTouchModeLocally",
                ClassParameter.from(boolean.class, false));
        layout240(a);
        ListView accounts = a.findViewById(R.id.totp_list);
        accounts.requestFocus();
        accounts.setSelectionFromTop(0, 0);
        ReflectionHelpers.callInstanceMethod(accounts, "layoutChildren");
        assertTrue(accounts.hasFocus());
        assertTrue(a.hasWindowFocus());
        assertEquals("GitHub", ((TextView) accounts.getChildAt(0).findViewById(R.id.name)).getText());

        String replacementSeed = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        EntryStore.save(a, Collections.singletonList(new TotpEntry("Replacement", replacementSeed)));
        // Publish the new accounts but leave ListView's queued bind pending.
        ReflectionHelpers.callInstanceMethod(a, "reload");
        assertEquals(0, accounts.getSelectedItemPosition());
        View stale = accounts.getChildAt(0);
        assertTrue(stale.isShown());
        assertEquals("GitHub", ((TextView) stale.findViewById(R.id.name)).getText());

        ClipboardManager clipboard = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("test", "unchanged"));
        heldOk(accounts, 10);
        assertEquals("a row must not copy an account it does not show", "unchanged",
                clipboard.getPrimaryClip().getItemAt(0).getText());
        accounts.performItemClick(stale, 0, accounts.getItemIdAtPosition(0));
        assertNull("a stale row click must not open the replacement", ShadowDialog.getLatestDialog());

        ReflectionHelpers.callInstanceMethod(accounts, "layoutChildren");
        assertEquals("Replacement", ((TextView) accounts.getChildAt(0).findViewById(R.id.name)).getText());
        heldOk(accounts, 20);
        assertEquals(TotpGenerator.code(replacementSeed), clipboard.getPrimaryClip().getItemAt(0).getText());
    }

    @Test public void removeRequiresAnExplicitSelectionBeforeDelete() throws Exception {
        ScreensShotTest.seed(2);
        MainActivity activity = start(MainActivity.class);
        ReflectionHelpers.callInstanceMethod(activity, "showRemoveDialog");
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        View delete = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        ListView list = dialog.getListView();
        assertTrue(dialog.isShowing());
        assertFalse(delete.isEnabled());
        assertEquals(2, EntryStore.load(activity).size());

        list.performItemClick(new View(activity), 0, list.getItemIdAtPosition(0));
        assertTrue(delete.isEnabled());
        list.performItemClick(new View(activity), 0, list.getItemIdAtPosition(0));
        assertFalse(delete.isEnabled());
        assertEquals(2, EntryStore.load(activity).size());
        dialog.dismiss();
    }

    @Test public void reusedRowHidesCountdownOnlyForUnavailableCodesAndKeepsWholeInitial() {
        Context ctx = RuntimeEnvironment.getApplication();
        String initial = new String(Character.toChars(0x1F321));
        EntryAdapter adapter = new EntryAdapter(ctx, java.util.Arrays.asList(
                new TotpEntry(initial + " Synthetic unavailable", "not a valid seed!"),
                new TotpEntry("Synthetic available", "JBSWY3DPEHPK3PXP")),
                new com.shomer.authenticator.dpad.RowHighlight());
        android.widget.FrameLayout parent = new android.widget.FrameLayout(ctx);
        View row = adapter.getView(0, null, parent);
        TextView avatar = row.findViewById(R.id.avatar);
        TextView code = row.findViewById(R.id.code);
        TextView countdown = row.findViewById(R.id.seconds);
        assertEquals(initial, avatar.getText().toString());
        assertEquals(ctx.getString(R.string.code_unavailable), code.getContentDescription());
        assertEquals(View.INVISIBLE, countdown.getVisibility());
        assertNull(countdown.getContentDescription());

        adapter.getView(1, row, parent);
        assertEquals("S", avatar.getText().toString());
        assertNull(code.getContentDescription());
        assertEquals(View.VISIBLE, countdown.getVisibility());
        assertNotNull(countdown.getContentDescription());
    }

    @Test public void invalidLegacyAccountDoesNotCopyAPlaceholder() throws Exception {
        ScreensShotTest.seed(1);
        EntryStore.save(RuntimeEnvironment.getApplication(),
                Collections.singletonList(new TotpEntry("Legacy label", "not valid!")));
        MainActivity a = start(MainActivity.class);
        View window = a.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(window, true);
        Object root = ReflectionHelpers.callInstanceMethod(window, "getViewRootImpl");
        ReflectionHelpers.callInstanceMethod(root, "ensureTouchModeLocally",
                ClassParameter.from(boolean.class, false));
        layout240(a);
        ListView accounts = a.findViewById(R.id.totp_list);
        accounts.requestFocus();
        accounts.setSelectionFromTop(0, 0);
        ReflectionHelpers.callInstanceMethod(accounts, "layoutChildren");
        assertTrue(accounts.hasFocus());
        assertTrue(a.hasWindowFocus());
        ClipboardManager clipboard = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("test", "unchanged"));

        heldOk(accounts, 10);
        assertEquals("unchanged", clipboard.getPrimaryClip().getItemAt(0).getText());
        assertEquals("Could not generate a code for this account.", ShadowToast.getTextOfLatestToast());

        accounts.performItemClick(accounts.getChildAt(0), 0, accounts.getItemIdAtPosition(0));
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        assertEquals("Could not generate a code for this account.",
                ((TextView) dialog.findViewById(android.R.id.message)).getText());
        assertEquals(View.GONE, dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility());
        assertEquals("Legacy label", EntryStore.load(a).get(0).name);

        // Options must not offer a dead Copy stop for the same malformed visible card.
        dialog.dismiss();
        VaultSafetyTest.setWindowFocus(window, true);
        assertEquals(0, accounts.getSelectedItemPosition());
        assertTrue(accounts.getChildAt(0).isShown());
        press(a.getWindow().getDecorView(), KeyEvent.KEYCODE_SOFT_LEFT);
        AlertDialog options = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(dialog, options);
        assertTrue(options.isShowing());
        List<String> labels = new ArrayList<>();
        ListView items = options.getListView();
        for (int i = 0; i < items.getCount(); i++) labels.add(String.valueOf(items.getItemAtPosition(i)));
        assertEquals(java.util.Arrays.asList(a.getString(R.string.btn_remove),
                a.getString(R.string.btn_settings), a.getString(R.string.btn_about)), labels);
        options.dismiss();
    }

    private static void heldOk(ListView accounts, long down) {
        accounts.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER,
                0, 0, 3, 7, 0, InputDevice.SOURCE_KEYBOARD));
        accounts.dispatchKeyEvent(new KeyEvent(down, down + 500, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER,
                1, 0, 3, 7, KeyEvent.FLAG_LONG_PRESS, InputDevice.SOURCE_KEYBOARD));
        accounts.dispatchKeyEvent(new KeyEvent(down, down + 505, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER,
                0, 0, 3, 7, 0, InputDevice.SOURCE_KEYBOARD));
    }

    public static class DialogClockMain extends MainActivity {
        @Override long codeDialogTimeMillis() {
            return 1_700_000_010_000L + android.os.SystemClock.uptimeMillis();
        }
    }

    @Test public void openCodeDialogRefreshesAfterTheDisplayedCodeExpires() throws Exception {
        ScreensShotTest.seed(1);
        DialogClockMain activity = start(DialogClockMain.class);
        layout240(activity);
        ListView accounts = activity.findViewById(R.id.totp_list);
        accounts.performItemClick(accounts.getChildAt(0), 0, accounts.getItemIdAtPosition(0));
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        TextView message = dialog.findViewById(android.R.id.message);
        String old = message.getText().toString();
        try {
            Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(TotpGenerator.period() + 1L, java.util.concurrent.TimeUnit.SECONDS);
            long now = activity.codeDialogTimeMillis();
            String expected = TotpGenerator.codeAt("JBSWY3DPEHPK3PXP", now);
            assertTrue(dialog.isShowing());
            assertNotEquals(old, message.getText().toString());
            assertEquals("Code: " + expected.substring(0, 3) + " " + expected.substring(3)
                    + "\nExpires in: " + TotpGenerator.secondsRemainingAt(now) + "s", message.getText().toString());
        } finally {
            dialog.dismiss();
        }
    }

    @Test public void listRowCodeAndCountdownUseOneClockSnapshot() {
        Context ctx = RuntimeEnvironment.getApplication();
        String testSeed = "JBSWY3DPEHPK3PXP"; // synthetic fixture
        long boundary = 1_700_000_010_000L;
        int[] reads = {0};
        EntryAdapter adapter = new EntryAdapter(ctx,
                Collections.singletonList(new TotpEntry("Synthetic", testSeed)),
                new com.shomer.authenticator.dpad.RowHighlight()) {
            @Override long displayTimeMillis() {
                return boundary - 1L + reads[0]++;
            }
        };
        android.widget.FrameLayout parent = new android.widget.FrameLayout(ctx);
        View row = adapter.getView(0, null, parent);
        TextView codeView = row.findViewById(R.id.code);
        TextView countdown = row.findViewById(R.id.seconds);
        String before = TotpGenerator.codeAt(testSeed, boundary - 1L);
        assertEquals(before.substring(0, 3) + " " + before.substring(3), codeView.getText());
        assertEquals("1", countdown.getText());
        assertEquals(ctx.getResources().getQuantityString(R.plurals.code_seconds_remaining, 1, 1),
                countdown.getContentDescription());
        assertEquals(1, reads[0]);

        adapter.getView(0, row, parent);
        String after = TotpGenerator.codeAt(testSeed, boundary);
        assertEquals(after.substring(0, 3) + " " + after.substring(3), codeView.getText());
        assertEquals("30", countdown.getText());
        assertEquals(2, reads[0]);
    }

    @Test public void ringArcFollowsSecondsLeft() {
        CountdownRing r = new CountdownRing(RuntimeEnvironment.getApplication());
        r.setRemaining(15, 30);
        assertEquals(0.5f, r.fraction(), 0.001f);
        r.setRemaining(30, 30);
        assertEquals(1f, r.fraction(), 0.001f);
        r.setRemaining(15, 30);
        assertEquals("15", r.getText().toString());
    }

    @Test public void subScreensGoBackOnLeftSoftKeyAndHaveNoBackButtonStop() {
        Class<?>[] cs = {AddActivity.class, SettingsActivity.class, InfoActivity.class};
        for (Class<?> c : cs) {
            @SuppressWarnings("unchecked")
            Activity a = start((Class<Activity>) c);
            assertEquals(c.getSimpleName(), "Back", text(a, R.id.soft_left));
            View back = a.findViewById(R.id.btn_back);
            assertTrue(c.getSimpleName(), back == null || back.getVisibility() != View.VISIBLE);
            VaultSafetyTest.setWindowFocus(a.getWindow().getDecorView(), true);
            long down = android.os.SystemClock.uptimeMillis();
            a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_LEFT, 0));
            assertFalse(c.getSimpleName() + " ignores an orphan release", a.isFinishing());
            a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT, 0));
            a.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_LEFT, 0));
            assertTrue(c.getSimpleName() + " finishes on left soft key", a.isFinishing());
        }
    }

    public static class InfoWithoutBrowser extends InfoActivity {
        int attempts;

        @Override public void startActivity(Intent intent) {
            attempts++;
            throw new android.content.ActivityNotFoundException();
        }
    }

    @Test public void aboutLinkWithoutABrowserExplainsFailureAndKeepsFocus() {
        InfoWithoutBrowser a = start(InfoWithoutBrowser.class);
        View decor = a.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        Object root = ReflectionHelpers.callInstanceMethod(decor, "getViewRootImpl");
        ReflectionHelpers.callInstanceMethod(root, "ensureTouchModeLocally",
                ClassParameter.from(boolean.class, false));
        layout240(a);
        View link = a.findViewById(R.id.btn_repo);
        assertTrue(link.requestFocus());
        assertSame(link, decor.findFocus());

        // Exercise the focused Button's real click listener without assuming Robolectric's
        // window dispatch reproduces Android's default Button handling of the hardware OK key.
        assertTrue(link.performClick());
        ShadowLooper.idleMainLooper();
        assertEquals(1, a.attempts);
        assertEquals(a.getString(R.string.info_link_unavailable), ShadowToast.getTextOfLatestToast());
        assertFalse(a.isFinishing());
        assertSame(link, decor.findFocus());
    }

    public static class AddWithoutImagePicker extends AddActivity {
        int attempts;

        @Override public void startActivityForResult(Intent intent, int requestCode) {
            assertEquals(Intent.ACTION_GET_CONTENT, intent.getAction());
            assertEquals("image/*", intent.getType());
            attempts++;
            throw new android.content.ActivityNotFoundException();
        }
    }

    @Test public void missingImagePickerStaysOnAddAndUnwindsFailedExternalLaunch() {
        AddWithoutImagePicker a = start(AddWithoutImagePicker.class);
        View decor = a.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        Object root = ReflectionHelpers.callInstanceMethod(decor, "getViewRootImpl");
        ReflectionHelpers.callInstanceMethod(root, "ensureTouchModeLocally",
                ClassParameter.from(boolean.class, false));
        layout240(a);

        View picture = a.findViewById(R.id.card_picture);
        assertTrue(picture.requestFocus());
        assertSame(picture, decor.findFocus());
        int pending = ReflectionHelpers.getStaticField(App.class, "sSubIntents");
        assertTrue(picture.performClick());
        ShadowLooper.idleMainLooper();

        assertEquals(1, a.attempts);
        assertEquals(pending, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
        assertEquals(a.getString(R.string.add_picture_unavailable), ShadowToast.getTextOfLatestToast());
        assertSame(picture, decor.findFocus());
        assertFalse(a.isFinishing());
    }

    public static class AddWithoutCameraApp extends AddActivity {
        int attempts;

        @Override public void startActivityForResult(Intent intent, int requestCode) {
            assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, intent.getAction());
            assertNotNull(intent.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT));
            attempts++;
            throw new android.content.ActivityNotFoundException("No camera app");
        }
    }

    @Test public void rawScanWithAnEmptyDraftFillsWithoutSaving() throws Exception {
        AddActivity activity = start(AddActivity.class);
        String scanned = "JBSWY3DPEHPK3PXP"; // synthetic QR fixture text only
        Object prior = ShadowDialog.getLatestDialog();
        ReflectionHelpers.callInstanceMethod(activity, "offerScannedSeed",
                ClassParameter.from(String.class, scanned));
        assertEquals(scanned, text(activity, R.id.edit_seed));
        assertEquals(View.VISIBLE, activity.findViewById(R.id.manual_form).getVisibility());
        assertSame(prior, ShadowDialog.getLatestDialog());
        assertEquals(activity.getString(R.string.add_raw_seed_review), ShadowToast.getTextOfLatestToast());
        assertTrue(EntryStore.load(activity).isEmpty());
    }

    @Test public void rawScanRequiresConfirmationBeforeReplacingTypedDraftButStillDoesNotSave() throws Exception {
        AddActivity activity = start(AddActivity.class);
        assertTrue(activity.findViewById(R.id.card_manual).performClick());
        android.widget.EditText name = activity.findViewById(R.id.edit_name);
        android.widget.EditText seed = activity.findViewById(R.id.edit_seed);
        String original = "MZXW6YTBOI"; // synthetic
        String scanned = "JBSWY3DPEHPK3PXP"; // synthetic
        name.setText("Synthetic draft");
        seed.setText(original);

        ReflectionHelpers.callInstanceMethod(activity, "offerScannedSeed",
                ClassParameter.from(String.class, scanned));
        AlertDialog first = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(first.isShowing());
        assertEquals(activity.getString(R.string.add_replace_seed_message),
                ((TextView) first.findViewById(android.R.id.message)).getText().toString());
        assertEquals(original, seed.getText().toString());
        first.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(original, seed.getText().toString());

        ReflectionHelpers.callInstanceMethod(activity, "offerScannedSeed",
                ClassParameter.from(String.class, scanned));
        AlertDialog second = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(first, second);
        second.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(scanned, seed.getText().toString());
        assertEquals("Synthetic draft", name.getText().toString());
        assertFalse(activity.isFinishing());
        assertTrue(EntryStore.load(activity).isEmpty());
    }

    public static class RecordingCameraAdd extends AddActivity {
        Intent capture;
        int request;
        @Override public void startActivityForResult(Intent intent, int requestCode) {
            capture = intent;
            request = requestCode;
        }
    }

    @Test public void cameraPreparesPrivateOutputAndCleansItAfterCancellation() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication())
                .grantPermissions(android.Manifest.permission.CAMERA);
        RecordingCameraAdd activity = start(RecordingCameraAdd.class);
        int before = ReflectionHelpers.getStaticField(App.class, "sSubIntents");
        try {
            assertTrue(activity.findViewById(R.id.card_camera).performClick());
            java.io.File file = ReflectionHelpers.getField(activity, "pendingPhoto");
            assertTrue("provider needs an existing output", file.isFile());
            assertEquals(activity.getCacheDir(), file.getParentFile());
            assertEquals(0L, file.length());
            assertNotNull(activity.capture.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT));
            assertEquals(Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    activity.capture.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            activity.onActivityResult(999, Activity.RESULT_CANCELED, null);
            assertEquals(before + 1, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
            assertTrue(file.exists());
            activity.onActivityResult(activity.request, Activity.RESULT_CANCELED, null);
            assertFalse(file.exists());
            assertNull(ReflectionHelpers.getField(activity, "pendingPhotoUri"));
            assertEquals(before, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
        } finally {
            ReflectionHelpers.setStaticField(App.class, "sSubIntents", before);
        }
    }

    @Test public void failedCameraLaunchUnwindsOnlyItsOwnedPendingRequest() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication())
                .grantPermissions(android.Manifest.permission.CAMERA);
        AddWithoutCameraApp activity = start(AddWithoutCameraApp.class);
        int before = ReflectionHelpers.getStaticField(App.class, "sSubIntents");
        App.beginSubIntent();
        try {
            assertTrue(activity.findViewById(R.id.card_camera).performClick());
            ShadowLooper.idleMainLooper();
            assertEquals(1, activity.attempts);
            assertEquals(before + 1, (int) ReflectionHelpers.getStaticField(App.class, "sSubIntents"));
            assertNull(ReflectionHelpers.getField(activity, "pendingPhotoUri"));
            assertTrue(ShadowToast.getTextOfLatestToast().contains("Camera not available"));
            assertFalse(activity.isFinishing());
        } finally {
            // Restore test state even on the old failing implementation.
            ReflectionHelpers.setStaticField(App.class, "sSubIntents", before);
        }
    }

    @Test public void scrollStepDoesNotConsumeDirectionWhenTargetRejectsFocus() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        android.widget.ScrollView page = new android.widget.ScrollView(activity);
        page.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        android.widget.LinearLayout rows = new android.widget.LinearLayout(activity);
        rows.setOrientation(android.widget.LinearLayout.VERTICAL);
        View first = new View(activity);
        first.setFocusableInTouchMode(true);
        final boolean[] accept = {false};
        View second = new View(activity) {
            @Override public boolean requestFocus(int direction, android.graphics.Rect previous) {
                return accept[0] && super.requestFocus(direction, previous);
            }
        };
        second.setFocusableInTouchMode(true);
        rows.addView(first, new android.widget.LinearLayout.LayoutParams(200, 40));
        rows.addView(second, new android.widget.LinearLayout.LayoutParams(200, 40));
        page.addView(rows);
        activity.setContentView(page);
        int width = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY);
        page.measure(width, height);
        page.layout(0, 0, 200, 160);
        assertTrue(first.requestFocus());
        assertFalse(page.canScrollVertically(1));
        KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN);
        assertFalse(com.shomer.authenticator.dpad.Dpad.stepScroll(page, down));
        assertSame(first, page.findFocus());
        accept[0] = true;
        assertTrue(com.shomer.authenticator.dpad.Dpad.stepScroll(page, down));
        assertSame(second, page.findFocus());
    }

    @Test public void addManualFormAndSaveLabelSurviveRecreation() {
        org.robolectric.android.controller.ActivityController<AddActivity> controller =
                Robolectric.buildActivity(AddActivity.class).setup();
        AddActivity first = controller.get();
        assertEquals(View.GONE, first.findViewById(R.id.manual_form).getVisibility());
        assertEquals("", text(first, R.id.soft_right));
        assertTrue(first.findViewById(R.id.card_manual).performClick());
        assertEquals(View.VISIBLE, first.findViewById(R.id.manual_form).getVisibility());
        assertEquals(first.getString(R.string.soft_save), text(first, R.id.soft_right));

        controller.recreate();
        AddActivity restored = controller.get();
        assertNotSame(first, restored);
        assertEquals(View.VISIBLE, restored.findViewById(R.id.manual_form).getVisibility());
        assertEquals(restored.getString(R.string.soft_save), text(restored, R.id.soft_right));
    }

    @Test public void manualAddImeNextAndDoneNavigateWithoutInvokingSave() {
        AddActivity activity = start(AddActivity.class);
        View decor = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        layout240(activity);
        assertTrue(activity.findViewById(R.id.card_manual).performClick());
        layout240(activity);
        android.widget.EditText name = activity.findViewById(R.id.edit_name);
        android.widget.EditText seed = activity.findViewById(R.id.edit_seed);
        View save = activity.findViewById(R.id.btn_save);
        int[] saveClicks = {0};
        save.setOnClickListener(v -> saveClicks[0]++);

        assertEquals(EditorInfo.IME_ACTION_NEXT, name.getImeOptions() & EditorInfo.IME_MASK_ACTION);
        assertEquals(EditorInfo.IME_ACTION_DONE, seed.getImeOptions() & EditorInfo.IME_MASK_ACTION);
        assertTrue(name.requestFocus());
        name.onEditorAction(EditorInfo.IME_ACTION_NEXT);
        assertSame(seed, decor.findFocus());
        seed.onEditorAction(EditorInfo.IME_ACTION_DONE);
        assertSame(save, decor.findFocus());
        assertEquals(0, saveClicks[0]);
        assertFalse(activity.isFinishing());
    }

    @Test public void manualAddIgnoresStaleSoftwareActionsAndReturnsPhysicalEnterToItsOwner() {
        AddActivity activity = start(AddActivity.class);
        View decor = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        layout240(activity);
        android.widget.EditText name = activity.findViewById(R.id.edit_name);
        android.widget.EditText seed = activity.findViewById(R.id.edit_seed);
        View save = activity.findViewById(R.id.btn_save);

        assertTrue(activity.handleManualEditorAction(seed, EditorInfo.IME_ACTION_DONE, null));
        assertFalse(save.hasFocus());
        assertTrue(activity.findViewById(R.id.card_manual).performClick());
        layout240(activity);
        assertTrue(name.requestFocus());
        assertTrue(activity.handleManualEditorAction(seed, EditorInfo.IME_ACTION_DONE, null));
        assertSame(name, decor.findFocus());
        assertFalse(activity.handleManualEditorAction(name, EditorInfo.IME_ACTION_NEXT,
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)));
        assertSame(name, decor.findFocus());

        VaultSafetyTest.setWindowFocus(decor, false);
        assertTrue(activity.handleManualEditorAction(name, EditorInfo.IME_ACTION_NEXT, null));
        assertFalse(seed.hasFocus());
        assertFalse(activity.isFinishing());
    }

    @Test public void manualAddRejectsAnIncompleteByteBeforeFinishing() {
        AddActivity activity = start(AddActivity.class);
        View decor = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        layout240(activity);
        assertTrue(activity.findViewById(R.id.card_manual).performClick());
        layout240(activity);
        android.widget.EditText name = activity.findViewById(R.id.edit_name);
        android.widget.EditText seed = activity.findViewById(R.id.edit_seed);
        name.setText("Synthetic empty-byte example");
        seed.setText("A");
        assertTrue(activity.findViewById(R.id.btn_save).performClick());
        assertEquals("Invalid Base32 seed", ShadowToast.getTextOfLatestToast());
        assertSame(seed, decor.findFocus());
        assertFalse(activity.isFinishing());
    }

    @Test public void manualSaveFocusesTheFieldThatNeedsCorrection() {
        AddActivity activity = start(AddActivity.class);
        View decor = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        layout240(activity);
        assertTrue(activity.findViewById(R.id.card_manual).performClick());
        layout240(activity);
        android.widget.EditText name = activity.findViewById(R.id.edit_name);
        android.widget.EditText seed = activity.findViewById(R.id.edit_seed);

        // A release delivered without a down in this window must not submit.
        assertTrue(seed.requestFocus());
        long down = android.os.SystemClock.uptimeMillis();
        assertTrue(activity.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_SOFT_RIGHT, 0)));
        assertSame(seed, decor.findFocus());

        // Save from the seed field with no name. Next D-pad typing belongs in Name.
        assertTrue(seed.requestFocus());
        assertSame(seed, decor.findFocus());
        pressManualSave(activity);
        assertSame(name, decor.findFocus());
        assertEquals("Enter a name", ShadowToast.getTextOfLatestToast());

        // Save with a name and an empty seed. Focus moves to the invalid seed.
        name.setText("Synthetic account");
        pressManualSave(activity);
        assertSame(seed, decor.findFocus());
        assertEquals("Invalid Base32 seed", ShadowToast.getTextOfLatestToast());
        assertFalse(activity.isFinishing());
    }

    private static void pressManualSave(AddActivity activity) {
        long down = Math.max(1, android.os.SystemClock.uptimeMillis());
        activity.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_SOFT_RIGHT, 0));
        activity.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_SOFT_RIGHT, 0));
    }

    @Test public void passwordScreenSoftKeys() {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), PasswordActivity.class);
        i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_SET);
        PasswordActivity a = Robolectric.buildActivity(PasswordActivity.class, i).setup().get();
        assertEquals("Back", text(a, R.id.soft_left));
        assertEquals("Save", text(a, R.id.soft_right));
        layout240(a);
        View decor = a.getWindow().getDecorView();
        View password = a.findViewById(R.id.edit_password);
        VaultSafetyTest.setWindowFocus(decor, true);
        assertTrue(password.requestFocus());
        assertSame(password, decor.findFocus());
        // Robolectric tracks Activity focus separately from real view-tree focus.
        Shadows.shadowOf(a).setCurrentFocus(password);
        assertSame(password, a.getCurrentFocus());
        TextView error = a.findViewById(R.id.error_text);

        // An unpaired release must not submit even when a password field has focus.
        assertNotEquals(View.VISIBLE, error.getVisibility());
        assertTrue(decor.dispatchKeyEvent(passwordOk(10, KeyEvent.ACTION_UP)));
        assertNotEquals(View.VISIBLE, error.getVisibility());

        assertTrue(decor.dispatchKeyEvent(passwordOk(30, KeyEvent.ACTION_DOWN)));
        VaultSafetyTest.setWindowFocus(decor, false);
        VaultSafetyTest.setWindowFocus(decor, true);
        // Keep the same target so only forgetting the old press prevents submission.
        assertTrue(password.requestFocus());
        assertSame(password, decor.findFocus());
        // Robolectric tracks Activity focus separately from real view-tree focus.
        Shadows.shadowOf(a).setCurrentFocus(password);
        assertSame(password, a.getCurrentFocus());
        assertTrue(decor.dispatchKeyEvent(passwordOk(30, KeyEvent.ACTION_UP)));
        assertNotEquals(View.VISIBLE, error.getVisibility());

        // A different physical key cancels OK even if it leaves the focus unchanged.
        assertTrue(decor.dispatchKeyEvent(passwordOk(40, KeyEvent.ACTION_DOWN)));
        decor.dispatchKeyEvent(new KeyEvent(41, 41, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0));
        decor.dispatchKeyEvent(new KeyEvent(41, 42, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, 0));
        assertSame(password, decor.findFocus());
        assertTrue(decor.dispatchKeyEvent(passwordOk(40, KeyEvent.ACTION_UP)));
        assertNotEquals(View.VISIBLE, error.getVisibility());

        // A complete OK gesture still submits and validates empty fields.
        assertTrue(decor.dispatchKeyEvent(passwordOk(50, KeyEvent.ACTION_DOWN)));
        assertTrue(decor.dispatchKeyEvent(passwordOk(50, KeyEvent.ACTION_UP)));
        assertFalse(a.isFinishing());
        assertTrue(text(a, R.id.error_text).length() > 0);

        // So does the right soft key, under its label.
        error.setText("");
        press(decor, KeyEvent.KEYCODE_SOFT_RIGHT);
        assertTrue(text(a, R.id.error_text).length() > 0);
        assertFalse(a.isFinishing());
        long left = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(left, left, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SOFT_LEFT, 0));
        assertFalse(a.isFinishing());
        press(decor, KeyEvent.KEYCODE_SOFT_LEFT);
        assertTrue(a.isFinishing());
    }
    @Test public void settingsBackLabelOffersAccessibleClickWithoutExtraDpadFocus() {
        SettingsActivity activity = start(SettingsActivity.class);
        layout240(activity);
        View decor = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        View back = activity.findViewById(R.id.soft_left);
        android.view.accessibility.AccessibilityNodeInfo info = back.createAccessibilityNodeInfo();
        assertEquals("android.widget.Button", info.getClassName());
        assertTrue((info.getActions() & android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) != 0);
        assertFalse(back.isFocusable());
        assertTrue(back.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
        assertTrue(activity.isFinishing());
    }

    @Test public void aboutBackLabelOnlyActsInItsActiveWindow() {
        InfoActivity activity = start(InfoActivity.class);
        layout240(activity);
        View decor = activity.getWindow().getDecorView();
        View back = activity.findViewById(R.id.soft_left);
        VaultSafetyTest.setWindowFocus(decor, false);
        assertTrue(back.performClick());
        assertFalse(activity.isFinishing());
        VaultSafetyTest.setWindowFocus(decor, true);
        assertTrue(back.performClick());
        assertTrue(activity.isFinishing());
    }

    @Test public void visiblePasswordSubmitIsAccessibleWithoutBecomingADpadStop() {
        PasswordActivity activity = start(PasswordActivity.class);
        layout240(activity);
        VaultSafetyTest.setWindowFocus(activity.getWindow().getDecorView(), true);
        View action = activity.findViewById(R.id.soft_right);
        View editor = activity.findViewById(R.id.edit_password);
        View error = activity.findViewById(R.id.error_text);
        android.view.accessibility.AccessibilityNodeInfo info = action.createAccessibilityNodeInfo();

        assertEquals("android.widget.Button", info.getClassName());
        assertTrue(info.isClickable());
        assertTrue((info.getActions() & android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) != 0);
        assertFalse(action.isFocusable());
        assertEquals(View.GONE, activity.findViewById(R.id.btn_unlock).getVisibility());
        assertTrue(action.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
        assertEquals(View.VISIBLE, error.getVisibility());
        assertTrue(editor.hasFocus());
        assertFalse(activity.isFinishing());
    }

    @Test public void visiblePasswordSubmitCannotActWithoutWindowFocus() {
        PasswordActivity activity = start(PasswordActivity.class);
        layout240(activity);
        VaultSafetyTest.setWindowFocus(activity.getWindow().getDecorView(), false);
        View error = activity.findViewById(R.id.error_text);
        activity.findViewById(R.id.soft_right).performClick();
        assertNotEquals(View.VISIBLE, error.getVisibility());
        assertFalse(activity.isFinishing());
    }

    @Test public void passwordSetImeNextMovesFocusAndDoneUsesNormalValidation() {
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), PasswordActivity.class);
        intent.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_SET);
        PasswordActivity activity = Robolectric.buildActivity(PasswordActivity.class, intent).setup().get();
        layout240(activity);
        View decor = activity.getWindow().getDecorView();
        VaultSafetyTest.setWindowFocus(decor, true);
        android.widget.EditText first = activity.findViewById(R.id.edit_password);
        android.widget.EditText confirmation = activity.findViewById(R.id.edit_password_confirm);
        View error = activity.findViewById(R.id.error_text);
        assertTrue(first.requestFocus());
        assertEquals(EditorInfo.IME_ACTION_NEXT, first.getImeOptions() & EditorInfo.IME_MASK_ACTION);
        assertEquals(EditorInfo.IME_ACTION_DONE, confirmation.getImeOptions() & EditorInfo.IME_MASK_ACTION);

        first.setText("synthetic-fixture");
        first.onEditorAction(EditorInfo.IME_ACTION_NEXT);
        assertSame(confirmation, decor.findFocus());
        assertNotEquals(View.VISIBLE, error.getVisibility());
        confirmation.onEditorAction(EditorInfo.IME_ACTION_DONE);
        assertEquals(View.VISIBLE, error.getVisibility());
        assertFalse(activity.isFinishing());
        assertFalse(EntryStore.hasActivePassword());
    }

    @Test public void passwordUnlockImeDoneRequiresFocusedWindowAndStillUnlocksSyntheticVault() throws Exception {
        ScreensShotTest.seed(1);
        EntryStore.clearActivePassword();
        PasswordActivity activity = start(PasswordActivity.class);
        layout240(activity);
        View decor = activity.getWindow().getDecorView();
        android.widget.EditText field = activity.findViewById(R.id.edit_password);
        assertTrue(field.requestFocus());
        field.setText("test1234"); // fixture-only password from ScreensShotTest.seed
        assertEquals(EditorInfo.IME_ACTION_DONE, field.getImeOptions() & EditorInfo.IME_MASK_ACTION);

        VaultSafetyTest.setWindowFocus(decor, false);
        field.onEditorAction(EditorInfo.IME_ACTION_DONE);
        assertFalse(activity.isFinishing());
        assertFalse(EntryStore.hasActivePassword());

        VaultSafetyTest.setWindowFocus(decor, true);
        assertTrue(field.requestFocus());
        java.util.concurrent.Executor worker = PasswordActivity.vaultWorker;
        PasswordActivity.vaultWorker = Runnable::run; // run the key derivation inline
        try {
            field.onEditorAction(EditorInfo.IME_ACTION_DONE);
        } finally {
            PasswordActivity.vaultWorker = worker;
        }
        assertEquals(Activity.RESULT_OK, Shadows.shadowOf(activity).getResultCode());
        assertTrue(activity.isFinishing());
        assertTrue(EntryStore.hasActivePassword());
    }

    @Test public void passwordValidationFocusesTheFieldToCorrect() {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), PasswordActivity.class);
        i.putExtra(PasswordActivity.EXTRA_MODE, PasswordActivity.MODE_SET);
        PasswordActivity a = Robolectric.buildActivity(PasswordActivity.class, i).setup().get();
        layout240(a);
        View decor = a.getWindow().getDecorView();
        android.widget.EditText first = a.findViewById(R.id.edit_password);
        android.widget.EditText confirm = a.findViewById(R.id.edit_password_confirm);
        View submit = a.findViewById(R.id.btn_unlock);

        assertTrue(confirm.requestFocus());
        submit.performClick();
        assertSame(first, decor.findFocus());

        first.setText("synthetic-test-only");
        submit.performClick();
        assertSame(confirm, decor.findFocus());
        assertFalse(a.isFinishing());
    }

    private static KeyEvent passwordOk(long down, int action) {
        return new KeyEvent(down, down + (action == KeyEvent.ACTION_UP ? 10 : 0), action,
                KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 3, 7, 0, InputDevice.SOURCE_KEYBOARD);
    }
}
