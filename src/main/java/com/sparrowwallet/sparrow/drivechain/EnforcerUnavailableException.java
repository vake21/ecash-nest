package com.sparrowwallet.sparrow.drivechain;

import java.io.IOException;

/**
 * The enforcer could not be reached. The message says why in plain words where that can be found out.
 */
public class EnforcerUnavailableException extends IOException {
    private final boolean local;
    private final boolean bitWindowClosed;

    /**
     * @param local whether the enforcer is on this computer, so asking it again soon costs nothing
     * @param bitWindowClosed whether opening BitWindow is what is needed
     */
    public EnforcerUnavailableException(String message, boolean local, boolean bitWindowClosed, Throwable cause) {
        super(message, cause);
        this.local = local;
        this.bitWindowClosed = bitWindowClosed;
    }

    public boolean isLocal() {
        return local;
    }

    public boolean isBitWindowClosed() {
        return bitWindowClosed;
    }
}
