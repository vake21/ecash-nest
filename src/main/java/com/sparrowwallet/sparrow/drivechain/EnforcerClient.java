package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.Utils;
import com.sparrowwallet.drongo.protocol.Sha256Hash;
import com.sparrowwallet.drongo.protocol.Transaction;
import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.io.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the state of sidechains from a BIP300/301 enforcer. Nothing about the wallet is sent to it.
 */
public class EnforcerClient {
    public static final String DEFAULT_URL = "https://seed.ecash.eu.com/enforcer";
    private static final String SERVICE = "/cusf.mainchain.v1.ValidatorService/";

    public record Ctip(Sha256Hash txid, int index, long value) {
    }

    public List<Sidechain> getSidechains() throws IOException {
        return parseSidechains(post("GetSidechains", Map.of()));
    }

    public Optional<Ctip> getCtip(int slot) throws IOException {
        return parseCtip(post("GetCtip", Map.of("sidechainNumber", slot)));
    }

    public record Tip(String hash, int height) {
    }

    public Tip getTip() throws IOException {
        try {
            Map<?, ?> header = (Map<?, ?>)post("GetChainTip", Map.of()).get("blockHeaderInfo");
            return new Tip((String)((Map<?, ?>)header.get("blockHash")).get("hex"), (int)getLong(header.get("height")));
        } catch(RuntimeException e) {
            throw new IOException("The enforcer returned an invalid chain tip", e);
        }
    }

    public WithdrawalBundle.Rules getWithdrawalRules() throws IOException {
        try {
            Map<?, ?> constants = (Map<?, ?>)post("GetChainInfo", Map.of()).get("bip300Constants");
            WithdrawalBundle.Rules rules = new WithdrawalBundle.Rules((int)getLong(constants.get("withdrawalBundleInclusionThreshold")), (int)getLong(constants.get("withdrawalBundleMaxAge")));
            if(rules.threshold() <= 0 || rules.maxAge() <= 0) {
                throw new IllegalArgumentException("Missing withdrawal rules");
            }
            return rules;
        } catch(RuntimeException e) {
            throw new IOException("The enforcer returned invalid withdrawal rules", e);
        }
    }

    public List<WithdrawalBundle> getPendingBundles(Sidechain sidechain) throws IOException {
        return parsePendingBundles(sidechain, post("GetWithdrawalBundleProposals", Map.of("sidechainId", sidechain.slot())));
    }

    /**
     * @return paid and failed bundles since ECX began
     */
    public List<WithdrawalBundle> getFinishedBundles(Sidechain sidechain, Tip tip) throws IOException {
        return parseFinishedBundles(sidechain, post("GetTwoWayPegData", Map.of("sidechainId", sidechain.slot(), "endBlockHash", Map.of("hex", tip.hash()))));
    }

    static List<WithdrawalBundle> parsePendingBundles(Sidechain sidechain, Map<?, ?> response) throws IOException {
        try {
            List<WithdrawalBundle> bundles = new ArrayList<>();
            for(Object entry : getList(response.get("proposals"))) {
                Map<?, ?> proposal = (Map<?, ?>)entry;
                bundles.add(new WithdrawalBundle(sidechain, getM6id(proposal), WithdrawalBundle.State.PENDING, (int)getLong(proposal.get("voteCount")), (int)getLong(proposal.get("proposalHeight")), null));
            }
            return bundles;
        } catch(RuntimeException e) {
            throw new IOException("The enforcer returned an invalid withdrawal bundle", e);
        }
    }

    static List<WithdrawalBundle> parseFinishedBundles(Sidechain sidechain, Map<?, ?> response) throws IOException {
        try {
            List<WithdrawalBundle> bundles = new ArrayList<>();
            for(Object block : getList(response.get("blocks"))) {
                Map<?, ?> info = (Map<?, ?>)((Map<?, ?>)block).get("blockInfo");
                int height = (int)getLong(((Map<?, ?>)((Map<?, ?>)block).get("blockHeaderInfo")).get("height"));
                for(Object entry : getList(info == null ? null : info.get("events"))) {
                    if(((Map<?, ?>)entry).get("withdrawalBundle") instanceof Map<?, ?> bundle && bundle.get("event") instanceof Map<?, ?> event) {
                        if(event.get("succeeded") instanceof Map<?, ?> succeeded) {
                            Transaction payout = succeeded.get("transaction") instanceof Map<?, ?> tx && tx.get("hex") instanceof String hex ? new Transaction(Utils.hexToBytes(hex)) : null;
                            bundles.add(new WithdrawalBundle(sidechain, getM6id(bundle), WithdrawalBundle.State.PAID, 0, height, payout));
                        } else if(event.get("failed") != null) {
                            bundles.add(new WithdrawalBundle(sidechain, getM6id(bundle), WithdrawalBundle.State.FAILED, 0, height, null));
                        }
                    }
                }
            }
            return bundles;
        } catch(RuntimeException e) {
            throw new IOException("The enforcer returned an invalid withdrawal history", e);
        }
    }

    private static List<?> getList(Object value) {
        return value == null ? List.of() : (List<?>)value;
    }

    /**
     * The enforcer returns the bytes as stored in the block. Like a txid, an M6id is shown in reverse, as explorers and sidechains do.
     */
    private static String getM6id(Map<?, ?> map) {
        return Sha256Hash.wrapReversed(Utils.hexToBytes((String)((Map<?, ?>)map.get("m6id")).get("hex"))).toString();
    }

    static List<Sidechain> parseSidechains(Map<?, ?> response) throws IOException {
        try {
            List<Sidechain> sidechains = new ArrayList<>();
            List<?> list = response.get("sidechains") == null ? List.of() : (List<?>)response.get("sidechains");
            for(Object entry : list) {
                Map<?, ?> sidechain = (Map<?, ?>)entry;
                if(sidechain.get("activationHeight") == null) {
                    continue;
                }
                Map<?, ?> declaration = sidechain.get("declaration") instanceof Map<?, ?> map && map.get("v0") instanceof Map<?, ?> v0 ? v0 : Map.of();
                sidechains.add(new Sidechain((int)getLong(sidechain.get("sidechainNumber")), declaration.get("title") instanceof String title ? title : null));
            }
            return sidechains;
        } catch(RuntimeException e) {
            throw new IOException("The enforcer returned an invalid list of sidechains", e);
        }
    }

    static Optional<Ctip> parseCtip(Map<?, ?> response) throws IOException {
        try {
            if(response.get("ctip") == null) {
                return Optional.empty();
            }
            Map<?, ?> ctip = (Map<?, ?>)response.get("ctip");
            String txid = (String)((Map<?, ?>)ctip.get("txid")).get("hex");
            return Optional.of(new Ctip(Sha256Hash.wrap(txid), (int)getLong(ctip.get("vout")), getLong(ctip.get("value"))));
        } catch(RuntimeException e) {
            throw new IOException("The enforcer returned an invalid treasury", e);
        }
    }

    //64 bit numbers are sent as strings, and zero is left out
    private static long getLong(Object value) {
        return value == null ? 0L : new java.math.BigDecimal(value.toString()).longValueExact();
    }

    /**
     * @return true if the enforcer in the settings is the one BitWindow runs on this computer
     */
    public static boolean isBitWindow() {
        return BitWindow.ENFORCER_URL.equals(Config.get().getEnforcerUrl());
    }

    private Map<?, ?> post(String method, Map<String, Object> body) throws IOException {
        String url = Config.get().getEnforcerUrl() == null ? DEFAULT_URL : Config.get().getEnforcerUrl();
        for(int attempt = 1; ; attempt++) {
            try {
                Map<?, ?> response = AppServices.getHttpClientService().postJson(url + SERVICE + method, Map.class, Map.of("content-type", "application/json"), body).blockingSingle()
                        .orElseThrow(() -> new IOException("empty response"));
                LocalNodeHelp.enforcerAnswered();
                return response;
            } catch(Exception e) {
                //Every request only reads, so can be repeated
                if(attempt == 2) {
                    throw LocalNodeHelp.explainEnforcerFailure(url, e);
                }
            }

            try {
                Thread.sleep(2000);
            } catch(InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted", e);
            }
        }
    }
}
