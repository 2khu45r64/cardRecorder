package com.yangda.cardrecorder;

/** Only an explicit tap may request sharing. Returning from Settings just updates the UI. */
final class CaptureStart {
    enum Action { WAIT, CHECK_PERMISSION, RESTORE, REQUEST_SHARING }
    private boolean pending;

    CaptureStart(boolean pending) {
        this.pending = pending;
    }

    boolean pending() { return pending; }

    Action next(boolean allowed, boolean active) {
        if (pending) return Action.WAIT;
        if (!allowed) return Action.CHECK_PERMISSION;
        return active ? Action.RESTORE : Action.REQUEST_SHARING;
    }

    Action tap(boolean allowed, boolean active) {
        Action action = next(allowed,active);
        if (action == Action.REQUEST_SHARING) pending = true;
        return action;
    }

    boolean finishRequest(boolean granted, boolean overlayAllowed) {
        boolean proceed = pending && granted && overlayAllowed;
        pending = false;
        return proceed;
    }
}
