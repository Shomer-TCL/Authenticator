package com.shomer.authenticator.dpad;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;

import com.shomer.authenticator.R;

/**
 * The soft-key bar at the bottom of each screen, and the keys behind it.
 * The left and right soft keys (and Menu) act on key release; the bar shows
 * what each will do, so no screen needs a hint line or extra on-screen buttons.
 */
public final class SoftKeys {

    private SoftKeys() {}

    public static boolean isLeft(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_SOFT_LEFT;
    }

    public static boolean isRight(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_SOFT_RIGHT || keyCode == KeyEvent.KEYCODE_MENU;
    }

    /** Sets the three labels (0 = blank). */
    public static void label(Activity a, int left, int center, int right) {
        set((TextView) a.findViewById(R.id.soft_left), left);
        set((TextView) a.findViewById(R.id.soft_center), center);
        set((TextView) a.findViewById(R.id.soft_right), right);
    }

    /** Do not bring up the large touchscreen keyboard on cold keypad-editor entry.
     * This is called once; a deliberate later tap can still summon the IME. */
    public static void hideInitialKeyboard(Activity activity) {
        android.view.inputmethod.InputMethodManager ime = (android.view.inputmethod.InputMethodManager)
                activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (ime != null) {
            View decor = activity.getWindow().getDecorView();
            ime.hideSoftInputFromWindow(decor.getWindowToken(), 0);
        }
    }

    /** Back is independently selectable as well as being a physical softkey. */
    public static void exposeBackLabel(Activity activity) {
        exposeAction(activity, R.id.soft_left, activity::finish);
    }

    /** Attach a visible, focusable action to an existing fixed footer label. */
    public static void exposeAction(Activity activity, int id, Runnable action) {
        TextView label = activity.findViewById(id);
        ViewGroup.LayoutParams size = label.getLayoutParams();
        size.height = ViewGroup.LayoutParams.MATCH_PARENT;
        label.setLayoutParams(size);
        label.setGravity((label.getGravity() & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL);
        label.setBackgroundResource(R.drawable.dialog_softkey_bg);
        label.setPadding(dp(activity, 3), 0, dp(activity, 3), 0);
        label.setOnClickListener(view -> {
            if (view.isShown() && view.hasWindowFocus() && view.isClickable()
                    && !activity.isFinishing()) action.run();
        });
        label.setTag(R.id.soft_action_registered, Boolean.TRUE);
        label.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (host.isClickable()) info.setClassName(Button.class.getName());
            }
        });
        actionAvailable(label, label.length() > 0);
        View left = activity.findViewById(R.id.soft_left);
        View right = activity.findViewById(R.id.soft_right);
        left.setNextFocusRightId(R.id.soft_right);
        right.setNextFocusLeftId(R.id.soft_left);
    }

    public static void actionAvailable(View label, boolean available) {
        label.setClickable(available);
        label.setFocusable(available);
        label.setImportantForAccessibility(available
                ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private static void set(TextView v, int res) {
        if (v == null) return;
        if (res == 0) v.setText(""); else v.setText(res);
        if (Boolean.TRUE.equals(v.getTag(R.id.soft_action_registered)))
            actionAvailable(v, res != 0);
    }

    /**
     * Runs left/right on the soft keys' release; their presses are claimed too
     * so nothing else reacts. Returns true when the event was a soft key.
     */
    public static boolean handle(KeyEvent event, Runnable left, Runnable right) {
        int k = event.getKeyCode();
        Runnable r;
        if (isLeft(k)) r = left; else if (isRight(k)) r = right; else return false;
        if (r == null) return k != KeyEvent.KEYCODE_MENU;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) r.run();
        return true;
    }

    /**
     * Lets the soft keys work an AlertDialog: left = its negative button
     * (or close), right = its positive button. Call after show().
     */
    public static AlertDialog wire(final AlertDialog d) {
        final View decor = d.getWindow().getDecorView();
        final DialogPress press = new DialogPress();
        decor.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
            if (!focused) press.clear();
        });
        d.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override public boolean onKey(DialogInterface di, int keyCode, KeyEvent e) {
                if (!isLeft(keyCode) && !isRight(keyCode)) {
                    if (e.getAction() == KeyEvent.ACTION_DOWN) press.clear();
                    android.widget.ListView list = d.getListView();
                    if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                            && e.getAction() == KeyEvent.ACTION_DOWN && list != null
                            && list.hasFocus() && list.getCount() > 0
                            && list.getSelectedItemPosition() == list.getCount() - 1) {
                        Button back = d.getButton(DialogInterface.BUTTON_NEGATIVE);
                        if (back != null && back.isShown() && back.isEnabled()
                                && back.requestFocus()) return true;
                    }
                    return false;
                }
                if (!d.isShowing() || !decor.hasWindowFocus()) {
                    press.clear();
                    return true;
                }
                if (!press.release(e)) return true;
                Button b = d.getButton(isLeft(keyCode)
                        ? DialogInterface.BUTTON_NEGATIVE : DialogInterface.BUTTON_POSITIVE);
                if (b != null && b.getVisibility() == View.VISIBLE && b.isEnabled()) {
                    b.performClick();
                } else if (isLeft(keyCode)) {
                    d.cancel();
                }
                return true;
            }
        });
        installDialogBar(d);
        return d;
    }

    /**
     * Keep the real AlertDialog action objects (including their original IDs,
     * handlers and disabled state). Give them a full-width Shomer softkey bar
     * at the bottom of the modal window, rather than floating in its message
     * panel. A native button handles D-pad OK itself; SoftKeys only owns L/R.
     */
    private static void installDialogBar(AlertDialog d) {
        Window window = d.getWindow();
        Context c = d.getContext();
        Button neg = d.getButton(DialogInterface.BUTTON_NEGATIVE);
        Button pos = d.getButton(DialogInterface.BUTTON_POSITIVE);
        Button neutral = d.getButton(DialogInterface.BUTTON_NEUTRAL);
        View oldFocus = window.getDecorView().findFocus();
        ViewGroup content = window.findViewById(android.R.id.content);

        // AOSP AlertDialog content is a single panel, while the ButtonBarLayout
        // inside it contains the original buttons. Keep all the native message,
        // list and custom content (including scrolling, validation and selection).
        // No new click listeners replace those on the real action objects.
        if (content != null && content.getChildCount() == 1) {
            View originalPanel = content.getChildAt(0);
            LinearLayout container = new LinearLayout(c);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setBackgroundColor(c.getColor(R.color.bg_page));
            LinearLayout footer = new LinearLayout(c);
            footer.setId(R.id.dialog_softkey_bar);
            footer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            footer.setBackgroundColor(c.getColor(R.color.bg_header));
            footer.setPadding(dp(c, 3), 0, dp(c, 3), 0);

            // Remove the original native button panel from the measuring layout.
            // Only hide its own container after removing the buttons.
            int panelId = c.getResources().getIdentifier("buttonPanel", "id", "android");
            View originalButtons = panelId == 0 ? null : originalPanel.findViewById(panelId);
            for (Button action : new Button[]{neg, neutral, pos}) {
                if (action != null && action.getParent() instanceof ViewGroup)
                    ((ViewGroup) action.getParent()).removeView(action);
            }
            if (originalButtons != null) originalButtons.setVisibility(View.GONE);
            content.removeView(originalPanel);
            container.addView(originalPanel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            appendAction(c, footer, neg, Gravity.START, 2);
            if (neutral != null && neutral.getVisibility() == View.VISIBLE) {
                appendAction(c, footer, neutral, Gravity.CENTER, 2);
            } else {
                TextView hint = new TextView(c);
                hint.setId(R.id.dialog_soft_center);
                hint.setText(R.string.dialog_ok_hint);
                hint.setGravity(Gravity.CENTER);
                hint.setTextColor(c.getColor(R.color.accent));
                hint.setTypeface(null, Typeface.BOLD);
                hint.setTextSize(13);
                hint.setFocusable(false);
                footer.addView(hint, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.MATCH_PARENT, 1));
            }
            appendAction(c, footer, pos, Gravity.END, 2);
            container.addView(footer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 32)));
            content.addView(container, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            window.setBackgroundDrawable(new ColorDrawable(c.getColor(R.color.bg_page)));
            window.getDecorView().setPadding(0, 0, 0, 0);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.setGravity(Gravity.BOTTOM);
            // A keypad editor may focus a field programmatically without
            // summoning a touchscreen keyboard over this compact footer.
            // Explicitly tapping a text field can still open the IME.
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

            // Arrows navigate explicitly between the actual footer actions.
            // Vertical search remains native so lists and custom fields can
            // retain their focus and scroll. Never default a destructive
            // confirmation to its positive action.
            if (neg != null && pos != null && neg.getVisibility() == View.VISIBLE
                    && pos.getVisibility() == View.VISIBLE) {
                neg.setNextFocusRightId(neutral != null && neutral.getVisibility() == View.VISIBLE
                        ? neutral.getId() : pos.getId());
                pos.setNextFocusLeftId(neutral != null && neutral.getVisibility() == View.VISIBLE
                        ? neutral.getId() : neg.getId());
                if (neutral != null && neutral.getVisibility() == View.VISIBLE) {
                    neutral.setNextFocusLeftId(neg.getId());
                    neutral.setNextFocusRightId(pos.getId());
                }
            }
            if (d.getListView() != null) {
                d.getListView().requestFocus();
            } else if (oldFocus instanceof android.widget.EditText && oldFocus.isShown()) {
                oldFocus.requestFocus();
            } else if (neg != null && neg.getVisibility() == View.VISIBLE && neg.isEnabled()) {
                neg.requestFocus();
            } else if (pos != null && pos.getVisibility() == View.VISIBLE && pos.isEnabled()) {
                pos.requestFocus();
            }
        } else {
            // OEMs with different content hierarchy still get readable,
            // focusable real buttons, rather than a lost action.
            for (Button action : new Button[]{neg, neutral, pos}) {
                if (action != null && action.getVisibility() == View.VISIBLE)
                    styleDialogAction(c, action, Gravity.CENTER);
            }
        }
        com.shomer.authenticator.TclMenuBar.guardDialog(window);
    }

    private static void appendAction(Context c, LinearLayout footer, Button b, int gravity, float weight) {
        if (b == null || b.getVisibility() != View.VISIBLE) {
            View spacer = new View(c);
            footer.addView(spacer, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, weight));
            return;
        }
        styleDialogAction(c, b, gravity);
        footer.addView(b, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight));
    }

    private static void styleDialogAction(Context c, Button b, int gravity) {
        b.setAllCaps(false);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(c, 5), 0, dp(c, 5), 0);
        b.setGravity(gravity | Gravity.CENTER_VERTICAL);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setTextSize(13);
        b.setTypeface(null, Typeface.BOLD);
        b.setBackgroundTintList(null);
        b.setBackgroundResource(R.drawable.dialog_softkey_bg);
        b.setTextColor(new ColorStateList(new int[][]{
                new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{c.getColor(R.color.text_hint), c.getColor(R.color.text_primary)}));
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
    }

    private static int dp(Context context, float value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    /** Back-only screens ignore a release inherited from a different window. */
    public static final class BackPress {
        private final DialogPress press = new DialogPress();
        public void clear() { press.clear(); }

        public boolean handle(KeyEvent event, boolean focused, Runnable back) {
            if (!isLeft(event.getKeyCode())) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) clear();
                return event.getKeyCode() == KeyEvent.KEYCODE_SOFT_RIGHT;
            }
            if (!focused) {
                clear();
            } else if (press.release(event)) {
                back.run();
            }
            return true;
        }
    }

    /** A dialog only accepts a release that started in that same focused window. */
    private static final class DialogPress {
        private boolean armed;
        private int key, device, scan, source;
        private long down;

        void clear() { armed = false; }

        boolean release(KeyEvent e) {
            if (e.isCanceled()) {
                clear();
                return false;
            }
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                armed = true;
                key = e.getKeyCode();
                device = e.getDeviceId();
                scan = e.getScanCode();
                source = e.getSource();
                down = e.getDownTime();
                return false;
            }
            if (e.getAction() != KeyEvent.ACTION_UP) return false;
            boolean matches = armed && key == e.getKeyCode() && device == e.getDeviceId() &&
                    scan == e.getScanCode() && source == e.getSource() && down == e.getDownTime();
            clear();
            return matches;
        }
    }

}
