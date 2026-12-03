package com.sparrowwallet.sparrow.wallet;

import com.sparrowwallet.drongo.KeyPurpose;
import com.sparrowwallet.drongo.drivechain.*;
import com.sparrowwallet.drongo.policy.Policy;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.*;
import com.sparrowwallet.drongo.wallet.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.Map;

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
}
