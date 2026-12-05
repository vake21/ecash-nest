package com.sparrowwallet.sparrow.wallet;

import com.sparrowwallet.drongo.KeyPurpose;
import com.sparrowwallet.drongo.drivechain.DepositAddress;
import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.drivechain.Treasury;
import com.sparrowwallet.drongo.policy.Policy;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.*;
import com.sparrowwallet.drongo.wallet.*;
import com.sparrowwallet.sparrow.drivechain.PastDeposits;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;
import java.util.Map;

public class PastDepositsTest {
    private static final String SIDECHAIN_ADDRESS = "22uFwvbDDPjiAPuAZozRGjX5Nst6";

    @Test
    public void findsDeposits() throws Exception {
        Wallet wallet = fundedWallet();
        Transaction parent = new Transaction();
        parent.addInput(Sha256Hash.ZERO_HASH, 7, new Script(new byte[0]));
        parent.addOutput(3_383_363_020L, Drivechain.getTreasuryScript(98));

        WalletTransaction walletTransaction = DepositController.createDeposit(wallet, new DepositAddress(98, SIDECHAIN_ADDRESS), new Treasury(98, parent, 0), 500_000L, false, 2, 1, 1000, false, true);
        Transaction deposit = walletTransaction.getTransaction();
        Date blockDate = new Date(1_796_498_697_000L);
        wallet.updateTransactions(Map.of(deposit.getTxId(), new BlockTransaction(deposit.getTxId(), 986_898, blockDate, null, deposit)));

        //Without the transaction holding the previous treasury, the amount and fee are not known yet
        List<PastDeposits.PastDeposit> deposits = PastDeposits.find(wallet, _ -> null);
        Assertions.assertEquals(1, deposits.size());
        PastDeposits.PastDeposit found = deposits.getFirst();
        Assertions.assertNull(found.amount());
        Assertions.assertNull(found.fee());
        Assertions.assertEquals(98, found.slot());
        Assertions.assertEquals(SIDECHAIN_ADDRESS, found.sidechainAddress());
        Assertions.assertEquals(986_898, found.height());
        Assertions.assertEquals(blockDate, found.date());
        Assertions.assertTrue(found.isConfirmed());
        Assertions.assertEquals(java.util.Set.of(parent.getTxId()), PastDeposits.getMissingTransactions(wallet, _ -> null));

        //With it, they are
        Map<Sha256Hash, Transaction> others = Map.of(parent.getTxId(), parent);
        found = PastDeposits.find(wallet, others::get).getFirst();
        Assertions.assertEquals(500_000L, found.amount());
        Assertions.assertEquals(walletTransaction.getFee(), found.fee());
        Assertions.assertTrue(PastDeposits.getMissingTransactions(wallet, others::get).isEmpty());

        //A deposit still waiting for a block is listed first, with no date
        Transaction parent2 = new Transaction();
        parent2.addInput(Sha256Hash.ZERO_HASH, 8, new Script(new byte[0]));
        parent2.addOutput(1_000_000L, Drivechain.getTreasuryScript(9));
        Transaction pending = DepositController.createDeposit(wallet, new DepositAddress(9, SIDECHAIN_ADDRESS), new Treasury(9, parent2, 0), 20_000L, false, 2, 1, 1000, false, true).getTransaction();
        wallet.updateTransactions(Map.of(pending.getTxId(), new BlockTransaction(pending.getTxId(), 0, null, null, pending)));
        deposits = PastDeposits.find(wallet, Map.of(parent.getTxId(), parent, parent2.getTxId(), parent2)::get);
        Assertions.assertEquals(2, deposits.size());
        Assertions.assertEquals(9, deposits.getFirst().slot());
        Assertions.assertFalse(deposits.getFirst().isConfirmed());
        Assertions.assertNull(deposits.getFirst().date());
        Assertions.assertEquals(20_000L, deposits.getFirst().amount());
        Assertions.assertEquals(98, deposits.get(1).slot());
    }

    @Test
    public void ignoresOtherTransactions() throws Exception {
        Wallet wallet = fundedWallet();
        //A deposit by someone else that happens to be in history is not this wallet's
        Transaction parent = new Transaction();
        parent.addInput(Sha256Hash.ZERO_HASH, 7, new Script(new byte[0]));
        parent.addOutput(1_000L, Drivechain.getTreasuryScript(98));
        Transaction other = new Transaction();
        other.addInput(parent.getTxId(), 0, new Script(new byte[0]));
        other.addOutput(2_000L, Drivechain.getTreasuryScript(98));
        other.addOutput(0L, new Script(new byte[] {(byte)ScriptOpCodes.OP_RETURN, 2, 'a', 'b'}));
        wallet.updateTransactions(Map.of(other.getTxId(), new BlockTransaction(other.getTxId(), 900, new Date(), null, other)));
        Assertions.assertTrue(PastDeposits.find(wallet, _ -> null).isEmpty());
    }

    private static Wallet fundedWallet() throws Exception {
        Wallet wallet = new Wallet();
        wallet.setPolicyType(PolicyType.SINGLE_HD);
        wallet.setScriptType(ScriptType.P2WPKH);
        wallet.getKeystores().add(Keystore.fromSeed(new DeterministicSeed(new byte[16], "", 0), PolicyType.SINGLE_HD, ScriptType.P2WPKH.getDefaultDerivation()));
        wallet.setDefaultPolicy(Policy.getPolicy(PolicyType.SINGLE_HD, ScriptType.P2WPKH, wallet.getKeystores(), null));
        wallet.setStoredBlockHeight(1000);
        wallet.getNode(KeyPurpose.RECEIVE).fillToIndex(3);
        for(WalletNode node : wallet.getNode(KeyPurpose.RECEIVE).getChildren().stream().limit(2).toList()) {
            Transaction tx = new Transaction();
            tx.addInput(Sha256Hash.ZERO_HASH, node.getIndex(), new Script(new byte[0]));
            tx.addOutput(1_000_000L, wallet.getAddress(node));
            wallet.updateTransactions(Map.of(tx.getTxId(), new BlockTransaction(tx.getTxId(), 900, new Date(), 0L, tx)));
            node.getTransactionOutputs().add(new BlockTransactionHashIndex(tx.getTxId(), 900, new Date(), 0L, 0, 1_000_000L));
        }
        return wallet;
    }
}
