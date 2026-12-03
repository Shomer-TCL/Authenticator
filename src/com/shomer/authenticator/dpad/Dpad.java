package com.shomer.authenticator.dpad;

import android.graphics.Rect;
import android.text.InputType;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.ScrollView;

/** Key helpers for driving the app with the flip phone's d-pad. */
public final class Dpad {

    /** How far one Up/Down press moves a page with nothing to focus. */
    private static final int SCROLL_STEP_DP = 60;

    private Dpad() {}

    /** Every key the phone may send for the centre (OK) button. */
    public static boolean isOk(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
            || keyCode == KeyEvent.KEYCODE_ENTER
            || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private static boolean isUpDown(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN;
    }

    /**
     * Up/Down on a focused list: move exactly one enabled row. A target row
     * already fully on screen stays where it is; one that is not is brought in
     * at the edge it comes from. Returns false at either end so focus can
     * leave the list the normal way.
     */
    public static boolean stepList(ListView list, KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (!isUpDown(keyCode) || event.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (list.getVisibility() != View.VISIBLE || !list.hasFocus()) return false;
        ListAdapter adapter = list.getAdapter();
        int current = list.getSelectedItemPosition();
        if (adapter == null || current < 0) return false;

        int dir = keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
        int count = adapter.getCount();
        int target = current + dir;
        while (target >= 0 && target < count && !adapter.isEnabled(target)) target += dir;
        if (target < 0 || target >= count) return false;

        // setSelectionFromTop counts from inside the top padding, so take the
        // padding off every offset or the list creeps a little each press.
        int top = list.getPaddingTop();
        int bottom = list.getHeight() - list.getPaddingBottom();
        View row = list.getChildAt(target - list.getFirstVisiblePosition());
        int offset;
        if (row != null && row.getTop() >= top && row.getBottom() <= bottom) {
            offset = row.getTop() - top;
        } else if (dir > 0) {
            View sized = row != null ? row : list.getChildAt(list.getChildCount() - 1);
            int height = sized == null ? 0 : sized.getHeight();
            offset = bottom - height - top;
        } else {
            offset = 0;
        }
        list.setSelectionFromTop(target, offset);
        return true;
    }

    /**
     * Up/Down on a scrolling page: go to the next focusable view only if it
     * is on screen or within one step of it; otherwise scroll one fixed step.
     * If the focused view scrolls out of sight, focus falls back to a visible
     * view (or the page itself) so OK never acts on something unseen.
     * Returns false when focus is outside the page, or when the page cannot
     * move that way and has nothing more to focus (focus may then leave it).
     */
    public static boolean stepScroll(ScrollView scroll, KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (!isUpDown(keyCode) || event.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (!scroll.hasFocus()) return false;
        View focus = scroll.findFocus();
        if (focus instanceof EditText
                && (((EditText) focus).getInputType() & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) {
            return false; // a multi-line field moves its own cursor between lines
        }

        boolean down = keyCode == KeyEvent.KEYCODE_DPAD_DOWN;
        int direction = down ? View.FOCUS_DOWN : View.FOCUS_UP;
        int step = Math.round(SCROLL_STEP_DP * scroll.getResources().getDisplayMetrics().density);
        int viewTop = scroll.getScrollY();
        int viewBottom = viewTop + scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom();

        FocusFinder finder = FocusFinder.getInstance();
        View next;
        if (focus != null && focus != scroll) {
            next = finder.findNextFocus(scroll, focus, direction);
        } else {
            // Nothing inside is focused: search from the edge of what is shown.
            int edge = down ? viewTop - 1 : viewBottom + 1;
            next = finder.findNextFocusFromRect(scroll,
                new Rect(0, edge, scroll.getWidth(), edge), direction);
        }
        if (next != null) {
            Rect r = new Rect();
            next.getDrawingRect(r);
            scroll.offsetDescendantRectToMyCoords(next, r);
            boolean near = down ? r.top <= viewBottom + step : r.bottom >= viewTop - step;
            if (near) {
                next.requestFocus(direction);
                return true;
            }
        }

        if (!scroll.canScrollVertically(down ? 1 : -1)) {
            if (next == null) return false;
            next.requestFocus(direction);
            return true;
        }
        scroll.scrollBy(0, down ? step : -step);

        if (focus != null && focus != scroll) {
            Rect r = new Rect();
            focus.getDrawingRect(r);
            scroll.offsetDescendantRectToMyCoords(focus, r);
            int top = scroll.getScrollY();
            int bottom = top + scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom();
            if (r.bottom <= top || r.top >= bottom) {
                // ScrollView hands focus to a visible child first, else keeps it itself.
                scroll.setFocusable(true);
                scroll.requestFocus();
            }
        }
        return true;
    }
}
