package com.sparrowwallet.sparrow.settings;

import com.sparrowwallet.sparrow.drivechain.BitWindow;
import com.sparrowwallet.sparrow.net.ServerType;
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

    @Test
    public void preselect() {
        BitWindow.Status running = new BitWindow.Status(SETTINGS, 986898, 986898);
        ServerType pub = ServerType.PUBLIC_ELECTRUM_SERVER;
        Assertions.assertTrue(ServerSettingsController.shouldPreselectBitWindow(true, running, pub, pub));
        Assertions.assertFalse(ServerSettingsController.shouldPreselectBitWindow(false, running, pub, pub));
        Assertions.assertFalse(ServerSettingsController.shouldPreselectBitWindow(true, new BitWindow.Status(SETTINGS, 986898, -1), pub, pub));
        Assertions.assertFalse(ServerSettingsController.shouldPreselectBitWindow(true, new BitWindow.Status(SETTINGS, -1, 986898), pub, pub));
        Assertions.assertFalse(ServerSettingsController.shouldPreselectBitWindow(true, running, pub, ServerType.ELECTRUM_SERVER));
    }
}
