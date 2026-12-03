package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.protocol.*;
import com.sparrowwallet.drongo.psbt.PSBT;
import com.sparrowwallet.drongo.psbt.PSBTInput;
import com.sparrowwallet.drongo.wallet.BlockTransaction;
import com.sparrowwallet.sparrow.UnitFormat;
import com.sparrowwallet.sparrow.io.Config;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Describes the treasury inputs and outputs of a transaction
 */
public class DepositLabels {
    private DepositLabels() {
    }

    public static String getTreasuryLabel(TransactionOutput output) {
        OptionalInt slot = output == null ? OptionalInt.empty() : Drivechain.getSlot(output.getScript());
        return slot.isPresent() ? Drivechain.getName(slot.getAsInt()) + " treasury" : null;
    }

    /**
     * @return true if this is the treasury output of a deposit, with the sidechain address directly after it
     */
    public static boolean isDepositOutput(Transaction transaction, int index) {
        List<TransactionOutput> outputs = transaction.getOutputs();
        if(!Drivechain.isTreasury(outputs.get(index).getScript()) || index + 1 >= outputs.size()) {
            return false;
        }

        byte[] next = outputs.get(index + 1).getScriptBytes();
        return next.length > 0 && (next[0] & 0xff) == ScriptOpCodes.OP_RETURN;
    }

    /**
     * @return the text for a treasury payment in the transaction diagram, including the sidechain address that is credited
     */
    public static String getDescription(Transaction transaction, TransactionOutput output, String label, String treasuryValue) {
        int index = transaction.getOutputs().indexOf(output);
        String address = "";
        if(index >= 0 && isDepositOutput(transaction, index)) {
            List<ScriptChunk> chunks = transaction.getOutputs().get(index + 1).getScript().getChunks();
            if(chunks.size() == 2 && chunks.get(1).getData() != null) {
                String text = new String(chunks.get(1).getData(), java.nio.charset.StandardCharsets.ISO_8859_1);
                address = text.matches("[\\x21-\\x7e]+") ? " address " + text : " (address is not readable)";
            }
        }

        return (label == null ? getTreasuryLabel(output) : label) + address + ", making its treasury " + treasuryValue;
    }

    /**
     * @return what is being deposited if every spent output is known, otherwise just the name of the treasury
     */
    public static String getOutputLabel(Transaction transaction, int index, PSBT psbt, Map<Sha256Hash, BlockTransaction> inputTransactions) {
        TransactionOutput output = transaction.getOutputs().get(index);
        String label = getTreasuryLabel(output);
        if(label == null || !isDepositOutput(transaction, index)) {
            return label;
        }

        long deposit = output.getValue();
        for(int i = 0; i < transaction.getInputs().size(); i++) {
            TransactionOutput spent = getSpentOutput(transaction.getInputs().get(i), i, psbt, inputTransactions);
            if(spent == null) {
                return label;
            }
            if(spent.getScript().equals(output.getScript())) {
                deposit -= spent.getValue();
            }
        }

        if(deposit <= 0) {
            return label;
        }

        UnitFormat format = Config.get().getUnitFormat() == null ? UnitFormat.DOT : Config.get().getUnitFormat();
        return "Deposit " + format.formatBtcValue(deposit) + " ECX to " + Drivechain.getName(Drivechain.getSlot(output.getScript()).getAsInt());
    }

    public static TransactionOutput getSpentOutput(TransactionInput input, int index, PSBT psbt, Map<Sha256Hash, BlockTransaction> inputTransactions) {
        if(psbt != null && index < psbt.getPsbtInputs().size()) {
            PSBTInput psbtInput = psbt.getPsbtInputs().get(index);
            if(psbtInput.getUtxo() != null) {
                return psbtInput.getUtxo();
            }
        }

        BlockTransaction blockTransaction = inputTransactions == null ? null : inputTransactions.get(input.getOutpoint().getHash());
        if(blockTransaction != null && blockTransaction.getTransaction() != null && input.getOutpoint().getIndex() < blockTransaction.getTransaction().getOutputs().size()) {
            return blockTransaction.getTransaction().getOutputs().get((int)input.getOutpoint().getIndex());
        }

        return null;
    }
}
