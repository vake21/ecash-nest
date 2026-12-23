package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.protocol.Script;
import com.sparrowwallet.drongo.protocol.Transaction;
import com.sparrowwallet.drongo.drivechain.Drivechain;

import java.util.Set;

/**
 * A withdrawal bundle (BIP300 M3). Only its fingerprint, the M6id, is in the chain until it is paid.
 *
 * @param m6id in display order, the reverse of the bytes in the block
 * @param height the height it was proposed, or for a finished bundle, the height it finished
 * @param payout the transaction that paid it, or null
 */
public record WithdrawalBundle(Sidechain sidechain, String m6id, State state, int votes, int height, Transaction payout) {
    public enum State {
        PENDING, PAID, FAILED
    }

    /**
     * @param threshold the number of votes that must be exceeded
     * @param maxAge the bundle fails once it is older than this number of blocks
     */
    public record Rules(int threshold, int maxAge) {
        public int votesRequired() {
            return threshold + 1;
        }
    }

    public int getVotesNeeded(Rules rules) {
        return Math.max(0, rules.votesRequired() - votes);
    }

    /**
     * @return the number of blocks in which it can still be voted for or paid
     */
    public int getBlocksLeft(Rules rules, int tipHeight) {
        return Math.max(0, height + rules.maxAge() - tipHeight);
    }

    public String getStatus(Rules rules, int tipHeight) {
        if(state == State.PAID) {
            return "Paid";
        }
        if(state == State.FAILED) {
            return "Failed";
        }

        int needed = getVotesNeeded(rules);
        int left = getBlocksLeft(rules, tipHeight);
        if(needed == 0) {
            return "Approved, waiting for payout";
        }
        //A block can add at most one vote
        return needed > left ? "Cannot be approved in time" : "Voting, at least " + getDuration(needed) + " more";
    }

    /**
     * @return what the payout sends to the given scripts, or to everyone if they are null
     */
    public long getPaid(Set<Script> scripts) {
        return payout == null ? 0L : payout.getOutputs().stream()
                .filter(output -> !Drivechain.isTreasury(output.getScript()) && (scripts == null || scripts.contains(output.getScript())))
                .mapToLong(output -> output.getValue()).sum();
    }

    /**
     * Assumes 10 minute blocks
     */
    public static String getDuration(int blocks) {
        if(blocks < 6) {
            return "an hour";
        }

        long hours = blocks / 6;
        if(hours < 48) {
            return hours == 1 ? "an hour" : hours + " hours";
        }

        long days = hours / 24;
        return days < 21 ? days + " days" : Math.round(days / 7.0) + " weeks";
    }
}
