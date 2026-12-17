package com.sparrowwallet.sparrow.drivechain;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Optional;

public class LocalNodeHelpTest {
    private static final File SSD = new File("/Volumes/ecash-node/ecash");

    private static String explain(File dataDir, boolean dataDirExists, boolean installed, boolean running, boolean answering) {
        Optional<String> help = LocalNodeHelp.explain(new LocalNodeHelp.Findings("127.0.0.1:18302", dataDir, dataDirExists, installed, running, answering));
        return help.orElse(null);
    }

    @Test
    public void externalDriveNotConnected() {
        String help = explain(SSD, false, true, false, false);
        Assertions.assertTrue(help.startsWith("The eCash node's data folder can't be found: /Volumes/ecash-node/ecash. It is on an external drive: connect the drive, then start BitWindow."), help);
        Assertions.assertTrue(help.endsWith(LocalNodeHelp.PUBLIC_SERVER_HINT));
    }

    @Test
    public void bitWindowNotRunning() {
        Assertions.assertTrue(explain(SSD, true, true, false, false).startsWith("BitWindow isn't running."));
        //No data folder set (password login) gives the same answer
        Assertions.assertTrue(explain(null, false, true, false, false).startsWith("BitWindow isn't running."));
    }

    @Test
    public void bitWindowStillStarting() {
        Assertions.assertTrue(explain(SSD, true, true, true, false).startsWith("BitWindow is running, but its eCash node isn't answering yet."));
    }

    @Test
    public void ownNodeWithoutBitWindow() {
        String help = explain(new File("/home/me/.ecash"), false, false, false, false);
        Assertions.assertTrue(help.contains("Check the folder exists, then start your eCash node."), help);
        Assertions.assertTrue(explain(null, false, false, false, false).startsWith("No eCash node is answering at 127.0.0.1:18302."));
    }

    @Test
    public void nodeAnswersSoTheErrorSaysMore() {
        Assertions.assertNull(explain(SSD, true, true, true, true));
    }

    @Test
    public void onlyLocalAddresses() {
        Assertions.assertTrue(LocalNodeHelp.isLocal("127.0.0.1"));
        Assertions.assertTrue(LocalNodeHelp.isLocal("LOCALHOST"));
        Assertions.assertFalse(LocalNodeHelp.isLocal("192.168.1.20"));
        Assertions.assertFalse(LocalNodeHelp.isLocal(null));
        Assertions.assertTrue(LocalNodeHelp.explainEnforcerFailure(BitWindow.ENFORCER_URL).get().contains("make sure BitWindow is running"));
        Assertions.assertTrue(LocalNodeHelp.explainEnforcerFailure("http://localhost:9000").get().contains("Make sure it is running."));
        Assertions.assertTrue(LocalNodeHelp.explainEnforcerFailure("https://seed.ecash.eu.com/enforcer").isEmpty());
    }
}
