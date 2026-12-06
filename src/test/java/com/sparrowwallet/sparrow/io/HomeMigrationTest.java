package com.sparrowwallet.sparrow.io;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class HomeMigrationTest {
    @TempDir
    File temp;

    @Test
    public void movesTheOldFolderAndItsSavedPaths() throws Exception {
        File oldHome = new File(temp, ".swampwallet");
        File newHome = new File(temp, ".ecashnest");
        Files.createDirectories(new File(oldHome, "wallets").toPath());
        Files.writeString(new File(oldHome, "wallets/test wallet.mv.db").toPath(), "wallet");
        String config = "{\"recentWalletFiles\": [\"" + oldHome.getAbsolutePath() + "/wallets/test wallet.mv.db\"], \"coreDataDir\": \"/Volumes/node\"}";
        Files.writeString(new File(oldHome, "config").toPath(), config);
        //Logging may already have started in the new folder
        Files.createDirectories(newHome.toPath());
        Files.writeString(new File(newHome, "ecashnest.log").toPath(), "log");
        Files.writeString(new File(oldHome, "ecashnest.log").toPath(), "old log");

        Assertions.assertTrue(HomeMigration.migrate(oldHome, newHome));
        Assertions.assertEquals("wallet", Files.readString(new File(newHome, "wallets/test wallet.mv.db").toPath()));
        String moved = Files.readString(new File(newHome, "config").toPath(), StandardCharsets.UTF_8);
        Assertions.assertTrue(moved.contains(newHome.getAbsolutePath() + "/wallets/test wallet.mv.db"), moved);
        Assertions.assertTrue(moved.contains("/Volumes/node"));
        Assertions.assertEquals("log", Files.readString(new File(newHome, "ecashnest.log").toPath()));
        //The old folder keeps only what could not be moved
        Assertions.assertTrue(new File(oldHome, "ecashnest.log").exists());
        Assertions.assertFalse(new File(oldHome, "config").exists());

        //Run again: nothing more to do
        Assertions.assertFalse(HomeMigration.migrate(oldHome, newHome));
    }

    @Test
    public void leavesBothAloneWhenTheNewFolderHasSettings() throws Exception {
        File oldHome = new File(temp, ".swampwallet");
        File newHome = new File(temp, ".ecashnest");
        Files.createDirectories(oldHome.toPath());
        Files.createDirectories(newHome.toPath());
        Files.writeString(new File(oldHome, "config").toPath(), "old");
        Files.writeString(new File(newHome, "config").toPath(), "new");
        Assertions.assertFalse(HomeMigration.migrate(oldHome, newHome));
        Assertions.assertEquals("old", Files.readString(new File(oldHome, "config").toPath()));
        Assertions.assertFalse(HomeMigration.migrate(new File(temp, "missing"), new File(temp, "other")));
    }

    @Test
    public void replacesWindowsPathsEscapedInJson() {
        String config = "{\"file\": \"C:\\\\Users\\\\me\\\\AppData\\\\Roaming\\\\Swampwallet\\\\wallets\\\\w.mv.db\"}";
        String updated = HomeMigration.replacePaths(config, "C:\\Users\\me\\AppData\\Roaming\\Swampwallet", "C:\\Users\\me\\AppData\\Roaming\\Ecashnest");
        Assertions.assertEquals("{\"file\": \"C:\\\\Users\\\\me\\\\AppData\\\\Roaming\\\\Ecashnest\\\\wallets\\\\w.mv.db\"}", updated);
    }
}
