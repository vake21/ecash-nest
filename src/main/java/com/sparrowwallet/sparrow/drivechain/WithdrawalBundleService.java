package com.sparrowwallet.sparrow.drivechain;

import javafx.concurrent.Service;
import javafx.concurrent.Task;

import java.util.ArrayList;
import java.util.List;

/**
 * Retrieves the withdrawal bundles of every active sidechain
 */
public class WithdrawalBundleService extends Service<WithdrawalBundleService.Result> {
    public record Result(WithdrawalBundle.Rules rules, int tipHeight, List<WithdrawalBundle> bundles) {
    }

    private final boolean finished;

    /**
     * @param finished true to retrieve paid and failed bundles, which is slow, rather than pending ones
     */
    public WithdrawalBundleService(boolean finished) {
        this.finished = finished;
    }

    @Override
    protected Task<Result> createTask() {
        return new Task<>() {
            @Override
            protected Result call() throws Exception {
                EnforcerClient client = new EnforcerClient();
                WithdrawalBundle.Rules rules = client.getWithdrawalRules();
                EnforcerClient.Tip tip = client.getTip();
                List<WithdrawalBundle> bundles = new ArrayList<>();
                for(Sidechain sidechain : client.getSidechains()) {
                    if(isCancelled()) {
                        break;
                    }
                    updateMessage("Checking " + sidechain + "...");
                    bundles.addAll(finished ? client.getFinishedBundles(sidechain, tip) : client.getPendingBundles(sidechain));
                }
                return new Result(rules, tip.height(), bundles);
            }
        };
    }
}
