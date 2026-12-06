package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.drivechain.Treasury;
import com.sparrowwallet.drongo.protocol.Sha256Hash;
import com.sparrowwallet.drongo.protocol.Transaction;
import com.sparrowwallet.drongo.protocol.TransactionInput;
import com.sparrowwallet.drongo.protocol.TransactionOutput;
import com.sparrowwallet.drongo.wallet.BlockTransaction;
import com.sparrowwallet.drongo.Utils;
import com.sparrowwallet.sparrow.io.Config;
import com.sparrowwallet.sparrow.net.ElectrumServer;
import com.sparrowwallet.sparrow.net.ServerType;
import com.sparrowwallet.sparrow.net.cormorant.Cormorant;
import com.sparrowwallet.sparrow.net.cormorant.bitcoind.BitcoindClientService;
import com.sparrowwallet.sparrow.net.ScriptHashTx;
import com.sparrowwallet.sparrow.net.ServerException;
import javafx.concurrent.Service;
import javafx.concurrent.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.function.Function;

/**
 * Finds the current treasury of a sidechain. The enforcer and the Electrum server must agree on it.
 */
public class DepositService {
    private static final Logger log = LoggerFactory.getLogger(DepositService.class);

    private final EnforcerClient enforcerClient = new EnforcerClient();

    /**
     * Another deposit to or withdrawal from the sidechain is waiting to be confirmed, and only one can be made per block
     */
    public static class SidechainBusyException extends IOException {
        public SidechainBusyException(Sidechain sidechain) {
            super("Another deposit to or withdrawal from " + sidechain + " is waiting to be confirmed. Only one can be made at a time, so try again after the next block.");
        }
    }

    public record SidechainState(Sidechain sidechain, Optional<Treasury> treasury) {
    }

    public SidechainState getState(int slot) throws IOException, ServerException {
        Sidechain sidechain = enforcerClient.getSidechains().stream().filter(s -> s.slot() == slot).findFirst()
                .orElseThrow(() -> new IOException("Sidechain " + slot + " is not active on ECX, so it cannot be deposited to."));
        if(sidechain.getBlockedReason() != null) {
            throw new IOException(sidechain.getBlockedReason());
        }

        ElectrumServer electrumServer = new ElectrumServer();
        Optional<EnforcerClient.Ctip> optCtip = enforcerClient.getCtip(slot);
        Cormorant cormorant = ElectrumServer.getCormorant();
        if(Config.get().getServerType() == ServerType.BITCOIN_CORE && cormorant != null && cormorant.isRunning()) {
            //Connected to a node rather than an Electrum server, which only knows the history of this app's own wallets, so ask the node instead
            BitcoindClientService node = cormorant.getBitcoindClient().getBitcoindService();
            checkNode(optCtip.orElse(null), slot, outpoint -> node.getTxOut(outpoint.txid().toString(), outpoint.index(), true),
                    outpoint -> getSpendingTxid(node.getTxSpendingPrevout(List.of(Map.of("txid", outpoint.txid().toString(), "vout", outpoint.index())))), sidechain);
        } else {
            List<ScriptHashTx> history = electrumServer.getScriptHistory(Drivechain.getTreasuryScript(slot));
            checkHistory(history, optCtip.orElse(null), txid -> {
                try {
                    BlockTransaction unconfirmed = electrumServer.getTransaction(txid);
                    return unconfirmed == null ? null : unconfirmed.getTransaction();
                } catch(ServerException e) {
                    log.warn("Could not fetch unconfirmed treasury transaction " + txid, e);
                    return null;
                }
            }, sidechain);
        }
        if(optCtip.isEmpty()) {
            return new SidechainState(sidechain, Optional.empty());
        }

        EnforcerClient.Ctip ctip = optCtip.get();
        BlockTransaction blockTransaction = electrumServer.getTransaction(ctip.txid());
        return new SidechainState(sidechain, Optional.of(getTreasury(slot, ctip, blockTransaction == null ? null : blockTransaction.getTransaction())));
    }

    /**
     * The confirmed history of the treasury script must end with the transaction that the enforcer says created the current treasury,
     * and no unconfirmed transaction may already spend that treasury. An unconfirmed transaction that pays to the treasury script
     * without spending the current treasury is not a valid deposit, can never be mined, and so does not block a new one.
     *
     * @param unconfirmedTx returns an unconfirmed transaction by txid, or null where it could not be fetched
     */
    static void checkHistory(List<ScriptHashTx> history, EnforcerClient.Ctip ctip, Function<Sha256Hash, Transaction> unconfirmedTx, Sidechain sidechain) throws IOException {
        for(ScriptHashTx tx : history) {
            if(tx.height > 0) {
                continue;
            }
            Transaction transaction = ctip == null ? null : unconfirmedTx.apply(Sha256Hash.wrap(tx.tx_hash));
            boolean spendsTreasury = transaction == null || transaction.getInputs().stream()
                    .anyMatch(input -> input.getOutpoint().getHash().equals(ctip.txid()) && input.getOutpoint().getIndex() == ctip.index());
            if(spendsTreasury) {
                throw new SidechainBusyException(sidechain);
            }
            log.info("Ignoring unconfirmed transaction " + tx.tx_hash + " to the " + sidechain + " treasury, which does not spend the current treasury and so cannot be mined");
        }

        Sha256Hash ctipTxid = ctip == null ? null : ctip.txid();
        List<ScriptHashTx> confirmed = history.stream().filter(tx -> tx.height > 0).toList();
        String last = confirmed.isEmpty() ? null : confirmed.getLast().tx_hash;
        if(ctipTxid == null ? last != null : !ctipTxid.toString().equals(last)) {
            throw new IOException("The enforcer and the server do not agree on the current treasury of " + sidechain + ". One may be behind the other, so try again shortly.");
        }
    }

    public record Outpoint(Sha256Hash txid, int index) {
    }

    /**
     * The check made when connected to a node: the output the enforcer says holds the treasury must still be unspent, counting transactions
     * waiting in the node's mempool, and must be this sidechain's treasury holding the value the enforcer gives. A node needs no index for this.
     * Without a treasury yet, there is nothing to check: unlike an Electrum server, a node cannot list waiting first deposits to a sidechain.
     *
     * @param txOut returns the node's gettxout result for an outpoint, counting the mempool, or null where it is spent
     * @param spendingTxid returns the txid of a mempool transaction spending an outpoint, or null where there is none
     */
    static void checkNode(EnforcerClient.Ctip ctip, int slot, Function<Outpoint, Map<String, Object>> txOut, Function<Outpoint, String> spendingTxid,
                          Sidechain sidechain) throws IOException {
        if(ctip == null) {
            return;
        }

        Outpoint outpoint = new Outpoint(ctip.txid(), ctip.index());
        Map<String, Object> unspent = txOut.apply(outpoint);
        if(unspent == null) {
            if(spendingTxid.apply(outpoint) != null) {
                throw new SidechainBusyException(sidechain);
            }
            throw new IOException("The enforcer and the node do not agree on the current treasury of " + sidechain + ". One may be behind the other, so try again shortly.");
        }

        try {
            String script = (String)((Map<?, ?>)unspent.get("scriptPubKey")).get("hex");
            long value = new BigDecimal(unspent.get("value").toString()).movePointRight(8).longValueExact();
            if(!Utils.bytesToHex(Drivechain.getTreasuryScript(slot).getProgram()).equals(script) || value != ctip.value()) {
                throw new IOException("The enforcer and the node do not agree on the current treasury of " + sidechain + ". One may be behind the other, so try again shortly.");
            }
        } catch(RuntimeException e) {
            throw new IOException("The node returned an invalid treasury output for " + sidechain, e);
        }
    }

    static String getSpendingTxid(List<Map<String, Object>> spending) {
        return spending == null || spending.isEmpty() || !(spending.getFirst().get("spendingtxid") instanceof String txid) ? null : txid;
    }

    static Treasury getTreasury(int slot, EnforcerClient.Ctip ctip, Transaction transaction) throws IOException {
        try {
            if(transaction == null || !transaction.calculateTxId(false).equals(ctip.txid())) {
                throw new IllegalArgumentException("The server did not provide the treasury transaction");
            }
            Treasury treasury = new Treasury(slot, transaction, ctip.index());
            if(treasury.getValue() != ctip.value()) {
                throw new IllegalArgumentException("The enforcer's treasury value does not match the transaction");
            }
            return treasury;
        } catch(IllegalArgumentException e) {
            throw new IOException("Could not verify the treasury: " + e.getMessage(), e);
        }
    }

    /**
     * Checks that a deposit still spends the current treasury
     */
    static boolean isCurrent(Transaction deposit, int slot, Optional<Treasury> treasury) {
        if(treasury.isEmpty()) {
            return true;
        }

        Sha256Hash txid = treasury.get().transaction().getTxId();
        long deposited = 0;
        for(TransactionOutput output : deposit.getOutputs()) {
            OptionalInt outputSlot = Drivechain.getSlot(output.getScript());
            if(outputSlot.isPresent() && outputSlot.getAsInt() == slot) {
                deposited = output.getValue() - treasury.get().getValue();
            }
        }

        for(TransactionInput input : deposit.getInputs()) {
            if(input.getOutpoint().getHash().equals(txid) && input.getOutpoint().getIndex() == treasury.get().index()) {
                return deposited > 0;
            }
        }

        return false;
    }

    public enum Status {
        FREE, FIRST_DEPOSIT, BUSY, BLOCKED, UNCHECKED
    }

    /**
     * Whether an active sidechain can take a deposit now
     *
     * @param message why it is blocked or could not be checked, or null
     */
    public record SidechainStatus(Sidechain sidechain, Status status, String message) {
    }

    /**
     * Works out a sidechain's status from checking its treasury
     */
    static SidechainStatus getStatus(Sidechain sidechain, Callable<SidechainState> check) {
        if(sidechain.getBlockedReason() != null) {
            return new SidechainStatus(sidechain, Status.BLOCKED, sidechain.getBlockedReason());
        }
        try {
            SidechainState state = check.call();
            return new SidechainStatus(sidechain, state.treasury().isEmpty() ? Status.FIRST_DEPOSIT : Status.FREE, null);
        } catch(SidechainBusyException e) {
            return new SidechainStatus(sidechain, Status.BUSY, e.getMessage());
        } catch(Exception e) {
            return new SidechainStatus(sidechain, Status.UNCHECKED, e.getMessage());
        }
    }

    /**
     * Lists the sidechains active on ECX, in slot order, each with whether it can take a deposit now
     */
    public static class StatusService extends Service<List<SidechainStatus>> {
        @Override
        protected Task<List<SidechainStatus>> createTask() {
            return new Task<>() {
                @Override
                protected List<SidechainStatus> call() throws Exception {
                    DepositService service = new DepositService();
                    List<Sidechain> sidechains = new ArrayList<>(service.enforcerClient.getSidechains());
                    sidechains.sort(Comparator.comparingInt(Sidechain::slot));
                    List<SidechainStatus> statuses = new ArrayList<>();
                    for(Sidechain sidechain : sidechains) {
                        if(isCancelled()) {
                            break;
                        }
                        statuses.add(getStatus(sidechain, () -> service.getState(sidechain.slot())));
                    }
                    return statuses;
                }
            };
        }
    }

    public static class StateService extends Service<SidechainState> {
        private final int slot;

        public StateService(int slot) {
            this.slot = slot;
        }

        @Override
        protected Task<SidechainState> createTask() {
            return new Task<>() {
                @Override
                protected SidechainState call() throws Exception {
                    return new DepositService().getState(slot);
                }
            };
        }
    }

    /**
     * Fails if the deposit can no longer be made
     */
    public static class CheckService extends Service<Void> {
        private final Transaction deposit;

        public CheckService(Transaction deposit) {
            this.deposit = deposit;
        }

        @Override
        protected Task<Void> createTask() {
            return new Task<>() {
                @Override
                protected Void call() throws Exception {
                    for(TransactionOutput output : deposit.getOutputs()) {
                        OptionalInt slot = Drivechain.getSlot(output.getScript());
                        if(slot.isPresent()) {
                            SidechainState state = new DepositService().getState(slot.getAsInt());
                            if(!isCurrent(deposit, slot.getAsInt(), state.treasury())) {
                                throw new IOException("The treasury of " + state.sidechain() + " has changed since this deposit was created. Nothing was sent. Create the deposit again.");
                            }
                        }
                    }
                    return null;
                }
            };
        }
    }
}
