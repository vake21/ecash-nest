package com.sparrowwallet.sparrow.drivechain;

import javafx.concurrent.Service;
import javafx.concurrent.Task;

/**
 * Only checks that the enforcer answers, failing with an EnforcerUnavailableException if not
 */
public class EnforcerCheckService extends Service<Void> {
    @Override
    protected Task<Void> createTask() {
        return new Task<>() {
            @Override
            protected Void call() throws Exception {
                new EnforcerClient().getTip();
                return null;
            }
        };
    }
}
