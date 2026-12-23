package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.Utils;
import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.protocol.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class WithdrawalBundleTest {
    private static final Sidechain THUNDER = new Sidechain(9, "Thunder");
    //A real Thunder bundle, as stored in block 983,348 and as shown
    private static final String STORED_M6ID = "906a8f629f80d5b137f59dea7d916b0be201449349cb12841f72766e9a7f64c6";
    private static final String M6ID = "c6647f9a6e76721f8412cb49934401e20b6b917dea9df537b1d5809f628f6a90";
    private static final WithdrawalBundle.Rules RULES = new WithdrawalBundle.Rules(6048, 12096);

    private static WithdrawalBundle pending(int votes) {
        return new WithdrawalBundle(THUNDER, M6ID, WithdrawalBundle.State.PENDING, votes, 100000, null);
    }

    @Test
    public void status() {
        Assertions.assertEquals(1, pending(6048).getVotesNeeded(RULES));
        Assertions.assertEquals("Approved, waiting for payout", pending(6049).getStatus(RULES, 100001));
        Assertions.assertEquals("Voting, at least 6 weeks more", pending(1).getStatus(RULES, 100001));
        Assertions.assertEquals("Voting, at least an hour more", pending(6048).getStatus(RULES, 112095));
        Assertions.assertEquals("Cannot be approved in time", pending(6048).getStatus(RULES, 112096));
        Assertions.assertEquals("Cannot be approved in time", pending(1).getStatus(RULES, 106049));
        Assertions.assertEquals("Voting, at least 6 weeks more", pending(1).getStatus(RULES, 106048));
        Assertions.assertEquals(0, pending(1).getBlocksLeft(RULES, 200000));
    }

    @Test
    public void parsesPending() throws Exception {
        Assertions.assertEquals(List.of(pending(1445)), EnforcerClient.parsePendingBundles(THUNDER, Map.of("proposals",
                List.of(Map.of("m6id", Map.of("hex", STORED_M6ID), "voteCount", 1445, "proposalHeight", 100000)))));
        Assertions.assertEquals(0, EnforcerClient.parsePendingBundles(THUNDER, Map.of("proposals", List.of(Map.of("m6id", Map.of("hex", STORED_M6ID), "proposalHeight", 1)))).getFirst().votes());
        Assertions.assertTrue(EnforcerClient.parsePendingBundles(THUNDER, Map.of()).isEmpty());
        Assertions.assertThrows(IOException.class, () -> EnforcerClient.parsePendingBundles(THUNDER, Map.of("proposals", List.of(Map.of("m6id", Map.of("hex", "00"))))));
    }

    @Test
    public void parsesFinished() throws Exception {
        Script mine = new Script(Utils.hexToBytes("0014" + "11".repeat(20)));
        Transaction payout = new Transaction();
        payout.addInput(Sha256Hash.ZERO_HASH, 0, new Script(new byte[0]));
        payout.addOutput(900, Drivechain.getTreasuryScript(9));
        payout.addOutput(60, mine);
        payout.addOutput(40, new Script(Utils.hexToBytes("0014" + "22".repeat(20))));

        List<WithdrawalBundle> bundles = EnforcerClient.parseFinishedBundles(THUNDER, Map.of("blocks", List.of(
                block(5, Map.of("deposit", Map.of())),
                block(6, event(Map.of("submitted", Map.of()))),
                block(7, event(Map.of("failed", Map.of()))),
                block(8, event(Map.of("succeeded", Map.of("transaction", Map.of("hex", Utils.bytesToHex(payout.bitcoinSerialize()))))))
        )));
        Assertions.assertEquals(List.of(WithdrawalBundle.State.FAILED, WithdrawalBundle.State.PAID), bundles.stream().map(WithdrawalBundle::state).toList());
        Assertions.assertEquals(List.of(M6ID, M6ID), bundles.stream().map(WithdrawalBundle::m6id).toList());
        Assertions.assertEquals(8, bundles.getLast().height());
        Assertions.assertEquals(100, bundles.getLast().getPaid(null));
        Assertions.assertEquals(60, bundles.getLast().getPaid(Set.of(mine)));
        Assertions.assertEquals(0, bundles.getFirst().getPaid(null));
    }

    private static Map<?, ?> block(int height, Map<?, ?> event) {
        return Map.of("blockHeaderInfo", Map.of("height", height), "blockInfo", Map.of("events", List.of(event)));
    }

    private static Map<?, ?> event(Map<?, ?> event) {
        return Map.of("withdrawalBundle", Map.of("m6id", Map.of("hex", STORED_M6ID), "event", event));
    }
}
