// Modified from the original for eCash Nest, 2026. See NOTICE.
package com.sparrowwallet.sparrow;

import com.sparrowwallet.sparrow.control.DialogImage;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.stage.Stage;

public class AboutController {
    private Stage stage;

    @FXML
    private Label title;

    @FXML
    private DialogImage dialogImage;

    @FXML
    private Label basedOn;

    public void initializeView() {
        title.setText(SparrowWallet.APP_NAME + " " + SparrowWallet.APP_VERSION + SparrowWallet.APP_VERSION_SUFFIX);
        basedOn.setText("Based on Sparrow Wallet " + SparrowWallet.SPARROW_VERSION + " by Craig Raw.");
    }

    public void refreshTheme() {
        AppServices.applyTheme(stage.getScene().getStylesheets());

        dialogImage.refresh();
    }

    public void setStage(Stage stage) {
        this.stage = stage;
    }

    public void close(ActionEvent event) {
        stage.close();
    }

    public void openDonate(ActionEvent event) {
        AppServices.get().getApplication().getHostServices().showDocument("https://sparrowwallet.com/donate");
    }
}
