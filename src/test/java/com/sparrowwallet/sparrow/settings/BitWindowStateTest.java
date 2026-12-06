package com.sparrowwallet.sparrow.settings;

import com.sparrowwallet.sparrow.drivechain.BitWindow;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;

public class BitWindowStateTest {
    private static final BitWindow.NodeSettings SETTINGS = new BitWindow.NodeSettings(new File("/node"), 18302);

    @Test
    public void state() {
        Assertions.assertEquals("at block 986,898", ServerSettingsController.getBitWindowState(new BitWindow.Status(SETTINGS, 986898, 986898)));
        Assertions.assertEquals("node at block 986,898, enforcer at 986,000", ServerSettingsController.getBitWindowState(new BitWindow.Status(SETTINGS, 986898, 986000)));
        Assertions.assertEquals("at block 986,898, enforcer not running", ServerSettingsController.getBitWindowState(new BitWindow.Status(SETTINGS, 986898, -1)));
    }
}
