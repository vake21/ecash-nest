package com.sparrowwallet.sparrow.drivechain;

import java.util.Map;
import java.util.Optional;

/**
 * What Swamp Wallet shows for a known sidechain besides its name: a logo, and where to find its own wallet
 *
 * @param logo the file in /image/sidechains, or null to show the name's initial
 * @param link the project's website or repository, or null if none is known
 * @param linkText what the link is called, e.g. GitHub
 */
public record SidechainInfo(String logo, String link, String linkText) {
    private static final String GITHUB = "GitHub";
    private static final String WEBSITE = "Website";

    //Logos and links checked 2026-12-06. The placeholder logos stand in until those projects publish their own.
    private static final Map<Integer, SidechainInfo> KNOWN = Map.of(
            8, new SidechainInfo("solana-placeholder.png", "https://github.com/octobocto/sol-drivechain", GITHUB),
            9, new SidechainInfo("thunder.png", "https://github.com/LayerTwo-Labs/thunder-rust", GITHUB),
            24, new SidechainInfo("elementsplus-placeholder.png", "https://github.com/freewillydev/Elements-plus-node", GITHUB),
            46, new SidechainInfo("flush.png", "https://flush.markets", WEBSITE),
            47, new SidechainInfo("shuttle-placeholder.png", null, null),
            88, new SidechainInfo("sidepot-placeholder.png", "https://szats.world/sidepot", WEBSITE),
            98, new SidechainInfo("zside.png", "https://github.com/LayerTwo-Labs/bitwindow", GITHUB),
            130, new SidechainInfo("freebank.png", "https://github.com/mbdrivechains/freebank-app", GITHUB),
            131, new SidechainInfo(null, "https://github.com/mbdrivechains/tally", GITHUB)
    );

    public static Optional<SidechainInfo> get(int slot) {
        return Optional.ofNullable(KNOWN.get(slot));
    }

    static Map<Integer, SidechainInfo> getKnown() {
        return KNOWN;
    }

    /**
     * @return the logo's resource path, or null if there is none
     */
    public String getLogoResource() {
        return logo == null ? null : "/image/sidechains/" + logo;
    }
}
