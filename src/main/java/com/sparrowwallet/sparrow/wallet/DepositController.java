package com.sparrowwallet.sparrow.wallet;

import com.sparrowwallet.drongo.BitcoinUnit;
import com.sparrowwallet.drongo.drivechain.DepositAddress;
import com.sparrowwallet.drongo.drivechain.DepositPayment;
import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.drongo.drivechain.Treasury;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.Script;
import com.sparrowwallet.drongo.protocol.Sha256Hash;
import com.sparrowwallet.drongo.protocol.Transaction;
import com.sparrowwallet.drongo.wallet.*;
import com.google.common.eventbus.Subscribe;
import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.EventManager;
import com.sparrowwallet.sparrow.drivechain.DepositService;
import com.sparrowwallet.sparrow.drivechain.SidechainBadge;
import com.sparrowwallet.sparrow.event.*;
import com.sparrowwallet.sparrow.UnitFormat;
import com.sparrowwallet.sparrow.control.CoinTextFormatter;
import com.sparrowwallet.sparrow.control.QRScanDialog;
import com.sparrowwallet.sparrow.io.Config;
import javafx.application.Platform;
import javafx.concurrent.Service;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import org.slf4j.Logger;
import tornadofx.control.Field;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.util.*;

public class DepositController extends WalletFormController implements Initializable {
    private static final Logger log = LoggerFactory.getLogger(DepositController.class);

    //Covers the treasury input, which Sparrow's coin selection does not otherwise know about
    private static final double TREASURY_INPUT_VBYTES = 41.25;
    private static final double OP_RETURN_OVERHEAD_VBYTES = 11;

    private static final long MIN_DEPOSIT = 1000L;

    @FXML
    private TextField address;

    @FXML
    private Field sidechainField;

    @FXML
    private Label sidechain;

    @FXML
    private TextField amount;

    @FXML
    private Label unitLabel;

    @FXML
    private ToggleButton max;

    @FXML
    private TextField feeRate;

    @FXML
    private Label status;

    @FXML
    private Button clearButton;

    @FXML
    private Button createButton;

    private UnitFormat format;
    private BitcoinUnit unit;
    private boolean working;
    //Set while the app itself changes the amount, so only typing turns Max off
    private boolean settingAmount;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        EventManager.get().register(this);
    }

    @Override
    public void initializeView() {
        //Shown once the address says which sidechain it is for
        sidechainField.managedProperty().bind(sidechainField.visibleProperty());
        sidechainField.visibleProperty().bind(sidechain.textProperty().isNotEmpty());

        updateUnit(Config.get().getUnitFormat(), Config.get().getBitcoinUnit());
        //The amount stays typeable: typing turns Max off, and Max fills in the most that can be deposited
        max.selectedProperty().addListener((_, _, selected) -> {
            if(!selected && !settingAmount) {
                setAmountText("");
            }
            update();
        });
        amount.textProperty().addListener((_, _, _) -> {
            if(!settingAmount && max.isSelected()) {
                settingAmount = true;
                max.setSelected(false);
                settingAmount = false;
            }
        });
        //Clicking into the maximum selects it, so typing replaces it rather than adding to it
        amount.focusedProperty().addListener((_, _, focused) -> {
            if(focused && max.isSelected()) {
                Platform.runLater(amount::selectAll);
            }
        });
        feeRate.setText(getInitialFeeRate());

        address.textProperty().addListener((_, _, _) -> update());
        amount.textProperty().addListener((_, _, _) -> update());
        feeRate.textProperty().addListener((_, _, _) -> update());
        update();
    }

    private String getInitialFeeRate() {
        double rate = Math.max(AppServices.getDefaultFeeRate(), AppServices.getMinimumRelayFeeRate());
        return BigDecimal.valueOf(rate).setScale(2, RoundingMode.CEILING).stripTrailingZeros().toPlainString();
    }

    private void updateUnit(UnitFormat unitFormat, BitcoinUnit bitcoinUnit) {
        Long sats = unit == null ? null : getAmount();
        format = unitFormat == null ? UnitFormat.DOT : unitFormat;
        unit = bitcoinUnit == null || bitcoinUnit == BitcoinUnit.AUTO ? getWalletForm().getWallet().getAutoUnit() : bitcoinUnit;
        setAmountText("");
        amount.setTextFormatter(new CoinTextFormatter(format, unit));
        unitLabel.setText(unit == BitcoinUnit.BTC ? "ECX" : "sats");
        if(sats != null) {
            setAmountText(unit == BitcoinUnit.BTC ? format.formatBtcValue(sats) : format.formatSatsValue(sats));
        }
    }

    private void setAmountText(String text) {
        settingAmount = true;
        try {
            amount.setText(text);
        } finally {
            settingAmount = false;
        }
    }

    @FXML
    private void scan(ActionEvent event) {
        QRScanDialog qrScanDialog = new QRScanDialog();
        qrScanDialog.initOwner(address.getScene().getWindow());
        qrScanDialog.showAndWait().ifPresent(scanned -> {
            if(scanned.payload != null) {
                address.setText(scanned.payload.trim());
            } else if(scanned.exception != null) {
                AppServices.showErrorDialog("Error scanning QR", scanned.exception.getMessage());
            }
        });
    }

    @FXML
    private void clear(ActionEvent event) {
        address.clear();
        max.setSelected(false);
        setAmountText("");
        feeRate.setText(getInitialFeeRate());
        update();
    }

    /**
     * Shows the most that can be deposited, which is worked out again from the current treasury when the deposit is created
     *
     * @return the reason there is nothing to deposit, or null
     */
    private String updateMax() {
        Double rate = getFeeRate();
        if(!max.isSelected() || working || rate == null || rate < AppServices.getMinimumRelayFeeRate()) {
            return null;
        }

        DepositAddress depositAddress;
        try {
            depositAddress = DepositAddress.fromString(address.getText());
        } catch(IllegalArgumentException e) {
            depositAddress = null;
        }

        String text = "";
        String message = null;
        try {
            long sats = getMaxDeposit(getWalletForm().getWallet(), depositAddress, rate, AppServices.getMinimumRelayFeeRate(), AppServices.getCurrentBlockHeight(),
                    Config.get().isGroupByAddress(), Config.get().isIncludeMempoolOutputs());
            text = unit == BitcoinUnit.BTC ? format.formatBtcValue(sats) : format.formatSatsValue(sats);
        } catch(InsufficientFundsException e) {
            message = "There is not enough ECX available in this wallet to make a deposit.";
        } catch(IllegalArgumentException | IllegalStateException e) {
            log.warn("Could not work out the maximum deposit", e);
            message = e.getMessage();
        }

        if(!amount.getText().equals(text)) {
            setAmountText(text);
        }
        return message;
    }

    private void update() {
        String maxMessage = updateMax();
        String message = maxMessage == null ? "" : maxMessage;
        sidechain.setText("");
        sidechain.setGraphic(null);
        boolean valid = false;
        if(!address.getText().isBlank()) {
            try {
                DepositAddress depositAddress = DepositAddress.fromString(address.getText());
                sidechain.setText(Drivechain.getName(depositAddress.slot()) + " (slot " + depositAddress.slot() + ")");
                sidechain.setGraphic(SidechainBadge.create(depositAddress.slot(), 22));
                Long sats = getAmount();
                Double rate = getFeeRate();
                if(!max.isSelected() && sats == null) {
                    message = amount.getText().isBlank() ? "" : "Enter a valid amount.";
                } else if(!max.isSelected() && sats < MIN_DEPOSIT) {
                    message = "The minimum deposit is " + format.formatSatsValue(MIN_DEPOSIT) + " sats.";
                } else if(rate == null || rate < AppServices.getMinimumRelayFeeRate()) {
                    message = "The fee rate must be at least " + AppServices.getMinimumRelayFeeRate() + " sats/vB.";
                } else if(maxMessage == null) {
                    valid = true;
                }
            } catch(IllegalArgumentException e) {
                message = e.getMessage();
            }
        }
        if(!working) {
            status.setText(message);
        }
        if(!working && !AppServices.isConnected()) {
            status.setText("Connect to a server to make a deposit.");
            valid = false;
        }
        clearButton.setDisable(working);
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
        amount.setDisable(working);
        max.setDisable(working);
        feeRate.setDisable(working);
        update();
        if(!message.isEmpty()) {
            status.setText(message);
        }
    }

    @FXML
    private void create(ActionEvent event) {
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
        Wallet wallet = getWalletForm().getWallet();
        BuildService buildService = new BuildService(wallet, depositAddress, state.treasury().orElse(null), sats, sendMax, rate);
        buildService.setOnSucceeded(_ -> {
            WalletTransaction walletTransaction = buildService.getValue();
            setWorking(false, "");
            if(confirm(depositAddress, state, walletTransaction)) {
                open(walletTransaction);
            }
        });
        buildService.setOnFailed(_ -> failed(buildService.getException()));
        buildService.start();
    }

    private void open(WalletTransaction walletTransaction) {
        Set<WalletNode> nodes = new LinkedHashSet<>(walletTransaction.getSelectedUtxos().values());
        nodes.addAll(walletTransaction.getChangeMap().keySet());
        getWalletForm().addWalletTransactionNodes(nodes);
        getWalletForm().setCreatedWalletTransaction(walletTransaction);
        EventManager.get().post(new ViewPSBTEvent(createButton.getScene().getWindow(), walletTransaction.getPayments().getFirst().getLabel(), null, walletTransaction.createPSBT()));
        clear(null);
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
        Optional<ButtonType> choice = AppServices.showAlertDialog("Review Deposit", text, Alert.AlertType.CONFIRMATION, SidechainBadge.create(state.sidechain().slot(), 48), back, proceed);
        return choice.isPresent() && choice.get() == proceed;
    }

    @Subscribe
    public void unitFormatChanged(UnitFormatChangedEvent event) {
        updateUnit(event.getUnitFormat(), event.getBitcoinUnit());
        update();
    }

    @Subscribe
    public void bitcoinUnitChanged(BitcoinUnitChangedEvent event) {
        updateUnit(Config.get().getUnitFormat(), event.getBitcoinUnit());
        update();
    }

    @Subscribe
    public void walletHistoryChanged(WalletHistoryChangedEvent event) {
        if(event.getWallet().equals(getWalletForm().getWallet()) && max.isSelected()) {
            update();
        }
    }

    @Subscribe
    public void connection(ConnectionEvent event) {
        Platform.runLater(this::update);
    }

    @Subscribe
    public void disconnection(DisconnectionEvent event) {
        Platform.runLater(this::update);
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

    /**
     * The treasury affects only the size of the transaction, so any one will do, as will any address of a typical length if there is not one yet
     */
    static long getMaxDeposit(Wallet wallet, DepositAddress depositAddress, double rate, double minRelayFeeRate, Integer blockHeight,
                              boolean groupByAddress, boolean includeMempoolOutputs) throws InsufficientFundsException {
        DepositAddress address = depositAddress == null ? new DepositAddress(9, "1".repeat(28)) : depositAddress;
        Transaction transaction = new Transaction();
        transaction.addInput(Sha256Hash.ZERO_HASH, 0, new Script(new byte[0]));
        transaction.addOutput(1, Drivechain.getTreasuryScript(address.slot()));
        Treasury treasury = new Treasury(address.slot(), transaction, 0);
        return createDeposit(wallet, address, treasury, MIN_DEPOSIT, true, rate, minRelayFeeRate, blockHeight, groupByAddress, includeMempoolOutputs)
                .getPayments().getFirst().getAmount();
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
