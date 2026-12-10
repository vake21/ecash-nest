package com.sparrowwallet.sparrow.control;

import com.sparrowwallet.drongo.KeyDerivation;
import com.sparrowwallet.drongo.wallet.Wallet;
import com.sparrowwallet.sparrow.io.ECXSigner;
import javafx.scene.control.Button;
import javafx.scene.control.Control;

import java.util.function.BiConsumer;

/**
 * Does the reading for the ECX Signer import window: scanning the xpub QR code or reading the xpub file from a microSD
 * card, using the same code as the other airgapped devices. It is not shown itself; the window shows the choices and
 * any error. A successful import posts a KeystoreImportEvent, as the other panes do.
 */
public class ECXSignerImportPane extends FileKeystoreImportPane {
    private BiConsumer<String, String> errorHandler;

    public ECXSignerImportPane(Wallet wallet, KeyDerivation requiredDerivation) {
        super(wallet, new ECXSigner(), requiredDerivation);
    }

    public void setErrorHandler(BiConsumer<String, String> errorHandler) {
        this.errorHandler = errorHandler;
    }

    @Override
    protected Control createButton() {
        //The window has its own buttons; this one only exists because the import code enables and disables it
        importButton = new Button();
        return importButton;
    }

    public void scanQR() {
        importQR();
    }

    public void chooseFile() {
        importFile();
    }

    @Override
    protected void setError(String title, String detail) {
        if(errorHandler != null) {
            errorHandler.accept(title, detail);
        }
    }
}
