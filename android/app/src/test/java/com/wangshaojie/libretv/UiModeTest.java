package com.wangshaojie.libretv;

import org.junit.Test;
import static org.junit.Assert.*;

public class UiModeTest {
    @Test public void autoModeFollowsSystemDetection() {
        assertTrue(Ui.resolveTv("auto", true));
        assertFalse(Ui.resolveTv("auto", false));
        assertTrue(Ui.resolveTv("", true));
        assertFalse(Ui.resolveTv(null, false));
    }

    @Test public void forcedTvOverridesPhoneFirmwareBox() {
        assertTrue(Ui.resolveTv("tv", false));
        assertTrue(Ui.resolveTv("tv", true));
    }

    @Test public void forcedPhoneAllowsSwitchingBack() {
        assertFalse(Ui.resolveTv("phone", true));
        assertFalse(Ui.resolveTv("phone", false));
    }
}
