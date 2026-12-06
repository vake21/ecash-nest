package com.sparrowwallet.sparrow.io;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Moves the data folder of Swamp Wallet, as this app was called before it was renamed eCash Nest, to eCash Nest's
 * folder, so existing wallets and settings carry over. Runs at startup before anything is written.
 */
public final class HomeMigration {
    /** The application name the old folder was derived from: ~/.swampwallet, or %APPDATA%\Swampwallet on Windows */
    public static final String OLD_APP_DIR = "SwampWallet";

    private HomeMigration() {
    }

    /**
     * Moves everything in the old folder into the new one, unless the new folder already has settings of its own.
     * Entries already in the new folder (such as a log file written earlier in this start) are left as they are.
     * Saved paths in the config file that point into the old folder are changed to point into the new one.
     *
     * @return true if anything was moved
     */
    public static boolean migrate(File oldHome, File newHome) throws IOException {
        if(!new File(oldHome, "config").isFile() || new File(newHome, "config").exists()) {
            return false;
        }

        Files.createDirectories(newHome.toPath());
        File[] entries = oldHome.listFiles();
        if(entries != null) {
            for(File entry : entries) {
                File target = new File(newHome, entry.getName());
                if(!target.exists()) {
                    Files.move(entry.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
                }
            }
        }

        File config = new File(newHome, "config");
        String text = Files.readString(config.toPath(), StandardCharsets.UTF_8);
        String updated = replacePaths(text, oldHome.getAbsolutePath(), newHome.getAbsolutePath());
        if(!updated.equals(text)) {
            Files.writeString(config.toPath(), updated, StandardCharsets.UTF_8);
        }

        String[] left = oldHome.list();
        if(left != null && left.length == 0) {
            Files.delete(oldHome.toPath());
        }
        return true;
    }

    /**
     * Replaces the old folder's path with the new one where it starts a saved path, both as written and as escaped in JSON
     */
    static String replacePaths(String text, String oldPath, String newPath) {
        String result = text;
        for(String separator : new String[] {"/", "\\\\", "\\"}) {
            result = result.replace(jsonEscape(oldPath) + separator, jsonEscape(newPath) + separator);
            result = result.replace(oldPath + separator, newPath + separator);
            result = result.replace("\"" + jsonEscape(oldPath) + "\"", "\"" + jsonEscape(newPath) + "\"");
        }
        return result;
    }

    private static String jsonEscape(String path) {
        return path.replace("\\", "\\\\");
    }
}
