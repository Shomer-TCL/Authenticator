package com.shomer.authenticator;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.ListView;

import com.shomer.authenticator.dpad.RowHighlight;

import java.util.List;
import java.util.Locale;

public class EntryAdapter extends ArrayAdapter<TotpEntry> {

    private final RowHighlight highlight;

    public EntryAdapter(Context ctx, List<TotpEntry> entries, RowHighlight highlight) {
        super(ctx, 0, entries);
        this.highlight = highlight;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder h;
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext())
                .inflate(R.layout.item_totp, parent, false);
            h = new ViewHolder();
            h.avatar  = convertView.findViewById(R.id.avatar);
            h.name    = convertView.findViewById(R.id.name);
            h.code    = convertView.findViewById(R.id.code);
            h.seconds = convertView.findViewById(R.id.seconds);
            convertView.setTag(h);
        } else {
            h = (ViewHolder) convertView.getTag();
        }

        // The current row paints itself (row_bg / row_text react to "activated").
        convertView.setActivated(highlight.isSelected(position));

        TotpEntry e = getItem(position);
        h.boundEntry = e;
        if (e == null) return convertView;

        String displayName = e.name == null ? "?" : e.name;
        h.name.setText(displayName);
        h.avatar.setText(AccountBadge.firstLetter(displayName, Locale.getDefault()));

        refreshCode(h, e, displayTimeMillis());
        return convertView;
    }

    /** The timer updates exact currently bound cells in place; it must not
     * invalidate ListView's native selection/pressed row every second. */
    void refreshVisible(ListView list, long now) {
        int first = list.getFirstVisiblePosition();
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            Object tag = row == null ? null : row.getTag();
            int position = first + i;
            if (!(tag instanceof ViewHolder) || position < 0 || position >= getCount()) continue;
            ViewHolder h = (ViewHolder) tag;
            TotpEntry e = getItem(position);
            if (e != null && h.boundEntry == e) refreshCode(h, e, now);
        }
    }

    private void refreshCode(ViewHolder h, TotpEntry e, long now) {
        // Format code as "123 456".
        String c = TotpGenerator.codeAt(e, now);
        boolean available = TotpGenerator.isGeneratedCode(c);
        if (available) c = TotpGenerator.format(c);
        h.code.setText(c);
        h.code.setContentDescription(available ? null : getContext().getString(R.string.code_unavailable));

        h.seconds.setVisibility(available && !e.isHotp() ? View.VISIBLE : View.INVISIBLE);
        if (!available || e.isHotp()) {
            h.seconds.setContentDescription(null);
            return;
        }

        int rem = TotpGenerator.secondsRemainingAt(e, now);
        h.seconds.setRemaining(rem, e.period);
        h.seconds.setContentDescription(getContext().getResources()
                .getQuantityString(R.plurals.code_seconds_remaining, rem, rem));
        if (rem <= 5) {
            h.seconds.setTextColor(getContext().getColorStateList(R.color.row_warn));
        } else {
            h.seconds.setTextColor(getContext().getColorStateList(R.color.row_text));
        }

    }

    long displayTimeMillis() { return System.currentTimeMillis(); }

    /** The account actually drawn in this row, independent of queued adapter updates. */
    static TotpEntry boundEntry(View row) {
        Object tag = row == null ? null : row.getTag();
        return tag instanceof ViewHolder ? ((ViewHolder) tag).boundEntry : null;
    }

    static class ViewHolder {
        TotpEntry boundEntry;
        TextView avatar;
        TextView name;
        TextView code;
        CountdownRing seconds;
    }
}
