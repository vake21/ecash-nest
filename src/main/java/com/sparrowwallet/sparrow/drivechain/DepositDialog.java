package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.BitcoinUnit;
import com.sparrowwallet.drongo.drivechain.DepositAddress;
import com.sparrowwallet.drongo.drivechain.DepositPayment;
import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.drivechain.Treasury;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.Transaction;
import com.sparrowwallet.drongo.wallet.*;
import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.UnitFormat;
import com.sparrowwallet.sparrow.control.CoinTextFormatter;
import com.sparrowwallet.sparrow.control.DialogImage;
import com.sparrowwallet.sparrow.control.QRScanDialog;
import com.sparrowwallet.sparrow.io.Config;
import com.sparrowwallet.sparrow.wallet.WalletForm;
import javafx.application.Platform;
import javafx.concurrent.Service;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public class DepositDialog extends Dialog<WalletTransaction> {
    private static final Logger log = LoggerFactory.getLogger(DepositDialog.class);

    //Covers the treasury input, which Sparrow's coin selection does not otherwise know about
    private static final double TREASURY_INPUT_VBYTES = 41.25;
    private static final double OP_RETURN_OVERHEAD_VBYTES = 11;

    private static final long MIN_DEPOSIT = 1000L;

    private final WalletForm walletForm;
    private final UnitFormat format;
    private final BitcoinUnit unit;
    private final TextField address = new TextField();
    private final TextField amount = new TextField();
    private final ToggleButton max = new ToggleButton("Max");
    private final TextField feeRate = new TextField();
    private final Label sidechain = new Label();
    private final Label status = new Label();
    private final Button createButton;
    private boolean working;
    private WalletTransaction result;

    public DepositDialog(WalletForm walletForm) {
        this.walletForm = walletForm;
        this.format = Config.get().getUnitFormat() == null ? UnitFormat.DOT : Config.get().getUnitFormat();
        BitcoinUnit configUnit = Config.get().getBitcoinUnit();
        this.unit = configUnit == null || configUnit == BitcoinUnit.AUTO ? walletForm.getWallet().getAutoUnit() : configUnit;

        DialogPane dialogPane = getDialogPane();
        dialogPane.getStylesheets().add(AppServices.class.getResource("general.css").toExternalForm());
        AppServices.setStageIcon(dialogPane.getScene().getWindow());
        setTitle("Deposit to Sidechain");
        dialogPane.setHeaderText("Move ECX from this wallet to a sidechain.\nGet a deposit address from the sidechain's own wallet.");
        dialogPane.setGraphic(new DialogImage(DialogImage.Type.SPARROW));

        address.setPromptText("s9_address_checksum");
        address.getStyleClass().add("fixed-width");
        HBox.setHgrow(address, Priority.ALWAYS);
        Button scan = new Button("Scan QR");
        scan.setOnAction(_ -> scan());
        amount.setTextFormatter(new CoinTextFormatter(format, unit));
        amount.setMaxWidth(180);
        max.selectedProperty().addListener((_, _, selected) -> {
            amount.setDisable(selected);
            update();
        });
        feeRate.setMaxWidth(80);
        feeRate.setText(BigDecimal.valueOf(Math.max(AppServices.getDefaultFeeRate(), AppServices.getMinimumRelayFeeRate())).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
        status.setWrapText(true);
        status.setMinHeight(54);
        status.setPrefWidth(480);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(20, 20, 5, 20));
        ColumnConstraints labels = new ColumnConstraints(110);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labels, fields);
        grid.addRow(0, new Label("Deposit address:"), new HBox(8, address, scan));
        grid.addRow(1, new Label("Sidechain:"), sidechain);
        grid.addRow(2, new Label("Amount:"), new HBox(8, amount, new Label(unit == BitcoinUnit.BTC ? "ECX" : "sats") {{ setMinHeight(26); }}, max));
        grid.addRow(3, new Label("Fee rate:"), new HBox(8, feeRate, new Label("sats/vB") {{ setMinHeight(26); }}));
        grid.add(status, 0, 4, 2, 1);
        dialogPane.setContent(grid);
        dialogPane.setPrefWidth(660);

        ButtonType createType = new ButtonType("Create Deposit", ButtonBar.ButtonData.OK_DONE);
        dialogPane.getButtonTypes().addAll(ButtonType.CANCEL, createType);
        createButton = (Button)dialogPane.lookupButton(createType);
        createButton.addEventFilter(ActionEvent.ACTION, event -> {
            if(result == null) {
                event.consume();
                create();
            }
        });

        address.textProperty().addListener((_, _, _) -> update());
        amount.textProperty().addListener((_, _, _) -> update());
        feeRate.textProperty().addListener((_, _, _) -> update());
        setResultConverter(buttonType -> buttonType == createType ? result : null);
        AppServices.moveToActiveWindowScreen(this);
        update();
        Platform.runLater(address::requestFocus);
    }

    private void scan() {
        QRScanDialog qrScanDialog = new QRScanDialog();
        qrScanDialog.initOwner(getDialogPane().getScene().getWindow());
        qrScanDialog.showAndWait().ifPresent(scanned -> {
            if(scanned.payload != null) {
                address.setText(scanned.payload.trim());
            } else if(scanned.exception != null) {
                AppServices.showErrorDialog("Error scanning QR", scanned.exception.getMessage());
            }
        });
    }

    private void update() {
        String message = "";
        sidechain.setText("");
        boolean valid = false;
        if(!address.getText().isBlank()) {
            try {
                DepositAddress depositAddress = DepositAddress.fromString(address.getText());
                sidechain.setText(Drivechain.getName(depositAddress.slot()) + " (slot " + depositAddress.slot() + ")");
                Long sats = getAmount();
                Double rate = getFeeRate();
                if(!max.isSelected() && sats == null) {
                    message = amount.getText().isBlank() ? "" : "Enter a valid amount.";
                } else if(!max.isSelected() && sats < MIN_DEPOSIT) {
                    message = "The minimum deposit is " + format.formatSatsValue(MIN_DEPOSIT) + " sats.";
                } else if(rate == null || rate < AppServices.getMinimumRelayFeeRate()) {
                    message = "The fee rate must be at least " + AppServices.getMinimumRelayFeeRate() + " sats/vB.";
                } else {
                    valid = true;
                }
            } catch(IllegalArgumentException e) {
                message = e.getMessage();
            }
        }
        if(!working) {
            status.setText(message);
        }
        createButton.setDisable(!valid || working);
    }

    private Long getAmount() {
        try {
            String text = amount.getText().replace(format.getGroupingSeparator(), "").replace(format.getDecimalSeparator(), ".").trim();
            BigDecimal value = new BigDecimal(text);
            long sats = (unit == BitcoinUnit.BTC ? value.movePointRight(8) : value).longValueExact();
            return sats > 0 && sats <= Transaction.MAX_SATOSHIS ? sats : null;
        } catch(ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    private Double getFeeRate() {
        try {
            double rate = Double.parseDouble(feeRate.getText().trim().replace(',', '.'));
            return Double.isFinite(rate) && rate > 0 ? rate : null;
        } catch(NumberFormatException e) {
            return null;
        }
    }

    private void setWorking(boolean working, String message) {
        this.working = working;
        address.setDisable(working);
        amount.setDisable(working || max.isSelected());
        max.setDisable(working);
        feeRate.setDisable(working);
        update();
        status.setText(message);
    }

    private void create() {
        DepositAddress depositAddress = DepositAddress.fromString(address.getText());
        boolean sendMax = max.isSelected();
        long sats = sendMax ? MIN_DEPOSIT : getAmount();
        double rate = getFeeRate();
        setWorking(true, "Finding the sidechain's treasury...");

        DepositService.StateService stateService = new DepositService.StateService(depositAddress.slot());
        stateService.setOnSucceeded(_ -> build(depositAddress, stateService.getValue(), sats, sendMax, rate));
        stateService.setOnFailed(_ -> failed(stateService.getException()));
        stateService.start();
    }

    private void build(DepositAddress depositAddress, DepositService.SidechainState state, long sats, boolean sendMax, double rate) {
        Wallet wallet = walletForm.getWallet();
        BuildService buildService = new BuildService(wallet, depositAddress, state.treasury().orElse(null), sats, sendMax, rate);
        buildService.setOnSucceeded(_ -> {
            WalletTransaction walletTransaction = buildService.getValue();
            setWorking(false, "");
            if(confirm(depositAddress, state, walletTransaction)) {
                result = walletTransaction;
                createButton.setDisable(false);
                createButton.fire();
            }
        });
        buildService.setOnFailed(_ -> failed(buildService.getException()));
        buildService.start();
    }

    private void failed(Throwable e) {
        log.error("Could not create deposit", e);
        setWorking(false, e instanceof InsufficientFundsException ? "There is not enough ECX available in this wallet for this deposit and its fee." : e.getMessage());
    }

    private boolean confirm(DepositAddress depositAddress, DepositService.SidechainState state, WalletTransaction walletTransaction) {
        long deposited = walletTransaction.getPayments().getFirst().getAmount();
        String text = "Deposit " + format.formatBtcValue(deposited) + " ECX to " + state.sidechain() + "\n\n" +
                "Sidechain address: " + depositAddress.address() + "\n" +
                "Fee: " + format.formatSatsValue(walletTransaction.getFee()) + " sats\n" +
                (state.treasury().isEmpty() ? "\nThis would be the first deposit to this sidechain.\n" : "") +
                "\nIn the transaction, the treasury output also includes the " + format.formatBtcValue(state.treasury().map(Treasury::getValue).orElse(0L)) +
                " ECX already in the sidechain. That is not coming from your wallet.\n\nMoving ECX back from a sidechain is started from the sidechain's own wallet, needs approval by miners, and can take a long time.";
        ButtonType back = new ButtonType("Back", ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType proceed = new ButtonType("Create Transaction", ButtonBar.ButtonData.OK_DONE);
        Optional<ButtonType> choice = AppServices.showAlertDialog("Review Deposit", text, Alert.AlertType.CONFIRMATION, back, proceed);
        return choice.isPresent() && choice.get() == proceed;
    }

    private static class BuildService extends Service<WalletTransaction> {
        private final Wallet wallet;
        private final DepositAddress depositAddress;
        private final Treasury treasury;
        private final long sats;
        private final boolean sendMax;
        private final double rate;

        public BuildService(Wallet wallet, DepositAddress depositAddress, Treasury treasury, long sats, boolean sendMax, double rate) {
            this.wallet = wallet;
            this.depositAddress = depositAddress;
            this.treasury = treasury;
            this.sats = sats;
            this.sendMax = sendMax;
            this.rate = rate;
        }

        @Override
        protected Task<WalletTransaction> createTask() {
            return new Task<>() {
                @Override
                protected WalletTransaction call() throws Exception {
                    return createDeposit(wallet, depositAddress, treasury, sats, sendMax, rate, AppServices.getMinimumRelayFeeRate(), AppServices.getCurrentBlockHeight(),
                            Config.get().isGroupByAddress(), Config.get().isIncludeMempoolOutputs());
                }
            };
        }
    }

    static WalletTransaction createDeposit(Wallet wallet, DepositAddress depositAddress, Treasury treasury, long sats, boolean sendMax, double rate, double minRelayFeeRate,
                                           Integer blockHeight, boolean groupByAddress, boolean includeMempoolOutputs) throws InsufficientFundsException {
        if(wallet.getPolicyType() == PolicyType.SINGLE_SP) {
            throw new IllegalArgumentException("Silent payment wallets cannot make deposits.");
        }

        DepositPayment payment = new DepositPayment(depositAddress, treasury, sats, sendMax);
        List<UtxoSelector> selectors;
        if(sendMax) {
            selectors = List.of(new MaxUtxoSelector());
        } else {
            long noInputsFee = wallet.getNoInputsFee(List.of(payment), rate) + (long)Math.ceil(rate * ((treasury == null ? 0 : TREASURY_INPUT_VBYTES) + OP_RETURN_OVERHEAD_VBYTES + depositAddress.getPayload().length));
            selectors = List.of(new BnBUtxoSelector(noInputsFee, wallet.getCostOfChange(rate, minRelayFeeRate)), new KnapsackUtxoSelector(noInputsFee));
        }

        List<TxoFilter> filters = List.of(new SpentTxoFilter(), new FrozenTxoFilter(), new CoinbaseTxoFilter(wallet));
        TransactionParameters params = TransactionParameters.forDeposit(payment, selectors, filters, rate, minRelayFeeRate, minRelayFeeRate, blockHeight, groupByAddress, includeMempoolOutputs);
        WalletTransaction walletTransaction = wallet.createWalletTransaction(params);
        if(payment.getAmount() < MIN_DEPOSIT) {
            throw new InsufficientFundsException("Not enough funds for the minimum deposit");
        }

        return walletTransaction;
    }
}
