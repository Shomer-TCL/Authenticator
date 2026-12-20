package com.shomer.authenticator;

/** One OK gesture can act only on the same visible card and exact key that owned its down event. */
final class AccountPress<T> {
    private T target;
    private int key, device, scan, source;
    private long down;
    private boolean held;

    void arm(T card, int key, int device, int scan, int source, long down, boolean canceled) {
        reset();
        if (canceled || card == null || down <= 0) return;
        this.target = card;
        this.key = key;
        this.device = device;
        this.scan = scan;
        this.source = source;
        this.down = down;
    }

    boolean hold(T card, int key, int device, int scan, int source, long down, boolean canceled) {
        if (!owns(key, device, scan, source, down)) return false;
        if (canceled || target != card) {
            reset();
            return false;
        }
        if (held) return false;
        held = true;
        return true;
    }

    boolean release(T card, int key, int device, int scan, int source, long down, boolean canceled) {
        if (!owns(key, device, scan, source, down)) return false;
        boolean open = !canceled && !held && target == card;
        reset();
        return open;
    }

    void reset() {
        target = null;
        held = false;
    }

    private boolean owns(int key, int device, int scan, int source, long down) {
        return target != null && this.key == key && this.device == device &&
                this.scan == scan && this.source == source && this.down == down;
    }
}
