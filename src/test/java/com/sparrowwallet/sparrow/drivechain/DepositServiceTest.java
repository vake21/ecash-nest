package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.drivechain.Treasury;
import com.sparrowwallet.drongo.protocol.*;
import com.sparrowwallet.sparrow.net.ScriptHashTx;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

public class DepositServiceTest {
    private static final String TXID = "8626422f5ffa61d06cf333ccd7b44f21c3b07c1c44baed2829beb92dc2905811";
    private static final Sidechain THUNDER = new Sidechain(9, "Thunder");

    @Test
    public void parsesEnforcerResponses() throws Exception {
        EnforcerClient.Ctip ctip = EnforcerClient.parseCtip(Map.of("ctip", Map.of("txid", Map.of("hex", TXID), "value", "3383363020", "sequenceNumber", "20"))).orElseThrow();
        Assertions.assertEquals(new EnforcerClient.Ctip(Sha256Hash.wrap(TXID), 0, 3383363020L), ctip);
        Assertions.assertEquals(1, EnforcerClient.parseCtip(Map.of("ctip", Map.of("txid", Map.of("hex", TXID), "vout", 1, "value", "1"))).orElseThrow().index());
        Assertions.assertTrue(EnforcerClient.parseCtip(Map.of()).isEmpty());
        for(Map<?, ?> bad : List.of(Map.of("ctip", "x"), Map.of("ctip", Map.of()), Map.of("ctip", Map.of("txid", Map.of("hex", "zz"))), Map.of("ctip", Map.of("txid", Map.of("hex", TXID), "value", "1.5")))) {
            Assertions.assertThrows(IOException.class, () -> EnforcerClient.parseCtip(bad), bad.toString());
        }

        List<Sidechain> sidechains = EnforcerClient.parseSidechains(Map.of("sidechains", List.of(
                Map.of("sidechainNumber", 9, "activationHeight", 978324, "declaration", Map.of("v0", Map.of("title", "Thunder"))),
                Map.of("sidechainNumber", 200, "activationHeight", 1, "declaration", Map.of("v0", Map.of("title", "Odd\n‮name"))),
                Map.of("sidechainNumber", 10))));
        Assertions.assertEquals(List.of("Thunder (slot 9)", "Oddname (slot 200)"), sidechains.stream().map(Sidechain::toString).toList());
        Assertions.assertNotNull(new Sidechain(131, "Tally").getBlockedReason());
        Assertions.assertNull(THUNDER.getBlockedReason());
    }

    @Test
    public void historyMustEndWithTheTreasury() throws Exception {
        ScriptHashTx old = new ScriptHashTx(100, "00".repeat(32), null), current = new ScriptHashTx(101, TXID, null);
        Sha256Hash txid = Sha256Hash.wrap(TXID);
        EnforcerClient.Ctip ctip = new EnforcerClient.Ctip(txid, 0, 5000);
        Function<Sha256Hash, Transaction> none = _ -> null;
        DepositService.checkHistory(List.of(old, current), ctip, none, THUNDER);
        DepositService.checkHistory(List.of(), null, none, THUNDER);
        Assertions.assertThrows(IOException.class, () -> DepositService.checkHistory(List.of(current, old), ctip, none, THUNDER));
        Assertions.assertThrows(IOException.class, () -> DepositService.checkHistory(List.of(), ctip, none, THUNDER));
        Assertions.assertThrows(IOException.class, () -> DepositService.checkHistory(List.of(old), null, none, THUNDER));

        //An unconfirmed spend of the current treasury blocks a new deposit, as does one that cannot be fetched
        Transaction competing = spending(txid, 0);
        Transaction invalid = spending(Sha256Hash.wrap("22".repeat(32)), 0);
        for(int height : new int[] {0, -1}) {
            ScriptHashTx pending = new ScriptHashTx(height, competing.getTxId().toString(), null);
            Assertions.assertThrows(DepositService.SidechainBusyException.class, () -> DepositService.checkHistory(List.of(current, pending), ctip, _ -> competing, THUNDER));
            Assertions.assertThrows(DepositService.SidechainBusyException.class, () -> DepositService.checkHistory(List.of(current, pending), ctip, none, THUNDER));
            Assertions.assertThrows(IOException.class, () -> DepositService.checkHistory(List.of(current, pending), null, _ -> competing, THUNDER));
            //One paying to the treasury script without spending the treasury can never be mined, so is ignored
            ScriptHashTx stuck = new ScriptHashTx(height, invalid.getTxId().toString(), null);
            DepositService.checkHistory(List.of(old, current, stuck), ctip, _ -> invalid, THUNDER);
            //Spending another output of the treasury transaction is not spending the treasury
            DepositService.checkHistory(List.of(old, current, stuck), ctip, _ -> spending(txid, 1), THUNDER);
        }
    }

    private static Transaction spending(Sha256Hash txid, int index) {
        Transaction transaction = new Transaction();
        transaction.addInput(txid, index, new Script(new byte[0]));
        transaction.addOutput(6000, Drivechain.getTreasuryScript(9));
        return transaction;
    }

    @Test
    public void treasuryIsVerified() throws Exception {
        Transaction transaction = transaction(5000);
        EnforcerClient.Ctip ctip = new EnforcerClient.Ctip(transaction.getTxId(), 0, 5000);
        Assertions.assertEquals(5000, DepositService.getTreasury(9, ctip, transaction).getValue());
        Assertions.assertThrows(IOException.class, () -> DepositService.getTreasury(9, ctip, null));
        Assertions.assertThrows(IOException.class, () -> DepositService.getTreasury(9, ctip, transaction(5001)));
        Assertions.assertThrows(IOException.class, () -> DepositService.getTreasury(8, ctip, transaction));
        Assertions.assertThrows(IOException.class, () -> DepositService.getTreasury(9, new EnforcerClient.Ctip(transaction.getTxId(), 1, 5000), transaction));
        Assertions.assertThrows(IOException.class, () -> DepositService.getTreasury(9, new EnforcerClient.Ctip(transaction.getTxId(), 0, 4999), transaction));

        Optional<Treasury> treasury = Optional.of(new Treasury(9, transaction, 0));
        Assertions.assertTrue(DepositService.isCurrent(deposit(transaction.getTxId(), 6000), 9, treasury));
        Assertions.assertFalse(DepositService.isCurrent(deposit(transaction.getTxId(), 5000), 9, treasury));
        Assertions.assertFalse(DepositService.isCurrent(deposit(Sha256Hash.ZERO_HASH, 6000), 9, treasury));
    }

    @Test
    public void labelsShowTheDepositNotTheTreasury() {
        Transaction parent = transaction(5000);
        Transaction deposit = deposit(parent.getTxId(), 100_005_000);
        Assertions.assertFalse(DepositLabels.isDepositOutput(deposit, 0));
        Assertions.assertEquals("Thunder treasury", DepositLabels.getOutputLabel(deposit, 0, null, null));

        deposit.addOutput(0, new Script(com.sparrowwallet.drongo.Utils.hexToBytes("6a03414243")));
        Map<Sha256Hash, com.sparrowwallet.drongo.wallet.BlockTransaction> inputs = Map.of(parent.getTxId(), new com.sparrowwallet.drongo.wallet.BlockTransaction(parent.getTxId(), 1, null, 0L, parent));
        Assertions.assertTrue(DepositLabels.isDepositOutput(deposit, 0));
        Assertions.assertEquals("Thunder treasury", DepositLabels.getOutputLabel(deposit, 0, null, null));
        Assertions.assertEquals("Deposit 1.00 ECX to Thunder", DepositLabels.getOutputLabel(deposit, 0, null, inputs).replace("Deposit 1 ", "Deposit 1.00 "));
        Assertions.assertEquals("X address ABC, making its treasury V", DepositLabels.getDescription(deposit, deposit.getOutputs().get(0), "X", "V"));
    }

    private static Transaction transaction(long value) {
        return deposit(Sha256Hash.ZERO_HASH, value);
    }

    private static Transaction deposit(Sha256Hash spends, long value) {
        Transaction transaction = new Transaction();
        transaction.addInput(spends, 0, new Script(new byte[0]));
        transaction.addOutput(value, Drivechain.getTreasuryScript(9));
        return new Transaction(transaction.bitcoinSerialize());
    }

    private static final Sha256Hash CTIP_TXID = Sha256Hash.wrap("1111111111111111111111111111111111111111111111111111111111111111");
    private static final EnforcerClient.Ctip NODE_CTIP = new EnforcerClient.Ctip(CTIP_TXID, 0, 11649412184L);

    private static Map<String, Object> txOut(String scriptHex, Object value) {
        return Map.of("value", value, "scriptPubKey", Map.of("hex", scriptHex));
    }

    private static void checkNode(Map<String, Object> unspent, String spender) throws IOException {
        DepositService.checkNode(NODE_CTIP, 9, outpoint -> {
            Assertions.assertEquals(new DepositService.Outpoint(CTIP_TXID, 0), outpoint);
            return unspent;
        }, outpoint -> spender, THUNDER);
    }

    @Test
    public void nodeTreasuryUnspent() throws IOException {
        //As the node's JSON gives it: a decimal number of ECX, which may be read as a Double or a BigDecimal
        checkNode(txOut("b7010951", 116.49412184), null);
        checkNode(txOut("b7010951", new java.math.BigDecimal("116.49412184")), null);
    }

    @Test
    public void nodeTreasuryWaitingSpend() {
        IOException e = Assertions.assertThrows(DepositService.SidechainBusyException.class, () -> checkNode(null, "2222222222222222222222222222222222222222222222222222222222222222"));
        Assertions.assertTrue(e.getMessage().startsWith("Another deposit to or withdrawal from Thunder"), e.getMessage());
    }

    @Test
    public void nodeTreasurySpentInBlock() {
        IOException e = Assertions.assertThrows(IOException.class, () -> checkNode(null, null));
        //Disagreement is not shown as the sidechain being busy
        Assertions.assertFalse(e instanceof DepositService.SidechainBusyException);
        Assertions.assertTrue(e.getMessage().startsWith("The enforcer and the node do not agree"), e.getMessage());
    }

    @Test
    public void nodeTreasuryWrongScriptOrValue() {
        //zSide's treasury script, not Thunder's
        Assertions.assertThrows(IOException.class, () -> checkNode(txOut("b7016251", 116.49412184), null));
        Assertions.assertThrows(IOException.class, () -> checkNode(txOut("b7010951", 116.49412183), null));
        Assertions.assertThrows(IOException.class, () -> checkNode(Map.of("value", 1.0), null));
    }

    @Test
    public void nodeNoTreasuryYet() throws IOException {
        DepositService.checkNode(null, 9, outpoint -> { throw new AssertionError("not asked"); }, outpoint -> { throw new AssertionError("not asked"); }, THUNDER);
    }

    @Test
    public void spendingTxid() {
        Assertions.assertNull(DepositService.getSpendingTxid(null));
        Assertions.assertNull(DepositService.getSpendingTxid(List.of(Map.of("txid", "aa", "vout", 0))));
        Assertions.assertEquals("bb", DepositService.getSpendingTxid(List.of(Map.of("txid", "aa", "vout", 0, "spendingtxid", "bb"))));
    }
}
