package com.sparrowwallet.sparrow.settings;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class EnforcerUrlTest {
    @Test
    public void normalize() {
        Assertions.assertNull(ServerSettingsController.normalizeEnforcerUrl(null));
        Assertions.assertNull(ServerSettingsController.normalizeEnforcerUrl("  "));
        Assertions.assertEquals("http://127.0.0.1:50051", ServerSettingsController.normalizeEnforcerUrl(" 127.0.0.1:50051/ "));
        Assertions.assertEquals("http://127.0.0.1:50051", ServerSettingsController.normalizeEnforcerUrl("http://127.0.0.1:50051"));
        Assertions.assertEquals("https://seed.ecash.eu.com/enforcer", ServerSettingsController.normalizeEnforcerUrl("https://seed.ecash.eu.com/enforcer//"));
    }
}
