package com.sparrowwallet.sparrow.event;

import com.sparrowwallet.drongo.wallet.BlockTransactionHashIndex;
import com.sparrowwallet.drongo.wallet.Wallet;

import java.util.List;

/**
 * Asks the Deposit screen to make its deposit from these coins only, as chosen on the UTXOs tab
 */
public class DepositUtxosEvent {
    private final Wallet wallet;
    private final List<BlockTransactionHashIndex> utxos;

    public DepositUtxosEvent(Wallet wallet, List<BlockTransactionHashIndex> utxos) {
        this.wallet = wallet;
        this.utxos = utxos;
    }

    public Wallet getWallet() {
        return wallet;
    }

    public List<BlockTransactionHashIndex> getUtxos() {
        return utxos;
    }
}
