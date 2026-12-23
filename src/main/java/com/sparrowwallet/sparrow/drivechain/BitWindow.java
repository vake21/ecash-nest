package com.sparrowwallet.sparrow.drivechain;

import com.google.gson.Gson;
import com.sparrowwallet.drongo.OsType;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

/**
 * Finds BitWindow running on this computer, so its eCash node and enforcer can be used without typing their settings.
 * BitWindow writes the node's settings to bitwindow-bitcoin.conf in its own folder, and serves the enforcer on port 50051.
 */
public final class BitWindow {
    public static final String CONF_FILE = "bitwindow-bitcoin.conf";
    public static final String ENFORCER_URL = "http://127.0.0.1:50051";
    static final int DEFAULT_RPC_PORT = 18302;

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private BitWindow() {
    }

    /**
     * The node settings read from BitWindow's configuration
     *
     * @param dataDir the node's data folder, which holds the .cookie file used to log in
     */
    public record NodeSettings(File dataDir, int rpcPort) {
        public String rpcUrl() {
            return "http://127.0.0.1:" + rpcPort;
        }
    }

    /**
     * What was found running
     *
     * @param nodeHeight the node's block height, or -1 if the node is not running or not an eCash node
     * @param enforcerHeight the enforcer's block height, or -1 if it is not running
     */
    public record Status(NodeSettings settings, int nodeHeight, int enforcerHeight) {
        public boolean isNodeRunning() {
            return nodeHeight >= 0;
        }

        public boolean isEnforcerRunning() {
            return enforcerHeight >= 0;
        }
    }

    /**
     * @return the folders BitWindow may keep its settings in on this operating system, most likely first
     */
    static List<File> getCandidateFolders(OsType osType, String home, Map<String, String> env) {
        List<File> folders = new ArrayList<>();
        switch(osType) {
            case MACOS -> folders.add(new File(home, "Library/Application Support/bitwindow"));
            case WINDOWS -> {
                String appData = env.get("APPDATA");
                if(appData != null) {
                    folders.add(new File(appData, "bitwindow"));
                    folders.add(new File(appData, "LayertwoLabs/BitWindow"));
                }
            }
            default -> {
                String dataHome = env.get("XDG_DATA_HOME");
                folders.add(new File(dataHome != null && !dataHome.isEmpty() ? dataHome : home + "/.local/share", "bitwindow"));
            }
        }
        return folders;
    }

    /**
     * @return BitWindow's node settings, or empty if BitWindow is not installed or its configuration cannot be read
     */
    public static Optional<NodeSettings> findSettings() {
        for(File folder : getCandidateFolders(OsType.getCurrent(), System.getProperty("user.home"), System.getenv())) {
            File conf = new File(folder, CONF_FILE);
            if(conf.isFile()) {
                try {
                    Optional<NodeSettings> settings = parseConf(Files.readString(conf.toPath(), StandardCharsets.UTF_8), folder);
                    if(settings.isPresent()) {
                        return settings;
                    }
                } catch(IOException e) {
                    //Unreadable, try the next folder
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Reads the main network's settings from a bitcoin.conf-style file. Settings in a [main] section win over those outside any section.
     *
     * @param folder BitWindow's folder, used when the file names no data folder
     * @return empty if the file is set up for a test network, since eCash Nest runs on the main eCash network only
     */
    static Optional<NodeSettings> parseConf(String text, File folder) {
        Map<String, String> top = new HashMap<>();
        Map<String, String> main = new HashMap<>();
        String section = null;
        for(String rawLine : text.split("\\R")) {
            String line = rawLine.strip();
            if(line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if(line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length() - 1).strip();
                continue;
            }
            int equals = line.indexOf('=');
            if(equals <= 0) {
                continue;
            }
            String key = line.substring(0, equals).strip();
            String value = line.substring(equals + 1).strip();
            if(section == null) {
                top.put(key, value);
            } else if(section.equals("main")) {
                main.put(key, value);
            }
        }

        String chain = top.getOrDefault("chain", "main");
        if(!chain.equals("main") || "1".equals(top.get("testnet")) || "1".equals(top.get("signet")) || "1".equals(top.get("regtest"))) {
            return Optional.empty();
        }

        String dataDir = main.getOrDefault("datadir", top.get("datadir"));
        String rpcPort = main.getOrDefault("rpcport", top.get("rpcport"));
        int port;
        try {
            port = rpcPort == null ? DEFAULT_RPC_PORT : Integer.parseInt(rpcPort);
        } catch(NumberFormatException e) {
            return Optional.empty();
        }
        return Optional.of(new NodeSettings(dataDir == null || dataDir.isEmpty() ? new File(folder, "ecash") : new File(dataDir), port));
    }

    /**
     * @return when the BitWindow app was started, or empty if it is not running. The start is Instant.EPOCH if the system does not tell.
     */
    static Optional<Instant> getRunningSince() {
        return ProcessHandle.allProcesses().filter(process -> process.info().command().map(BitWindow::isAppCommand).orElse(false))
                .map(process -> process.info().startInstant().orElse(Instant.EPOCH)).max(Comparator.naturalOrder());
    }

    static boolean isAppCommand(String command) {
        return command.endsWith("/BitWindow") || command.endsWith("\\BitWindow.exe") || command.endsWith("/bitwindow");
    }

    /**
     * @return true if something accepts connections where BitWindow serves its enforcer
     */
    static boolean isEnforcerListening() {
        URI uri = URI.create(ENFORCER_URL);
        try(Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(uri.getHost(), uri.getPort()), 1000);
            return true;
        } catch(IOException e) {
            return false;
        }
    }

    /**
     * @return the BitWindow app, or empty if it is not in a place it can be opened from. Only macOS has a usual place for it.
     */
    public static Optional<File> findApp() {
        if(OsType.getCurrent() != OsType.MACOS) {
            return Optional.empty();
        }
        return Stream.of(new File("/Applications/BitWindow.app"), new File(System.getProperty("user.home"), "Applications/BitWindow.app"))
                .filter(File::isDirectory).findFirst();
    }

    /**
     * Opens the BitWindow app, or brings it to the front if it is already running
     */
    public static void open(File app) throws IOException {
        new ProcessBuilder("/usr/bin/open", app.getPath()).start();
    }

    /**
     * Checks whether BitWindow's node and enforcer are running. This contacts only this computer.
     */
    public static Status check(NodeSettings settings) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).proxy(HttpClient.Builder.NO_PROXY).build();
        return new Status(settings, getNodeHeight(client, settings), getEnforcerHeight(client));
    }

    private static int getNodeHeight(HttpClient client, NodeSettings settings) {
        try {
            String cookie = Files.readString(new File(settings.dataDir(), ".cookie").toPath(), StandardCharsets.UTF_8).strip();
            String auth = "Basic " + Base64.getEncoder().encodeToString(cookie.getBytes(StandardCharsets.UTF_8));
            Map<?, ?> network = rpc(client, settings, auth, "getnetworkinfo");
            //Only an eCash node will do: the wallet's addresses and the drivechain rules are eCash's
            if(!(network.get("subversion") instanceof String subversion) || !subversion.toLowerCase(Locale.ROOT).contains("ecash")) {
                return -1;
            }
            return ((Number)rpc(client, settings, auth, "getblockchaininfo").get("blocks")).intValue();
        } catch(Exception e) {
            return -1;
        }
    }

    private static Map<?, ?> rpc(HttpClient client, NodeSettings settings, String auth, String method) throws IOException, InterruptedException {
        String body = new Gson().toJson(Map.of("jsonrpc", "1.0", "id", "ecashnest", "method", method, "params", List.of()));
        HttpRequest request = HttpRequest.newBuilder(URI.create(settings.rpcUrl())).timeout(TIMEOUT).header("Authorization", auth)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        Map<?, ?> reply = new Gson().fromJson(response.body(), Map.class);
        if(response.statusCode() != 200 || reply == null || !(reply.get("result") instanceof Map<?, ?> result)) {
            throw new IOException(method + " failed: " + response.statusCode());
        }
        return result;
    }

    private static int getEnforcerHeight(HttpClient client) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(ENFORCER_URL + "/cusf.mainchain.v1.ValidatorService/GetChainTip")).timeout(TIMEOUT)
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            Map<?, ?> reply = new Gson().fromJson(response.body(), Map.class);
            Map<?, ?> header = (Map<?, ?>)reply.get("blockHeaderInfo");
            return response.statusCode() == 200 ? ((Number)header.get("height")).intValue() : -1;
        } catch(Exception e) {
            return -1;
        }
    }
}
