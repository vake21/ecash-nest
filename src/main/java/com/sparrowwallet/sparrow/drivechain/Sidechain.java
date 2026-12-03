package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.drivechain.Drivechain;

import java.util.Map;

public record Sidechain(int slot, String title) {
    //Sidechains that are active on ECX, but which cannot be used
    private static final Map<Integer, String> BLOCKED = Map.of(131, "There is no software for the Tally sidechain, so anything deposited to it could not be used or withdrawn.");

    public Sidechain {
        //Titles are set by whoever proposed the sidechain
        title = title == null ? "" : title.replaceAll("[^\\x20-\\x7e]", "").trim();
        title = title.length() > 30 ? title.substring(0, 30) : title;
    }

    public String getBlockedReason() {
        return BLOCKED.get(slot);
    }

    @Override
    public String toString() {
        String name = Drivechain.getName(slot);
        return name.equals("Slot " + slot) ? (title.isEmpty() ? name : title + " (slot " + slot + ")") : name + " (slot " + slot + ")";
    }
}
