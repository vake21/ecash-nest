package com.sparrowwallet.sparrow.drivechain;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.Duration;
import java.time.Instant;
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
    }

    private static String explainEnforcer(Integer runningSeconds, boolean restarted, boolean nodeAnswering, boolean listening) {
        return LocalNodeHelp.explainEnforcer(new LocalNodeHelp.EnforcerFindings(runningSeconds == null ? null : Duration.ofSeconds(runningSeconds),
                restarted, nodeAnswering, listening));
    }

    @Test
    public void bitWindowEnforcer() {
        Assertions.assertTrue(explainEnforcer(null, false, false, false).startsWith("BitWindow isn't running. Open it"));
        Assertions.assertTrue(explainEnforcer(20, false, true, false).contains("still starting"));
        //Just restarted, so it gets the time to start before anything else is said
        Assertions.assertTrue(explainEnforcer(20, true, true, false).contains("still starting"));
        Assertions.assertTrue(explainEnforcer(600, false, true, false).contains("its enforcer has stopped. Restart BitWindow"));
        Assertions.assertTrue(explainEnforcer(600, true, true, false).contains("Check BitWindow for an update."));
        Assertions.assertTrue(explainEnforcer(600, false, true, true).contains("is running but could not answer yet"));
        //Nothing is said about the node being fine when it isn't
        Assertions.assertFalse(explainEnforcer(600, false, false, false).contains("aren't affected"));
    }

    @Test
    public void publicEnforcerSuggestedOnlyAfterRestart() {
        for(Integer seconds : new Integer[] {null, 20, 600}) {
            Assertions.assertFalse(explainEnforcer(seconds, false, true, false).contains("public enforcer"));
        }
        Assertions.assertTrue(explainEnforcer(600, true, true, false).contains("public enforcer"));
    }

    @Test
    public void noticesARestart() {
        Instant first = Instant.parse("2026-12-22T19:00:00Z");
        Instant second = first.plusSeconds(3600);
        Duration starting = Duration.ofSeconds(20);
        Duration settled = Duration.ofMinutes(10);
        LocalNodeHelp.enforcerAnswered();
        Assertions.assertFalse(LocalNodeHelp.isRestarted(first, starting));
        Assertions.assertFalse(LocalNodeHelp.isRestarted(first, settled));
        Assertions.assertFalse(LocalNodeHelp.isRestarted(first, settled));
        Assertions.assertTrue(LocalNodeHelp.isRestarted(second, starting));
        Assertions.assertTrue(LocalNodeHelp.isRestarted(second, settled));
        //Once it has answered, a later failure is a new one
        LocalNodeHelp.enforcerAnswered();
        Assertions.assertFalse(LocalNodeHelp.isRestarted(second, settled));
    }

    @Test
    public void otherEnforcers() {
        EnforcerUnavailableException own = LocalNodeHelp.explainEnforcerFailure("http://localhost:9000", null);
        Assertions.assertTrue(own.getMessage().endsWith("Make sure it is running."));
        Assertions.assertTrue(own.isLocal());
        Assertions.assertFalse(own.isBitWindowClosed());
        Assertions.assertFalse(LocalNodeHelp.explainEnforcerFailure("https://seed.ecash.eu.com/enforcer", null).isLocal());
    }

    @Test
    public void recognizesTheBitWindowApp() {
        Assertions.assertTrue(BitWindow.isAppCommand("/Applications/BitWindow.app/Contents/MacOS/BitWindow"));
        Assertions.assertFalse(BitWindow.isAppCommand("/Users/me/Library/Application Support/bitwindow/assets/bin/bitwindowd"));
        Assertions.assertFalse(BitWindow.isAppCommand("/Users/me/Library/Application Support/bitwindow/assets/bin/ecash/bitcoind"));
    }
}
