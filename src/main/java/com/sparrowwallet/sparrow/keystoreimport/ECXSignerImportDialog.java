package com.sparrowwallet.sparrow.keystoreimport;

import com.google.common.eventbus.Subscribe;
import com.sparrowwallet.drongo.KeyDerivation;
import com.sparrowwallet.drongo.wallet.Keystore;
import com.sparrowwallet.drongo.wallet.Wallet;
import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.EventManager;
import com.sparrowwallet.sparrow.control.ECXSignerImportPane;
import com.sparrowwallet.sparrow.event.KeystoreImportEvent;
import com.sparrowwallet.sparrow.glyphfont.FontAwesome5;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.controlsfx.glyphfont.Glyph;
import org.girod.javafx.svgimage.SVGLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;

/**
 * The window opened by the ECX Signer button when setting up a keystore: only ECX Signer, with two ways to bring its
 * xpub across, scanning the QR code it shows or importing the file it writes to a microSD card.
 */
public class ECXSignerImportDialog extends Dialog<Keystore> {
    private static final Logger log = LoggerFactory.getLogger(ECXSignerImportDialog.class);

    private static final double CARD_WIDTH = 280;

    private final ECXSignerImportPane importPane;
    private final Label errorLabel = new Label();

    public ECXSignerImportDialog(Wallet wallet, KeyDerivation requiredDerivation) {
        EventManager.get().register(this);
        setOnHidden(event -> EventManager.get().unregister(this));

        final DialogPane dialogPane = getDialogPane();
        AppServices.setStageIcon(dialogPane.getScene().getWindow());
        dialogPane.getStylesheets().add(AppServices.class.getResource("keystoreimport/ecxsigner.css").toExternalForm());
        dialogPane.getStyleClass().add("ecx-signer-import");
        setTitle("ECX Signer");

        importPane = new ECXSignerImportPane(wallet, requiredDerivation);
        importPane.setErrorHandler(this::showError);
        //Kept in the window, unseen, because the QR scanner opens over the window this pane is in
        importPane.setVisible(false);
        importPane.setManaged(false);

        Label title = new Label("ECX Signer");
        title.getStyleClass().add("ecx-title");
        Label subtitle = new Label("Connect the xpub from your ECX Signer in one of two ways.");
        subtitle.getStyleClass().add("ecx-subtitle");
        subtitle.setWrapText(true);
        VBox titles = new VBox(4, title, subtitle);
        titles.setAlignment(Pos.CENTER_LEFT);
        HBox header = new HBox(16, loadLogo(), titles);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox qrCard = createCard(FontAwesome5.Glyph.CAMERA, "Scan a QR code",
                "On your ECX Signer, choose Load Seed and select your seed (enter it first if it is not loaded), then select Export xpub. " +
                "Click Scan QR Code and hold the QR code up to this computer's camera.",
                "Scan QR Code...", importPane::scanQR);
        VBox sdCard = createCard(FontAwesome5.Glyph.SD_CARD, "Import from a microSD card",
                "On your ECX Signer, export the xpub to a microSD card. Put the card in this computer, " +
                "click Import File and choose the xpub file on the card.",
                "Import File...", importPane::chooseFile);
        HBox cards = new HBox(14, qrCard, sdCard);
        HBox.setHgrow(qrCard, Priority.ALWAYS);
        HBox.setHgrow(sdCard, Priority.ALWAYS);
        qrCard.setMaxWidth(Double.MAX_VALUE);
        sdCard.setMaxWidth(Double.MAX_VALUE);
        //A fixed starting width, so the wrapped instructions are measured at their real width rather than very narrow
        qrCard.setPrefWidth(CARD_WIDTH);
        sdCard.setPrefWidth(CARD_WIDTH);

        errorLabel.getStyleClass().add("ecx-error");
        errorLabel.setWrapText(true);
        errorLabel.managedProperty().bind(errorLabel.visibleProperty());
        errorLabel.setVisible(false);

        VBox content = new VBox(16, header, cards, errorLabel, importPane);
        content.getStyleClass().add("ecx-content");
        dialogPane.setContent(content);

        final ButtonType cancelButtonType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialogPane.getButtonTypes().add(cancelButtonType);
        setResizable(true);
        AppServices.moveToActiveWindowScreen(this);

        //A successful import sets the result directly (see keystoreImported); Cancel gives none
        setResultConverter(dialogButton -> null);
    }

    private VBox createCard(FontAwesome5.Glyph icon, String heading, String text, String buttonText, Runnable action) {
        Glyph glyph = new Glyph(FontAwesome5.FONT_NAME, icon);
        glyph.setFontSize(22);
        glyph.getStyleClass().add("ecx-card-icon");
        Label headingLabel = new Label(heading);
        headingLabel.getStyleClass().add("ecx-card-title");
        Label textLabel = new Label(text);
        textLabel.getStyleClass().add("ecx-card-text");
        textLabel.setWrapText(true);

        Button button = new Button(buttonText);
        button.getStyleClass().add("primary-button");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setOnAction(event -> {
            errorLabel.setVisible(false);
            action.run();
        });

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        VBox card = new VBox(8, glyph, headingLabel, textLabel, spacer, button);
        card.getStyleClass().add("ecx-card");
        return card;
    }

    private Node loadLogo() {
        try {
            URL url = AppServices.class.getResource("/image/walletmodel/ecxsigner.svg");
            if(url != null) {
                return SVGLoader.load(url);
            }
        } catch(Exception e) {
            log.error("Could not load the ECX Signer logo", e);
        }
        return new Region();
    }

    private void showError(String title, String detail) {
        String message = detail == null || detail.isEmpty() ? title : title + ": " + detail;
        errorLabel.setText(message);
        errorLabel.setAccessibleText(message);
        errorLabel.setVisible(true);
    }

    @Subscribe
    public void keystoreImported(KeystoreImportEvent event) {
        setResult(event.getKeystore());
    }
}
