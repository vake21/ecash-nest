package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.protocol.Sha256Hash;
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

    private Map<?, ?> post(String method, Map<String, Object> body) throws IOException {
        String url = Config.get().getEnforcerUrl() == null ? DEFAULT_URL : Config.get().getEnforcerUrl();
        try {
            return AppServices.getHttpClientService().postJson(url + SERVICE + method, Map.class, Map.of("content-type", "application/json"), body).blockingSingle()
                    .orElseThrow(() -> new IOException("empty response"));
        } catch(Exception e) {
            throw new IOException("Could not reach the enforcer at " + url + ", which is needed to find the sidechain's treasury.", e);
        }
    }
}
