// Modified from the original for eCash Nest, 2026. See NOTICE.
package com.sparrowwallet.sparrow;

import com.sparrowwallet.sparrow.io.HomeMigration;
import com.beust.jcommander.JCommander;
import com.beust.jcommander.ParameterDescription;
import com.beust.jcommander.ParameterException;
import com.sparrowwallet.drongo.ApplicationDir;
import com.sparrowwallet.drongo.Drongo;
import com.sparrowwallet.drongo.Network;
import com.sparrowwallet.sparrow.io.Storage;
import com.sparrowwallet.sparrow.instance.InstanceException;
import com.sparrowwallet.sparrow.instance.InstanceList;
import com.sparrowwallet.sparrow.terminal.SparrowTerminal;
import com.sun.javafx.application.PlatformImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.bridge.SLF4JBridgeHandler;

import java.io.File;
import java.util.*;

public class SparrowWallet {
    public static final String APP_ID = "ecashnest";
    public static final String APP_NAME = "eCash Nest";
    public static final String APP_DIR = "eCashNest";
    public static final String APP_VERSION = "0.1.1";
    //The Sparrow Wallet release eCash Nest is built from
    public static final String SPARROW_VERSION = "2.5.7";
    public static final String APP_VERSION_SUFFIX = "";
    public static final String APP_HOME_PROPERTY = ApplicationDir.getHomeProperty(APP_DIR);
    public static final String NETWORK_ENV_PROPERTY = "ECASHNEST_NETWORK";
    public static final String JPACKAGE_APP_PATH = "jpackage.app-path";

    private static Instance instance;

    public static void main(String[] argv) {
        //Before anything is logged or written: bring over the data folder from before the app was renamed from Swamp Wallet
        if(System.getProperty(APP_HOME_PROPERTY) == null) {
            try {
                if(HomeMigration.migrate(ApplicationDir.getDefaultDir(HomeMigration.OLD_APP_DIR), ApplicationDir.getDefaultDir(APP_DIR))) {
                    System.err.println("Moved the Swamp Wallet data folder to " + ApplicationDir.getDefaultDir(APP_DIR));
                }
            } catch(Exception e) {
                System.err.println("Could not move the Swamp Wallet data folder: " + e.getMessage());
            }
        }

        if(System.getProperty(JPACKAGE_APP_PATH) != null) {
            String libDir = System.getProperty("java.home") + File.separator + "lib";
            System.setProperty("jna.boot.library.path", libDir);
            System.setProperty("jna.library.path", libDir);
            System.setProperty("jSerialComm.library.path", libDir);
            System.setProperty("org.usb4java.LibraryName", "usb4java");
            System.setProperty("java.library.path", libDir);
        }

        Args args = new Args();
        JCommander jCommander = JCommander.newBuilder().addObject(args).programName(APP_DIR.toLowerCase(Locale.ROOT)).acceptUnknownOptions(true).build();
        try {
            jCommander.parse(argv);
            Optional<String> unknownOption = jCommander.getUnknownOptions().stream().filter(arg -> arg.startsWith("-")).findFirst();
            if(unknownOption.isPresent()) {
                throw new ParameterException("Unknown option: " + unknownOption.get());
            }
            //Flags take no value, and the = separator would otherwise set the flag and pass the value on as a file or URI
            for(ParameterDescription description : jCommander.getParameters()) {
                if(description.getParameterized().getType() == boolean.class) {
                    for(String name : description.getParameter().names()) {
                        if(Arrays.stream(argv).anyMatch(arg -> arg.startsWith(name + "="))) {
                            throw new ParameterException("Option " + name + " does not take a value");
                        }
                    }
                }
            }
        } catch(ParameterException e) {
            System.err.println(e.getMessage());
            jCommander.usage();
            System.exit(1);
        }

        if(args.help) {
            jCommander.usage();
            System.exit(0);
        }

        if(args.version) {
            System.out.println(APP_NAME + " " + APP_VERSION);
            System.exit(0);
        }

        if(args.level != null) {
            Drongo.setRootLogLevel(args.level);
        }

        if(args.dir != null) {
            System.setProperty(APP_HOME_PROPERTY, args.dir);
            getLogger().info("Using configured eCash Nest home folder of " + args.dir);
        }

        if(args.network != null) {
            Network.set(args.network);
        } else {
            String envNetwork = System.getenv(NETWORK_ENV_PROPERTY);
            if(envNetwork != null) {
                try {
                    Network.set(Network.valueOf(envNetwork.toUpperCase(Locale.ROOT)));
                } catch(Exception e) {
                    getLogger().warn("Invalid " + NETWORK_ENV_PROPERTY + " property: " + envNetwork);
                }
            }
        }

        Storage.logApplicationDirs();

        if(Network.get() != Network.MAINNET && Network.get() != Network.REGTEST) {
            System.err.println("Unsupported network: " + Network.get());
            System.exit(1);
        }

        if(Network.get() != Network.MAINNET) {
            getLogger().info("Using " + Network.get() + " configuration");
        }

        List<String> fileUriArguments = jCommander.getUnknownOptions();

        try {
            instance = new Instance(fileUriArguments);
            instance.acquireLock(!fileUriArguments.isEmpty()); //If fileUriArguments is not empty, will exit app after sending fileUriArguments if lock cannot be acquired
        } catch(InstanceException e) {
            getLogger().error("Could not access application lock", e);
        }

        if(!fileUriArguments.isEmpty()) {
            AppServices.parseFileUriArguments(fileUriArguments);
        }

        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();

        if(args.terminal) {
            Interface.set(Interface.TERMINAL);
        }

        try {
            if(Interface.get() == Interface.TERMINAL) {
                PlatformImpl.setTaskbarApplication(false);
                Drongo.removeRootLogAppender("STDOUT");
                com.sun.javafx.application.LauncherImpl.launchApplication(SparrowTerminal.class, SparrowWalletPreloader.class, argv);
            } else {
                com.sun.javafx.application.LauncherImpl.launchApplication(SparrowDesktop.class, SparrowWalletPreloader.class, argv);
            }
        } catch(UnsupportedOperationException e) {
            Drongo.removeRootLogAppender("STDOUT");
            getLogger().error("Unable to launch application", e);
            System.out.println("No display detected. Use eCash Nest Server on a headless (no display) system.");

            try {
                if(instance != null) {
                    instance.freeLock();
                }
            } catch(InstanceException instanceException) {
                getLogger().error("Unable to free instance lock", e);
            }
        }
    }

    public static Instance getSparrowInstance() {
        return instance;
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(SparrowWallet.class);
    }

    public static class Instance extends InstanceList {
        private final List<String> fileUriArguments;

        public Instance(List<String> fileUriArguments) {
            super(SparrowWallet.APP_ID, true);
            this.fileUriArguments = fileUriArguments;
        }

        @Override
        protected void receiveMessageList(List<String> messageList) {
            if(messageList != null) {
                AppServices.parseFileUriArguments(messageList);
                AppServices.openFileUriArguments(null);
            }
        }

        @Override
        protected List<String> sendMessageList() {
            return fileUriArguments;
        }

        @Override
        protected void beforeExit() {
            getLogger().info("Opening files/URIs in already running instance, exiting...");
        }
    }
}
