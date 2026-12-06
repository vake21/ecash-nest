package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.OsType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Map;
import java.util.Optional;

public class BitWindowTest {
    private static final File FOLDER = new File("/home/user/.local/share/bitwindow");

    @Test
    public void readsMainSettings() {
        String conf = """
                # comment
                server=1
                txindex=1
                chain=main
                datadir=/Volumes/node/ecash
                [main]
                port=8301
                rpcport=18302
                [regtest]
                rpcport=18443
                """;
        Optional<BitWindow.NodeSettings> settings = BitWindow.parseConf(conf, FOLDER);
        Assertions.assertEquals(new BitWindow.NodeSettings(new File("/Volumes/node/ecash"), 18302), settings.orElseThrow());
        Assertions.assertEquals("http://127.0.0.1:18302", settings.get().rpcUrl());
    }

    @Test
    public void mainSectionWins() {
        BitWindow.NodeSettings settings = BitWindow.parseConf("datadir=/a\nrpcport=1\n[main]\ndatadir=/b\nrpcport=2\n", FOLDER).orElseThrow();
        Assertions.assertEquals(new BitWindow.NodeSettings(new File("/b"), 2), settings);
    }

    @Test
    public void defaults() {
        BitWindow.NodeSettings settings = BitWindow.parseConf("server=1\r\n", FOLDER).orElseThrow();
        Assertions.assertEquals(new BitWindow.NodeSettings(new File(FOLDER, "ecash"), BitWindow.DEFAULT_RPC_PORT), settings);
    }

    @Test
    public void testNetworksAreIgnored() {
        Assertions.assertTrue(BitWindow.parseConf("chain=signet\n", FOLDER).isEmpty());
        Assertions.assertTrue(BitWindow.parseConf("regtest=1\n", FOLDER).isEmpty());
        Assertions.assertTrue(BitWindow.parseConf("[main]\nrpcport=abc\n", FOLDER).isEmpty());
    }

    @Test
    public void folders() {
        Assertions.assertEquals(new File("/Users/u/Library/Application Support/bitwindow"), BitWindow.getCandidateFolders(OsType.MACOS, "/Users/u", Map.of()).get(0));
        Assertions.assertEquals(new File("/home/u/.local/share/bitwindow"), BitWindow.getCandidateFolders(OsType.UNIX, "/home/u", Map.of()).get(0));
        Assertions.assertEquals(new File("/data/bitwindow"), BitWindow.getCandidateFolders(OsType.UNIX, "/home/u", Map.of("XDG_DATA_HOME", "/data")).get(0));
        Assertions.assertEquals(2, BitWindow.getCandidateFolders(OsType.WINDOWS, "C:/Users/u", Map.of("APPDATA", "C:/Users/u/AppData/Roaming")).size());
        Assertions.assertTrue(BitWindow.getCandidateFolders(OsType.WINDOWS, "C:/Users/u", Map.of()).isEmpty());
    }
}
