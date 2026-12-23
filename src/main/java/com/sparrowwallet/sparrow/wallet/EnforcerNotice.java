package com.sparrowwallet.sparrow.wallet;

import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.drivechain.BitWindow;
import com.sparrowwallet.sparrow.drivechain.EnforcerUnavailableException;
import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.Optional;

/**
 * Used by a page that needs the enforcer while the enforcer on this computer cannot be reached: offers to open BitWindow if it is
 * closed, and asks again every few seconds while the page is being looked at.
 */
class EnforcerNotice {
    private static final Logger log = LoggerFactory.getLogger(EnforcerNotice.class);
    private static final Duration RETRY_DELAY = Duration.seconds(10);

    private final Button openBitWindow;
    private final PauseTransition retryTimer = new PauseTransition(RETRY_DELAY);
    private boolean shown;

    /**
     * @param openBitWindow the page's Open BitWindow button, shown only when it is of use
     * @param retry asks the enforcer again
     */
    EnforcerNotice(Button openBitWindow, Runnable retry) {
        this.openBitWindow = openBitWindow;
        openBitWindow.managedProperty().bind(openBitWindow.visibleProperty());
        openBitWindow.setVisible(false);
        openBitWindow.setOnAction(_ -> open());
        retryTimer.setOnFinished(_ -> {
            Node page = openBitWindow.getParent();
            if(page.getScene() == null || page.getScene().getWindow() == null) {
                //The wallet was closed
                return;
            }
            if(isShowing(page)) {
                retry.run();
            } else {
                retryTimer.playFromStart();
            }
        });
    }

    /**
     * @return the text to show for a failure
     */
    String show(Throwable e) {
        clear();
        if(!(e instanceof EnforcerUnavailableException unavailable) || !unavailable.isLocal()) {
            return e.getMessage();
        }
        shown = true;
        openBitWindow.setDisable(false);
        openBitWindow.setVisible(unavailable.isBitWindowClosed() && BitWindow.findApp().isPresent());
        retryTimer.playFromStart();
        return e.getMessage() + " This page updates by itself.";
    }

    /**
     * @return true from a failure to reach the enforcer on this computer until it answers
     */
    boolean isShown() {
        return shown;
    }

    void clear() {
        shown = false;
        retryTimer.stop();
        openBitWindow.setVisible(false);
    }

    private void open() {
        Optional<File> app = BitWindow.findApp();
        if(app.isEmpty()) {
            return;
        }
        try {
            BitWindow.open(app.get());
            openBitWindow.setDisable(true);
            retryTimer.playFromStart();
        } catch(IOException e) {
            log.error("Could not open BitWindow", e);
            AppServices.showErrorDialog("Could not open BitWindow", e.getMessage());
        }
    }

    private static boolean isShowing(Node node) {
        if(!node.getScene().getWindow().isShowing()) {
            return false;
        }
        for(Node n = node; n != null; n = n.getParent()) {
            if(!n.isVisible()) {
                return false;
            }
        }
        return true;
    }
}
