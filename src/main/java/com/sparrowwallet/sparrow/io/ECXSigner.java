package com.sparrowwallet.sparrow.io;

import com.sparrowwallet.drongo.wallet.WalletModel;

/**
 * ECX Signer, the air-gapped eCash signing device (a SeedSigner fork). It exports the same xpub QR as SeedSigner,
 * so it reads it the same way; it has its own entry so the keystore shows the ECX Signer name and logo.
 */
public class ECXSigner extends SpecterDIY {
    @Override
    public String getName() {
        return "ECX Signer";
    }

    @Override
    public String getKeystoreImportDescription(int account) {
        return "Import the QR created on your ECX Signer: in Load Seed, select your seed (enter it first if it is not loaded), then select Export xpub.";
    }

    @Override
    public WalletModel getWalletModel() {
        return WalletModel.ECX_SIGNER;
    }

    @Override
    public boolean isFileFormatAvailable() {
        return false;
    }
}
