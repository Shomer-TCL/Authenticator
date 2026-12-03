package com.shomer.authenticator.dpad;

import android.view.KeyEvent;

/**
 * OK pressed and released = click; OK held = the row's second action.
 * Every OK down is claimed so the platform's own long press never fires as
 * well, and the release after a hold is swallowed so it does not also click.
 */
public final class OkHold {

    private boolean held;

    /** Feed key events here; returns true when the event was an OK key (always consumed). */
    public boolean onKey(KeyEvent event, Runnable click, Runnable hold) {
        if (!Dpad.isOk(event.getKeyCode())) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                held = false;
            } else if (!held) {
                held = true;
                hold.run();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (held) {
                held = false;
            } else if (!event.isCanceled()) {
                click.run();
            }
        }
        return true;
    }
}
