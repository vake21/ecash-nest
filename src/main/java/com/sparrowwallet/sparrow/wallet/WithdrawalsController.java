package com.sparrowwallet.sparrow.wallet;

import com.google.common.eventbus.Subscribe;
import com.sparrowwallet.drongo.KeyPurpose;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.Script;
import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.EventManager;
import com.sparrowwallet.sparrow.UnitFormat;
import com.sparrowwallet.sparrow.drivechain.WithdrawalBundle;
import com.sparrowwallet.sparrow.drivechain.WithdrawalBundleService;
import com.sparrowwallet.sparrow.event.NewBlockEvent;
import com.sparrowwallet.sparrow.event.ReceiveActionEvent;
import com.sparrowwallet.sparrow.event.ReceiveToEvent;
import com.sparrowwallet.sparrow.io.Config;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.*;
import java.util.function.Function;

public class WithdrawalsController extends WalletFormController implements Initializable {
    private static final Logger log = LoggerFactory.getLogger(WithdrawalsController.class);

    @FXML
    private TableView<WithdrawalBundle> bundles;

    @FXML
    private TableColumn<WithdrawalBundle, String> sidechain;

    @FXML
    private TableColumn<WithdrawalBundle, String> m6id;

    @FXML
    private TableColumn<WithdrawalBundle, WithdrawalBundle> votes;

    @FXML
    private TableColumn<WithdrawalBundle, String> status;

    @FXML
    private TableColumn<WithdrawalBundle, String> time;

    @FXML
    private Label message;

    @FXML
    private ToggleButton pending;

    @FXML
    private ToggleButton finished;

    @FXML
    private Button refresh;

    @FXML
    private Button newAddress;

    @FXML
    private Button openBitWindow;

    private EnforcerNotice enforcerNotice;

    private WithdrawalBundleService service;
    private WithdrawalBundleService.Result result;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        EventManager.get().register(this);
    }

    @Override
    public void initializeView() {
        enforcerNotice = new EnforcerNotice(openBitWindow, () -> load(true));
        setText(sidechain, bundle -> bundle.sidechain().toString());
        setText(m6id, bundle -> bundle.m6id().substring(0, 8) + "..." + bundle.m6id().substring(bundle.m6id().length() - 8));
        setText(status, this::getStatus);
        setText(time, this::getTime);
        votes.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        votes.setCellFactory(_ -> new VotesCell());
        bundles.setRowFactory(_ -> new BundleRow());
        bundles.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        pending.getToggleGroup().selectedToggleProperty().addListener((_, oldValue, newValue) -> {
            if(newValue == null) {
                oldValue.setSelected(true);
            } else if(oldValue != newValue) {
                load();
            }
        });

        newAddress.setVisible(getWalletForm().getWallet().getPolicyType() != PolicyType.SINGLE_SP && !getWalletForm().getWallet().isBip47() && !getWalletForm().getWallet().isWhirlpoolChildWallet());
        load();
    }

    private void setText(TableColumn<WithdrawalBundle, String> column, Function<WithdrawalBundle, String> text) {
        column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(text.apply(data.getValue())));
    }

    private String getStatus(WithdrawalBundle bundle) {
        String text = bundle.getStatus(result.rules(), result.tipHeight());
        if(bundle.payout() != null) {
            Set<Script> scripts = new HashSet<>(getWalletForm().getWallet().getWalletOutputScripts(KeyPurpose.RECEIVE).keySet());
            scripts.addAll(getWalletForm().getWallet().getWalletOutputScripts(getWalletForm().getWallet().getChangeKeyPurpose()).keySet());
            UnitFormat format = Config.get().getUnitFormat() == null ? UnitFormat.DOT : Config.get().getUnitFormat();
            long toWallet = bundle.getPaid(scripts);
            text += " " + format.formatBtcValue(bundle.getPaid(null)) + " ECX" + (toWallet > 0 ? ", " + format.formatBtcValue(toWallet) + " to this wallet" : "");
        }
        return text;
    }

    private String getTime(WithdrawalBundle bundle) {
        if(bundle.state() != WithdrawalBundle.State.PENDING) {
            return "Block " + bundle.height();
        }
        int left = bundle.getBlocksLeft(result.rules(), result.tipHeight());
        return left == 0 ? "Next block" : left + " blocks (~" + WithdrawalBundle.getDuration(left) + ")";
    }

    @FXML
    private void newAddress(ActionEvent event) {
        NodeEntry nodeEntry = getWalletForm().getFreshNodeEntry(KeyPurpose.RECEIVE, null);
        getWalletForm().reserveForWithdrawal(nodeEntry);
        EventManager.get().post(new ReceiveActionEvent(nodeEntry));
        Platform.runLater(() -> EventManager.get().post(new ReceiveToEvent(nodeEntry)));
    }

    @FXML
    private void refresh(ActionEvent event) {
        load();
    }

    private void load() {
        load(false);
    }

    /**
     * @param retry true when asking again after a failure, which leaves the page as it is until there is an answer
     */
    private void load(boolean retry) {
        if(service != null) {
            service.cancel();
        }

        boolean past = finished.isSelected();
        if(result == null || bundles.getUserData() != (Object)past) {
            bundles.getItems().clear();
        }
        if(!retry) {
            enforcerNotice.clear();
            bundles.setPlaceholder(new Label("Loading..."));
            refresh.setDisable(true);
        }

        WithdrawalBundleService loadService = new WithdrawalBundleService(past);
        service = loadService;
        loadService.messageProperty().addListener((_, _, newValue) -> {
            if(service == loadService && !newValue.isEmpty()) {
                message.setText(newValue);
            }
        });
        loadService.setOnSucceeded(_ -> {
            if(service == loadService) {
                enforcerNotice.clear();
                result = loadService.getValue();
                bundles.setUserData(past);
                bundles.setPlaceholder(new Label(past ? "No withdrawal bundles have been paid or have failed yet" : "No withdrawal bundles are being voted on"));
                time.setText(past ? "Finished" : "Expires in");
                votes.setVisible(!past);
                List<WithdrawalBundle> items = new ArrayList<>(result.bundles());
                items.sort(past ? Comparator.comparingInt(WithdrawalBundle::height).reversed() : Comparator.comparingInt(WithdrawalBundle::votes).reversed());
                bundles.getItems().setAll(items);
                message.setText("As of block " + result.tipHeight());
                refresh.setDisable(false);
            }
        });
        loadService.setOnFailed(_ -> {
            if(service == loadService) {
                if(!retry) {
                    log.error("Could not retrieve withdrawal bundles", loadService.getException());
                }
                bundles.setPlaceholder(new Label("Not available"));
                message.setText(enforcerNotice.show(loadService.getException()) + (bundles.getItems().isEmpty() ? "" : " Showing block " + result.tipHeight() + "."));
                refresh.setDisable(false);
            }
        });
        loadService.start();
    }

    @Subscribe
    public void newBlock(NewBlockEvent event) {
        //Votes change with each block, but the enforcer is only asked while this is being looked at
        if(pending.isSelected() && bundles.getScene() != null && bundles.getParent().getParent().isVisible() && bundles.getScene().getWindow().isShowing() && !refresh.isDisabled()) {
            load();
        }
    }

    private static class BundleRow extends TableRow<WithdrawalBundle> {
        @Override
        protected void updateItem(WithdrawalBundle bundle, boolean empty) {
            super.updateItem(bundle, empty);
            if(empty || bundle == null) {
                setTooltip(null);
                setContextMenu(null);
                return;
            }

            setTooltip(new Tooltip("Bundle " + bundle.m6id() + "\n" + (bundle.state() == WithdrawalBundle.State.PENDING ? "Proposed in block " : "Finished in block ") + bundle.height()));
            MenuItem copy = new MenuItem("Copy Bundle ID");
            copy.setOnAction(_ -> copy(bundle.m6id()));
            ContextMenu contextMenu = new ContextMenu(copy);
            if(bundle.payout() != null) {
                MenuItem copyTxid = new MenuItem("Copy Payout Transaction ID");
                copyTxid.setOnAction(_ -> copy(bundle.payout().getTxId().toString()));
                contextMenu.getItems().add(copyTxid);
            }
            setContextMenu(contextMenu);
        }

        private void copy(String text) {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            Clipboard.getSystemClipboard().setContent(content);
        }
    }

    private class VotesCell extends TableCell<WithdrawalBundle, WithdrawalBundle> {
        private final ProgressBar progressBar = new ProgressBar();
        private final Label label = new Label();
        private final HBox box = new HBox(8, progressBar, label);

        public VotesCell() {
            progressBar.setMaxWidth(Double.MAX_VALUE);
            progressBar.setPrefHeight(12);
            progressBar.setMinWidth(40);
            label.setMinWidth(Label.USE_PREF_SIZE);
            HBox.setHgrow(progressBar, Priority.ALWAYS);
            box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(WithdrawalBundle bundle, boolean empty) {
            super.updateItem(bundle, empty);
            if(empty || bundle == null) {
                setGraphic(null);
            } else {
                int required = result.rules().votesRequired();
                progressBar.setProgress(Math.min(1d, bundle.votes() / (double)required));
                label.setText(String.format("%,d / %,d", bundle.votes(), required));
                setGraphic(box);
            }
        }
    }
}
