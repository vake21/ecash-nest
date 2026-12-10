package com.sparrowwallet.sparrow.io;

import com.google.common.io.CharStreams;
import com.sparrowwallet.drongo.OutputDescriptor;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.ScriptType;
import com.sparrowwallet.drongo.wallet.Keystore;
import com.sparrowwallet.drongo.wallet.KeystoreSource;
import com.sparrowwallet.drongo.wallet.Wallet;
import com.sparrowwallet.drongo.wallet.WalletModel;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * ECX Signer, the air-gapped eCash signing device (a SeedSigner fork). Its xpub QR code is read the same way as
 * SeedSigner's. An xpub file from its microSD card may hold the same key text ([fingerprint/path]xpub) or a full
 * output descriptor such as wpkh([fingerprint/path]xpub/<0;1>/*).
 */
public class ECXSigner extends SpecterDIY {
    @Override
    public Keystore getKeystore(PolicyType policyType, ScriptType scriptType, InputStream inputStream, String password) throws ImportException {
        String text;
        try {
            text = CharStreams.toString(new InputStreamReader(inputStream, StandardCharsets.UTF_8)).replace("﻿", "").trim();
        } catch(Exception e) {
            throw new ImportException("Could not read the " + getName() + " file", e);
        }

        if(text.isEmpty()) {
            throw new ImportException("The " + getName() + " file is empty.");
        }

        if(!text.contains("(")) {
            //Just the key with its origin, as in the QR code
            return super.getKeystore(policyType, scriptType, new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), password);
        }

        //A full output descriptor
        Wallet wallet;
        try {
            OutputDescriptor outputDescriptor = OutputDescriptor.getOutputDescriptor(text);
            outputDescriptor.verifyStandardChildDerivations();
            wallet = outputDescriptor.toWallet();
        } catch(Exception e) {
            throw new ImportException("Error reading the " + getName() + " file", e);
        }

        if(wallet.getKeystores().size() != 1) {
            throw new ImportException("The " + getName() + " file holds " + wallet.getKeystores().size() + " keys; expected the xpub of a single seed.");
        }
        if(scriptType != null && wallet.getScriptType() != null && wallet.getScriptType() != scriptType) {
            throw new ImportException("The " + getName() + " file is for " + wallet.getScriptType().getDescription() + ", but this wallet uses " +
                    scriptType.getDescription() + ". Export the xpub for " + scriptType.getDescription() + " on the device.");
        }

        Keystore keystore = wallet.getKeystores().getFirst();
        keystore.setLabel(getName());
        keystore.setWalletModel(getWalletModel());
        keystore.setSource(KeystoreSource.HW_AIRGAPPED);
        return keystore;
    }

    @Override
    public String getName() {
        return "ECX Signer";
    }

    @Override
    public String getKeystoreImportDescription(int account) {
        return "Import the xpub from your ECX Signer: in Load Seed, select your seed (enter it first if it is not loaded), then select Export xpub " +
                "and scan the QR code, or import the xpub file it wrote to a microSD card.";
    }

    @Override
    public WalletModel getWalletModel() {
        return WalletModel.ECX_SIGNER;
    }

    @Override
    public boolean isFileFormatAvailable() {
        return true;
    }
}
