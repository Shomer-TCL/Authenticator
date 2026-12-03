package com.shomer.authenticator.dpad;

import android.view.View;
import android.widget.AdapterView;
import android.widget.ListView;

/**
 * Keeps track of the list's current row so the row can paint its own
 * highlight (as its "activated" state) instead of the list selector drawn
 * beneath or over opaque rows. Adapters call isSelected() in getView and
 * set the row's activated state from it.
 */
public final class RowHighlight {

    private int selected = AdapterView.INVALID_POSITION;

    public boolean isSelected(int position) {
        return position == selected;
    }

    public int getSelected() {
        return selected;
    }

    /** Follows the list's own selection; the highlight shows only while the list has focus. */
    public void attach(final ListView list) {
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                track(list, list.hasFocus() ? position : AdapterView.INVALID_POSITION);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                track(list, AdapterView.INVALID_POSITION);
            }
        });
        list.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                track(list, hasFocus ? list.getSelectedItemPosition() : AdapterView.INVALID_POSITION);
            }
        });
    }

    /** Records the row and repaints only the rows on screen (no new layout pass). */
    private void track(ListView list, int position) {
        selected = position;
        int first = list.getFirstVisiblePosition();
        for (int i = 0; i < list.getChildCount(); i++) {
            list.getChildAt(i).setActivated(isSelected(first + i));
        }
    }
}
