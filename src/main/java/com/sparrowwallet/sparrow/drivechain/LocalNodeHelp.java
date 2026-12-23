package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.sparrow.io.Config;
import com.sparrowwallet.sparrow.io.Server;
import com.sparrowwallet.sparrow.net.ServerType;

import java.io.File;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

/**
 * Explains, in plain words, why eCash Nest cannot reach an eCash node or enforcer on this computer, such as BitWindow not running
 * or the external drive holding the node's data not being connected. Used in place of a bare connection error.
 */
public final class LocalNodeHelp {
    static final String PUBLIC_SERVER_HINT = "Or use a public server instead: Settings > Server > Public Server.";
    //BitWindow starts its enforcer once its node has started, which can take a while
    static final Duration ENFORCER_START_TIME = Duration.ofMinutes(2);

    //When the BitWindow whose enforcer was found stopped was started, so a later start is known to be a restart
    private static volatile Instant stoppedInRunSince;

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
                settings.isPresent(), BitWindow.getRunningSince().isPresent(), nodeAnswering));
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
     * What was found when BitWindow's enforcer could not be reached
     *
     * @param runningFor how long the BitWindow app has been running, or null if it is not running
     * @param restarted whether BitWindow has been restarted since its enforcer was first found stopped
     * @param nodeAnswering whether BitWindow's eCash node answered
     * @param enforcerListening whether the enforcer accepts connections, so is running but could not answer the request
     */
    record EnforcerFindings(Duration runningFor, boolean restarted, boolean nodeAnswering, boolean enforcerListening) {
    }

    /**
     * Explains why the enforcer cannot be reached. For one on this computer this looks at what is running, contacting only this
     * computer, and can take a few seconds, so call it off the JavaFX thread.
     */
    public static EnforcerUnavailableException explainEnforcerFailure(String enforcerUrl, Throwable cause) {
        if(!isLocalUrl(enforcerUrl)) {
            return new EnforcerUnavailableException("Could not reach the enforcer at " + enforcerUrl + ", which is needed to read the state of sidechains.", false, false, cause);
        }
        if(!BitWindow.ENFORCER_URL.equals(enforcerUrl)) {
            return new EnforcerUnavailableException("Could not reach the enforcer at " + enforcerUrl + ", which is needed to read the state of sidechains. " +
                    "Make sure it is running.", true, false, cause);
        }

        if(BitWindow.isEnforcerListening()) {
            enforcerAnswered();
            return new EnforcerUnavailableException(explainEnforcer(new EnforcerFindings(null, false, false, true)), true, false, cause);
        }

        Optional<Instant> runningSince = BitWindow.getRunningSince();
        Duration runningFor = runningSince.map(since -> Duration.between(since, Instant.now())).orElse(null);
        boolean restarted = runningSince.isPresent() && isRestarted(runningSince.get(), runningFor);
        boolean nodeAnswering = runningSince.isPresent() && BitWindow.findSettings().map(settings -> BitWindow.check(settings).isNodeRunning()).orElse(false);
        return new EnforcerUnavailableException(explainEnforcer(new EnforcerFindings(runningFor, restarted, nodeAnswering, false)), true, runningSince.isEmpty(), cause);
    }

    /**
     * Called when BitWindow's enforcer answers, so a later failure is treated as a new one
     */
    static void enforcerAnswered() {
        stoppedInRunSince = null;
    }

    static synchronized boolean isRestarted(Instant runningSince, Duration runningFor) {
        if(stoppedInRunSince == null && runningFor.compareTo(ENFORCER_START_TIME) >= 0) {
            stoppedInRunSince = runningSince;
        }
        return stoppedInRunSince != null && !stoppedInRunSince.equals(runningSince);
    }

    static String explainEnforcer(EnforcerFindings f) {
        if(f.enforcerListening()) {
            return "BitWindow's enforcer is running but could not answer yet. It may still be catching up with the chain.";
        }
        if(f.runningFor() == null) {
            return "BitWindow isn't running. Open it to start the enforcer, which is needed to read the state of sidechains.";
        }
        if(f.runningFor().compareTo(ENFORCER_START_TIME) < 0) {
            return "BitWindow's enforcer is still starting. This can take a minute or two.";
        }
        if(f.restarted()) {
            return "BitWindow's enforcer still isn't running after a restart. Check BitWindow for an update. " +
                    "You can also use the public enforcer: clear the Enforcer field in Settings > Server.";
        }
        if(!f.nodeAnswering()) {
            return "BitWindow is running, but its eCash node and enforcer aren't answering. Restart BitWindow to start them again.";
        }
        return "BitWindow is running, but its enforcer has stopped. Restart BitWindow to start it again. Your eCash node and balances aren't affected.";
    }

    static boolean isLocalUrl(String url) {
        try {
            return isLocal(java.net.URI.create(url).getHost());
        } catch(IllegalArgumentException e) {
            return false;
        }
    }
}
