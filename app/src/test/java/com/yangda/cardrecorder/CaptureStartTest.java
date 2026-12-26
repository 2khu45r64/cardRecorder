package com.yangda.cardrecorder;

import org.junit.Test;
import static com.yangda.cardrecorder.CaptureStart.Action.*;
import static org.junit.Assert.*;

public class CaptureStartTest {
    @Test public void permissionRefreshNeverStartsSharing() {
        CaptureStart gate = new CaptureStart(false);
        assertEquals(CHECK_PERMISSION,gate.tap(false,false));
        assertEquals(CHECK_PERMISSION,gate.next(false,false));
        assertEquals(REQUEST_SHARING,gate.next(true,false));
        assertFalse(gate.pending());
        assertEquals(RESTORE,gate.tap(true,true));
        assertFalse(gate.pending());
    }

    @Test public void duplicateTapAndRecreationConsumeOnlyOneGrant() {
        CaptureStart gate = new CaptureStart(false);
        assertEquals(REQUEST_SHARING,gate.tap(true,false));
        assertEquals(WAIT,gate.tap(true,false));
        gate = new CaptureStart(gate.pending());
        assertEquals(WAIT,gate.tap(true,false));
        assertTrue(gate.finishRequest(true,true));
        assertFalse(gate.finishRequest(true,true));
    }

    @Test public void cancellationAndRevocationStopWithoutRetry() {
        CaptureStart gate = new CaptureStart(false);
        gate.tap(true,false);
        assertFalse(gate.finishRequest(false,true));
        assertFalse(gate.pending());
        assertEquals(REQUEST_SHARING,gate.tap(true,false));
        assertFalse(gate.finishRequest(true,false));
        assertEquals(CHECK_PERMISSION,gate.tap(false,true));
        assertFalse(gate.pending());
    }
}
