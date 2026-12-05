package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.protocol.*;
import com.sparrowwallet.drongo.wallet.BlockTransaction;
import com.sparrowwallet.drongo.wallet.Wallet;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

/**
 * Finds the deposits to sidechains that a wallet has made, from the wallet's own transaction history
 */
public final class PastDeposits {
    private PastDeposits() {
    }

    /**
     * A deposit made by the wallet
     *
     * @param amount what was added to the sidechain's treasury, or null where the previous treasury is not known yet
     * @param fee the transaction fee, or null where an input's value is not known yet
     * @param height the block height, or 0 or less while waiting to be confirmed
     * @param date the block's time, or null while waiting to be confirmed
     */
    public record PastDeposit(BlockTransaction blockTransaction, int slot, String sidechainAddress, Long amount, Long fee,
                              int height, Date date) {
        public Sha256Hash txid() {
            return blockTransaction.getHash();
        }

        public boolean isConfirmed() {
            return height > 0;
        }
    }

    /**
     * @param wallet the wallet whose deposits to find
     * @param otherTransactions returns transactions that are not the wallet's own, such as the one holding the treasury a deposit spent,
     *                          or null where one is not known
     * @return the wallet's deposits, newest first, with those still waiting to be confirmed at the top
     */
    public static List<PastDeposit> find(Wallet wallet, Function<Sha256Hash, Transaction> otherTransactions) {
        Map<Sha256Hash, BlockTransaction> walletTransactions = wallet.getWalletTransactions();
        List<PastDeposit> deposits = new ArrayList<>();
        for(BlockTransaction blockTransaction : walletTransactions.values()) {
            Transaction transaction = blockTransaction.getTransaction();
            if(transaction == null || !Drivechain.isDeposit(transaction) || !spendsFromWallet(wallet, transaction)) {
                continue;
            }

            int depositIndex = getDepositIndex(transaction);
            TransactionOutput treasuryOutput = transaction.getOutputs().get(depositIndex);
            int slot = Drivechain.getSlot(treasuryOutput.getScript()).orElseThrow();

            Long inputTotal = 0L;
            Long previousTreasuryValue = 0L;
            for(TransactionInput input : transaction.getInputs()) {
                TransactionOutput spent = getSpentOutput(input, walletTransactions, otherTransactions);
                if(spent == null) {
                    inputTotal = null;
                    //Without the spent output, it cannot be told whether this is the treasury input or not
                    previousTreasuryValue = null;
                    continue;
                }
                if(inputTotal != null) {
                    inputTotal += spent.getValue();
                }
                if(Drivechain.isTreasury(spent.getScript()) && previousTreasuryValue != null) {
                    previousTreasuryValue += spent.getValue();
                }
            }

            long outputTotal = transaction.getOutputs().stream().mapToLong(TransactionOutput::getValue).sum();
            Long fee = inputTotal == null ? null : inputTotal - outputTotal;
            Long amount = previousTreasuryValue == null ? null : treasuryOutput.getValue() - previousTreasuryValue;

            deposits.add(new PastDeposit(blockTransaction, slot, getSidechainAddress(transaction, depositIndex), amount, fee,
                    blockTransaction.getHeight(), blockTransaction.getHeight() > 0 ? blockTransaction.getDate() : null));
        }

        deposits.sort(Comparator.comparingInt((PastDeposit deposit) -> deposit.isConfirmed() ? deposit.height() : Integer.MAX_VALUE).reversed()
                .thenComparing(deposit -> deposit.txid().toString()));
        return deposits;
    }

    /**
     * @return the transactions not in the wallet that are needed to show the deposits' amounts and fees
     */
    public static Set<Sha256Hash> getMissingTransactions(Wallet wallet, Function<Sha256Hash, Transaction> otherTransactions) {
        Map<Sha256Hash, BlockTransaction> walletTransactions = wallet.getWalletTransactions();
        Set<Sha256Hash> missing = new LinkedHashSet<>();
        for(BlockTransaction blockTransaction : walletTransactions.values()) {
            Transaction transaction = blockTransaction.getTransaction();
            if(transaction == null || !Drivechain.isDeposit(transaction) || !spendsFromWallet(wallet, transaction)) {
                continue;
            }
            for(TransactionInput input : transaction.getInputs()) {
                if(getSpentOutput(input, walletTransactions, otherTransactions) == null) {
                    missing.add(input.getOutpoint().getHash());
                }
            }
        }
        return missing;
    }

    private static boolean spendsFromWallet(Wallet wallet, Transaction transaction) {
        return transaction.getInputs().stream().anyMatch(wallet::isWalletTxo);
    }

    private static int getDepositIndex(Transaction transaction) {
        for(int i = 0; i < transaction.getOutputs().size(); i++) {
            if(DepositLabels.isDepositOutput(transaction, i)) {
                return i;
            }
        }
        throw new IllegalArgumentException("Not a deposit");
    }

    private static TransactionOutput getSpentOutput(TransactionInput input, Map<Sha256Hash, BlockTransaction> walletTransactions,
                                                    Function<Sha256Hash, Transaction> otherTransactions) {
        Sha256Hash hash = input.getOutpoint().getHash();
        int index = (int)input.getOutpoint().getIndex();
        BlockTransaction walletTransaction = walletTransactions.get(hash);
        Transaction spent = walletTransaction != null ? walletTransaction.getTransaction() : otherTransactions.apply(hash);
        return spent == null || index >= spent.getOutputs().size() ? null : spent.getOutputs().get(index);
    }

    /**
     * @return the sidechain address in the OP_RETURN after the treasury output, or null if it is not readable
     */
    static String getSidechainAddress(Transaction transaction, int depositIndex) {
        List<ScriptChunk> chunks = transaction.getOutputs().get(depositIndex + 1).getScript().getChunks();
        if(chunks.size() == 2 && chunks.get(1).getData() != null) {
            String text = new String(chunks.get(1).getData(), StandardCharsets.ISO_8859_1);
            return text.matches("[\\x21-\\x7e]+") ? text : null;
        }
        return null;
    }
}
