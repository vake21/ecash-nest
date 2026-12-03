// Modified from the original for Swamp Wallet, 2026. See NOTICE.
package com.sparrowwallet.sparrow.net;

public enum ServerType {
    BITCOIN_CORE("ECX node"), ELECTRUM_SERVER("Private Electrum"), PUBLIC_ELECTRUM_SERVER("Public Electrum");

    private final String name;

    ServerType(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }
}
