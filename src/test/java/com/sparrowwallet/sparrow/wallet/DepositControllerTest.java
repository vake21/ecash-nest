package com.sparrowwallet.sparrow.wallet;

import com.sparrowwallet.drongo.KeyPurpose;
import com.sparrowwallet.drongo.drivechain.*;
import com.sparrowwallet.drongo.policy.Policy;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.*;
import com.sparrowwallet.drongo.wallet.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.*;

public class DepositControllerTest {
    private static final DepositAddress ADDRESS = new DepositAddress(9, "22uFwvbDDPjiAPuAZozRGjX5Nst6");

    @Test
    public void maxDeposit() throws Exception {
        Wallet wallet = new Wallet();
        wallet.setPolicyType(PolicyType.SINGLE_HD);
        wallet.setScriptType(ScriptType.P2WPKH);
        wallet.getKeystores().add(Keystore.fromSeed(new DeterministicSeed(new byte[16], "", 0), PolicyType.SINGLE_HD, ScriptType.P2WPKH.getDefaultDerivation()));
        wallet.setDefaultPolicy(Policy.getPolicy(PolicyType.SINGLE_HD, ScriptType.P2WPKH, wallet.getKeystores(), null));
        wallet.setStoredBlockHeight(1000);
        wallet.getNode(KeyPurpose.RECEIVE).fillToIndex(3);
        Assertions.assertThrows(InsufficientFundsException.class, () -> DepositController.getMaxDeposit(wallet, ADDRESS, 2, 1, 1000, false, true));

        for(WalletNode node : wallet.getNode(KeyPurpose.RECEIVE).getChildren().stream().limit(2).toList()) {
            Transaction tx = new Transaction();
            tx.addInput(Sha256Hash.ZERO_HASH, node.getIndex(), new Script(new byte[0]));
            tx.addOutput(1_000_000L, wallet.getAddress(node));
            wallet.updateTransactions(Map.of(tx.getTxId(), new BlockTransaction(tx.getTxId(), 900, new Date(), 0L, tx)));
            node.getTransactionOutputs().add(new BlockTransactionHashIndex(tx.getTxId(), 900, new Date(), 0L, 0, 1_000_000L));
        }

        long max = DepositController.getMaxDeposit(wallet, ADDRESS, 2, 1, 1000, false, true);
        Assertions.assertTrue(max < 2_000_000L && max > 1_999_000L, "max " + max);
        Assertions.assertEquals(max, DepositController.getMaxDeposit(wallet, null, 2, 1, 1000, false, true));
        Assertions.assertTrue(DepositController.getMaxDeposit(wallet, ADDRESS, 10, 1, 1000, false, true) < max);

        Transaction parent = new Transaction();
        parent.addInput(Sha256Hash.ZERO_HASH, 7, new Script(new byte[0]));
        parent.addOutput(3_383_363_020L, Drivechain.getTreasuryScript(9));
        WalletTransaction deposit = DepositController.createDeposit(wallet, ADDRESS, new Treasury(9, parent, 0), 1000, true, 2, 1, 1000, false, true);
        Assertions.assertEquals(max, deposit.getPayments().getFirst().getAmount());
        Assertions.assertEquals(2_000_000L, max + deposit.getFee());
        Assertions.assertTrue(deposit.getChangeMap().isEmpty());
    }

    @Test
    public void depositSelectedCoins() throws Exception {
        Wallet wallet = new Wallet();
        wallet.setPolicyType(PolicyType.SINGLE_HD);
        wallet.setScriptType(ScriptType.P2WPKH);
        wallet.getKeystores().add(Keystore.fromSeed(new DeterministicSeed(new byte[16], "", 0), PolicyType.SINGLE_HD, ScriptType.P2WPKH.getDefaultDerivation()));
        wallet.setDefaultPolicy(Policy.getPolicy(PolicyType.SINGLE_HD, ScriptType.P2WPKH, wallet.getKeystores(), null));
        wallet.setStoredBlockHeight(1000);
        wallet.getNode(KeyPurpose.RECEIVE).fillToIndex(3);

        List<BlockTransactionHashIndex> utxos = new ArrayList<>();
        long[] values = {1_000_000L, 2_000_000L, 4_000_000L};
        for(int i = 0; i < values.length; i++) {
            WalletNode node = wallet.getNode(KeyPurpose.RECEIVE).getChildren().stream().skip(i).findFirst().orElseThrow();
            Transaction tx = new Transaction();
            tx.addInput(Sha256Hash.ZERO_HASH, i, new Script(new byte[0]));
            tx.addOutput(values[i], wallet.getAddress(node));
            wallet.updateTransactions(Map.of(tx.getTxId(), new BlockTransaction(tx.getTxId(), 900, new Date(), 0L, tx)));
            BlockTransactionHashIndex utxo = new BlockTransactionHashIndex(tx.getTxId(), 900, new Date(), 0L, 0, values[i]);
            node.getTransactionOutputs().add(utxo);
            utxos.add(utxo);
        }

        Transaction parent = new Transaction();
        parent.addInput(Sha256Hash.ZERO_HASH, 7, new Script(new byte[0]));
        parent.addOutput(3_383_363_020L, Drivechain.getTreasuryScript(9));
        Treasury treasury = new Treasury(9, parent, 0);
        List<BlockTransactionHashIndex> chosen = List.of(utxos.get(0), utxos.get(1));

        //Max with chosen coins: exactly those two, everything less the fee, no change
        long max = DepositController.getMaxDeposit(wallet, ADDRESS, 2, 1, 1000, false, true, chosen);
        Assertions.assertTrue(max < 3_000_000L && max > 2_999_000L, "max " + max);
        WalletTransaction all = DepositController.createDeposit(wallet, ADDRESS, treasury, 1000, true, 2, 1, 1000, false, true, chosen);
        Assertions.assertEquals(Set.copyOf(chosen), all.getSelectedUtxos().keySet());
        Assertions.assertEquals(3_000_000L, all.getPayments().getFirst().getAmount() + all.getFee());
        Assertions.assertTrue(all.getChangeMap().isEmpty());

        //A smaller amount still spends only the chosen coin, with the rest back as change; automatic selection would pick the 4,000,000 coin
        List<BlockTransactionHashIndex> small = List.of(utxos.get(0));
        WalletTransaction part = DepositController.createDeposit(wallet, ADDRESS, treasury, 500_000L, false, 2, 1, 1000, false, true, small);
        Assertions.assertEquals(Set.copyOf(small), part.getSelectedUtxos().keySet());
        Assertions.assertEquals(500_000L, part.getPayments().getFirst().getAmount());
        Assertions.assertFalse(part.getChangeMap().isEmpty());

        //More than the chosen coins hold is refused, even though the wallet has enough
        Assertions.assertThrows(InsufficientFundsException.class,
                () -> DepositController.createDeposit(wallet, ADDRESS, treasury, 1_500_000L, false, 2, 1, 1000, false, true, small));
    }

    @Test
    public void suggestedFeeRate() {
        //Never below the floor, even when the next block is cheap or there are no estimates
        Assertions.assertEquals(5.0, DepositController.getSuggestedFeeRate(Map.of(1, 1.0, 4, 1.0), 1.0, 1.0));
        Assertions.assertEquals(5.0, DepositController.getSuggestedFeeRate(null, 1.0, 1.0));
        //The next block's rate when it is higher, not the slower default target's
        Assertions.assertEquals(12.5, DepositController.getSuggestedFeeRate(Map.of(1, 12.5, 4, 3.0), 1.0, 1.0));
        //The fallback when there is no estimate for the next block
        Assertions.assertEquals(8.0, DepositController.getSuggestedFeeRate(Map.of(4, 3.0), 8.0, 1.0));
        //And never below what nodes will relay
        Assertions.assertEquals(6.0, DepositController.getSuggestedFeeRate(Map.of(1, 2.0), 1.0, 6.0));
    }

    @Test
    public void typicalFee() {
        //203 vB, the size of a real deposit with one wallet input
        Assertions.assertEquals(203, DepositController.getTypicalFee(1.0));
        Assertions.assertEquals(1015, DepositController.getTypicalFee(5.0));
        Assertions.assertEquals(305, DepositController.getTypicalFee(1.5));
    }
}
