package com.shomer.authenticator.dpad;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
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

    /** For plain Back-only screens, offer the visible label without adding a D-pad focus stop. */
    public static void exposeBackLabel(Activity activity) {
        TextView label = activity.findViewById(R.id.soft_left);
        ViewGroup.LayoutParams size = label.getLayoutParams();
        size.height = ViewGroup.LayoutParams.MATCH_PARENT;
        label.setLayoutParams(size);
        label.setGravity((label.getGravity() & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL);
        label.setOnClickListener(view -> {
            if (view.isShown() && view.hasWindowFocus() && !activity.isFinishing()) activity.finish();
        });
        label.setFocusable(false);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        label.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
    }

    private static void set(TextView v, int res) {
        if (v == null) return;
        if (res == 0) v.setText(""); else v.setText(res);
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
        // The dialog's buttons stay on screen as the soft-key labels (left = negative,
        // right = positive); they are not D-pad stops, so the list or field keeps focus.
        for (int w : new int[] {DialogInterface.BUTTON_NEGATIVE,
                DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEUTRAL}) {
            Button b = d.getButton(w);
            if (b != null) { b.setFocusable(false); b.setAllCaps(false); }
        }
        // Material puts the negative button on the right, beside the positive one; move it to
        // the far left so each label sits above the soft key that fires it.
        Button neg = d.getButton(DialogInterface.BUTTON_NEGATIVE);
        if (neg != null && neg.getParent() instanceof android.view.ViewGroup) {
            android.view.ViewGroup bar = (android.view.ViewGroup) neg.getParent();
            bar.removeView(neg);
            bar.addView(neg, 0);
        }
        return d;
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
