package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.sparrow.io.Config;
import com.sparrowwallet.sparrow.io.Server;
import com.sparrowwallet.sparrow.net.ServerType;

import java.io.File;
import java.util.Locale;
import java.util.Optional;

/**
 * Explains, in plain words, why eCash Nest cannot reach an eCash node or enforcer on this computer, such as BitWindow not running
 * or the external drive holding the node's data not being connected. Used in place of a bare connection error.
 */
public final class LocalNodeHelp {
    static final String PUBLIC_SERVER_HINT = "Or use a public server instead: Settings > Server > Public Server.";

    private LocalNodeHelp() {
    }

    /**
     * What was found when the connection failed
     *
     * @param dataDir the node's data folder from the server settings, or null if none is set
     * @param dataDirExists whether that folder exists
     * @param bitWindowInstalled whether BitWindow's settings were found on this computer
     * @param bitWindowRunning whether the BitWindow app is running
     * @param nodeAnswering whether BitWindow's eCash node answered
     */
    record Findings(String hostAndPort, File dataDir, boolean dataDirExists, boolean bitWindowInstalled, boolean bitWindowRunning, boolean nodeAnswering) {
    }

    /**
     * @return true if the server is on this computer, so its state can be checked here
     */
    public static boolean isLocal(String host) {
        if(host == null) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("127.0.0.1") || h.equals("localhost") || h.equals("::1") || h.equals("[::1]");
    }

    /**
     * Looks at this computer and explains why the eCash node set in the server settings cannot be reached.
     * This contacts only this computer, and can take a few seconds, so call it off the JavaFX thread.
     *
     * @return the explanation, or empty if the node is not on this computer or nothing more useful than the error can be said
     */
    public static Optional<String> explainNodeFailure(Config config) {
        Server server = config.getCoreServer();
        if(config.getServerType() != ServerType.BITCOIN_CORE || server == null || !isLocal(server.getHost())) {
            return Optional.empty();
        }

        File dataDir = config.getCoreDataDir();
        Optional<BitWindow.NodeSettings> settings = BitWindow.findSettings();
        boolean nodeAnswering = settings.map(s -> BitWindow.check(s).isNodeRunning()).orElse(false);
        return explain(new Findings(server.getHostAndPort().toString(), dataDir, dataDir != null && dataDir.isDirectory(),
                settings.isPresent(), isBitWindowRunning(), nodeAnswering));
    }

    static Optional<String> explain(Findings f) {
        if(f.dataDir() != null && !f.dataDirExists()) {
            boolean externalDrive = f.dataDir().getPath().startsWith("/Volumes/") || f.dataDir().getPath().startsWith("/media/") || f.dataDir().getPath().startsWith("/mnt/");
            return Optional.of("The eCash node's data folder can't be found: " + f.dataDir().getPath() + ". " +
                    (externalDrive ? "It is on an external drive: connect the drive, then start " : "Check the folder exists, then start ") +
                    (f.bitWindowInstalled() ? "BitWindow" : "your eCash node") + ". eCash Nest connects again by itself. " + PUBLIC_SERVER_HINT);
        }
        if(f.bitWindowInstalled() && !f.bitWindowRunning()) {
            return Optional.of("BitWindow isn't running. eCash Nest uses BitWindow's eCash node: open BitWindow and wait for its node to start. " +
                    "eCash Nest connects again by itself. " + PUBLIC_SERVER_HINT);
        }
        if(f.bitWindowInstalled() && !f.nodeAnswering()) {
            return Optional.of("BitWindow is running, but its eCash node isn't answering yet. It may still be starting: eCash Nest connects again by itself. " +
                    "If it doesn't, restart BitWindow. " + PUBLIC_SERVER_HINT);
        }
        if(!f.bitWindowInstalled()) {
            return Optional.of("No eCash node is answering at " + f.hostAndPort() + ". Start your eCash node and eCash Nest connects again by itself. " +
                    PUBLIC_SERVER_HINT);
        }
        //The node answers BitWindow's own check, so the problem is in the settings, which the error itself describes best
        return Optional.empty();
    }

    /**
     * @return an explanation for an enforcer on this computer that cannot be reached, or empty if it is elsewhere
     */
    public static Optional<String> explainEnforcerFailure(String enforcerUrl) {
        String host;
        try {
            host = java.net.URI.create(enforcerUrl).getHost();
        } catch(IllegalArgumentException e) {
            return Optional.empty();
        }
        if(!isLocal(host)) {
            return Optional.empty();
        }
        return Optional.of("Could not reach the enforcer at " + enforcerUrl + ", which is needed to read the state of sidechains. " +
                (BitWindow.ENFORCER_URL.equals(enforcerUrl) ? "BitWindow starts it: make sure BitWindow is running and has finished starting. " : "Make sure it is running. ") +
                "Or use the public enforcer instead: clear the Enforcer field in Settings > Server.");
    }

    private static boolean isBitWindowRunning() {
        return ProcessHandle.allProcesses().anyMatch(process -> process.info().command()
                .map(command -> command.endsWith("/BitWindow") || command.endsWith("\\BitWindow.exe") || command.endsWith("/bitwindow")).orElse(false));
    }
}
