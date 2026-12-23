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
import com.sparrowwallet.sparrow.drivechain.EnforcerCheckService;
import com.sparrowwallet.sparrow.drivechain.EnforcerClient;
import com.sparrowwallet.sparrow.drivechain.PastDeposits;
import com.sparrowwallet.sparrow.drivechain.SidechainInfo;
import com.sparrowwallet.sparrow.event.*;
import com.sparrowwallet.sparrow.UnitFormat;
import com.sparrowwallet.sparrow.control.CoinTextFormatter;
import com.sparrowwallet.sparrow.control.QRScanDialog;
import com.sparrowwallet.sparrow.io.Config;
import com.sparrowwallet.sparrow.net.ElectrumServer;
import com.sparrowwallet.sparrow.net.ServerException;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.application.Platform;
import javafx.concurrent.Service;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.slf4j.Logger;
import tornadofx.control.Field;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

public class DepositController extends WalletFormController implements Initializable {
    private static final Logger log = LoggerFactory.getLogger(DepositController.class);

    //Covers the treasury input, which Sparrow's coin selection does not otherwise know about
    private static final double TREASURY_INPUT_VBYTES = 41.25;
    private static final double OP_RETURN_OVERHEAD_VBYTES = 11;

    private static final long MIN_DEPOSIT = 1000L;
    //A deposit cannot practically be fee-bumped, and becomes invalid if another deposit to the same sidechain is mined first, so it should not wait
    static final double DEPOSIT_FEE_FLOOR = 5.0;
    //The size of a typical deposit: one wallet input, the treasury input, the treasury output, the sidechain address and change
    static final int TYPICAL_DEPOSIT_VBYTES = 203;

    @FXML
    private TextField address;

    @FXML
    private Field sidechainField;

    @FXML
    private Label sidechain;

    @FXML
    private Label sidechainAvailability;

    @FXML
    private Field coinsField;

    @FXML
    private Label coins;

    @FXML
    private TextField amount;

    @FXML
    private Label unitLabel;

    @FXML
    private ToggleButton max;

    @FXML
    private TextField feeRate;

    @FXML
    private Label feeTotal;

    @FXML
    private Label status;

    @FXML
    private Button clearButton;

    @FXML
    private Button createButton;

    @FXML
    private TableView<PastDeposits.PastDeposit> pastDeposits;

    @FXML
    private VBox sidechainRows;

    @FXML
    private Label sidechainListStatus;

    @FXML
    private Button openBitWindow;

    private EnforcerNotice enforcerNotice;
    //Checks BitWindow's enforcer while there is no connection to a server, since BitWindow may be what needs opening for both
    private EnforcerCheckService enforcerCheckService;

    //The Sidechains list beside the form: every active sidechain with its logo, whether it is free, and a link
    private DepositService.StatusService sidechainListService;
    private final Map<Integer, HBox> sidechainRowsBySlot = new HashMap<>();
    private int highlightedSlot = -1;

    //Transactions fetched from the server to show past deposits' amounts and fees, such as the treasury each deposit spent
    private static final Map<Sha256Hash, Transaction> fetchedTransactions = new ConcurrentHashMap<>();
    //Asked for once per connection, so one the server cannot provide is not asked for again on every history change
    private static final Set<Sha256Hash> requestedTransactions = ConcurrentHashMap.newKeySet();
    private FetchService fetchService;

    private UnitFormat format;
    private BitcoinUnit unit;
    private boolean working;
    //Whether the sidechain in the address can take a deposit now, checked in the background when the address is entered and on each new block
    private DepositService.StateService availabilityService;
    private int availabilitySlot = -1;
    private Availability availability = Availability.UNKNOWN;
    private String availabilityMessage;

    enum Availability {
        UNKNOWN, CHECKING, FREE, BUSY, UNCHECKED
    }
    //Set while the app itself changes the amount, so only typing turns Max off
    private boolean settingAmount;
    //The coins chosen on the UTXOs tab with Deposit Selected: when not empty, the deposit spends only these
    private List<BlockTransactionHashIndex> presetUtxos = List.of();

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        EventManager.get().register(this);
    }

    @Override
    public void initializeView() {
        //Shown once the address says which sidechain it is for
        sidechainField.managedProperty().bind(sidechainField.visibleProperty());
        sidechainField.visibleProperty().bind(sidechain.textProperty().isNotEmpty());
        //The Sidechains list's status line takes no room once the list is shown
        sidechainListStatus.managedProperty().bind(sidechainListStatus.visibleProperty());
        sidechainListStatus.visibleProperty().bind(sidechainListStatus.textProperty().isNotEmpty());
        //Shown only when coins were chosen on the UTXOs tab
        coinsField.managedProperty().bind(coinsField.visibleProperty());
        coinsField.visibleProperty().bind(coins.textProperty().isNotEmpty());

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

        enforcerNotice = new EnforcerNotice(openBitWindow, this::refreshSidechainList);
        sidechainListStatus.managedProperty().bind(sidechainListStatus.textProperty().isNotEmpty());
        initializePastDeposits();
        refreshPastDeposits();
        refreshSidechainList();
    }

    private void refreshSidechainList() {
        if(sidechainListService != null) {
            sidechainListService.cancel();
        }
        if(enforcerCheckService != null) {
            enforcerCheckService.cancel();
            enforcerCheckService = null;
        }
        if(!AppServices.isConnected()) {
            sidechainListService = null;
            checkEnforcer();
            return;
        }

        if(sidechainRows.getChildren().isEmpty() && !enforcerNotice.isShown()) {
            sidechainListStatus.setText("Checking the sidechains...");
        }
        DepositService.StatusService service = new DepositService.StatusService();
        sidechainListService = service;
        service.setOnSucceeded(_ -> {
            if(sidechainListService == service) {
                enforcerNotice.clear();
                showSidechainList(service.getValue());
                if(availability == Availability.UNCHECKED && !working) {
                    checkAvailability(availabilitySlot);
                }
            }
        });
        service.setOnFailed(_ -> {
            if(sidechainListService == service) {
                log.debug("Could not list the sidechains", service.getException());
                sidechainListStatus.setText(enforcerNotice.show(service.getException()));
            }
        });
        service.start();
    }

    private void checkEnforcer() {
        String connect = sidechainRows.getChildren().isEmpty() ? "Connect to a server to see the sidechains." : "";
        if(!EnforcerClient.isBitWindow()) {
            enforcerNotice.clear();
            sidechainListStatus.setText(connect);
            return;
        }

        if(sidechainListStatus.getText().isEmpty()) {
            sidechainListStatus.setText(connect);
        }
        EnforcerCheckService service = new EnforcerCheckService();
        enforcerCheckService = service;
        service.setOnSucceeded(_ -> {
            if(enforcerCheckService == service) {
                enforcerNotice.clear();
                sidechainListStatus.setText(connect);
            }
        });
        service.setOnFailed(_ -> {
            if(enforcerCheckService == service) {
                sidechainListStatus.setText(enforcerNotice.show(service.getException()));
            }
        });
        service.start();
    }

    private void showSidechainList(List<DepositService.SidechainStatus> statuses) {
        sidechainRows.getChildren().clear();
        sidechainRowsBySlot.clear();
        for(DepositService.SidechainStatus status : statuses) {
            HBox row = createSidechainRow(status);
            sidechainRows.getChildren().add(row);
            sidechainRowsBySlot.put(status.sidechain().slot(), row);
        }
        sidechainListStatus.setText(statuses.isEmpty() ? "No sidechains are active." : "");
        int slot = highlightedSlot;
        highlightedSlot = -1;
        highlightSidechain(slot);
    }

    private HBox createSidechainRow(DepositService.SidechainStatus status) {
        int slot = status.sidechain().slot();
        String name = Drivechain.getName(slot);
        if(name.equals("Slot " + slot) && !status.sidechain().title().isEmpty()) {
            name = status.sidechain().title();
        }
        Optional<SidechainInfo> info = SidechainInfo.get(slot);

        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("sidechain-name");
        Label detail = new Label("Slot " + slot + " \u00b7 " + getStatusText(status.status()));
        detail.getStyleClass().add("sidechain-detail");
        switch(status.status()) {
            case FREE, FIRST_DEPOSIT -> detail.getStyleClass().add("sidechain-free");
            case BUSY -> detail.getStyleClass().add("sidechain-busy");
            case BLOCKED -> detail.getStyleClass().add("sidechain-blocked");
            default -> {}
        }
        String tooltip = switch(status.status()) {
            case FIRST_DEPOSIT -> "No one has deposited to this sidechain yet, so a deposit would create its treasury.";
            case BUSY -> "Only one deposit or withdrawal per sidechain can be mined in each block. This is checked again when the next block arrives.";
            default -> status.message();
        };
        if(tooltip != null) {
            detail.setTooltip(new Tooltip(tooltip));
        }

        VBox text = new VBox(2, nameLabel, detail);
        info.filter(i -> i.link() != null).ifPresent(i -> {
            Hyperlink link = new Hyperlink(i.linkText());
            link.setTooltip(new Tooltip(i.link()));
            link.setOnAction(_ -> AppServices.get().getApplication().getHostServices().showDocument(i.link()));
            text.getChildren().add(link);
        });

        HBox row = new HBox(10, createSidechainLogo(info.map(SidechainInfo::getLogoResource).orElse(null), name, 36), text);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("sidechain-row");
        return row;
    }

    static String getStatusText(DepositService.Status status) {
        return switch(status) {
            case FREE -> "Free";
            case FIRST_DEPOSIT -> "Free, no deposits yet";
            case BUSY -> "Busy";
            case BLOCKED -> "Do not deposit";
            case UNCHECKED -> "Could not check";
        };
    }

    static Node createSidechainLogo(String resource, String name, double size) {
        if(resource != null) {
            InputStream stream = DepositController.class.getResourceAsStream(resource);
            if(stream != null) {
                ImageView view = new ImageView(new Image(stream, size * 2, size * 2, true, true));
                view.setFitWidth(size);
                view.setFitHeight(size);
                view.setSmooth(true);
                return view;
            }
        }
        StackPane tile = new StackPane(new Label(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT)));
        tile.getStyleClass().add("sidechain-initial");
        tile.setMinSize(size, size);
        tile.setMaxSize(size, size);
        return tile;
    }

    private void highlightSidechain(int slot) {
        if(slot == highlightedSlot) {
            return;
        }
        HBox previous = sidechainRowsBySlot.get(highlightedSlot);
        if(previous != null) {
            previous.getStyleClass().remove("sidechain-row-selected");
        }
        highlightedSlot = slot;
        HBox row = sidechainRowsBySlot.get(slot);
        if(row != null) {
            row.getStyleClass().add("sidechain-row-selected");
        }
    }

    private void initializePastDeposits() {
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        TableColumn<PastDeposits.PastDeposit, String> date = column("Date", 130, deposit -> deposit.isConfirmed() && deposit.date() != null ? dateFormat.format(deposit.date()) : "Waiting for a block");
        TableColumn<PastDeposits.PastDeposit, String> block = column("Block", 80, deposit -> deposit.isConfirmed() ? String.format("%,d", deposit.height()) : "Pending");
        TableColumn<PastDeposits.PastDeposit, String> sidechainColumn = column("Sidechain", 140, deposit -> Drivechain.getName(deposit.slot()) + " (slot " + deposit.slot() + ")");
        TableColumn<PastDeposits.PastDeposit, String> amountColumn = column("Amount", 130, deposit -> deposit.amount() == null ? "..." : formatAmount(deposit.amount()));
        TableColumn<PastDeposits.PastDeposit, String> fee = column("Fee", 90, deposit -> deposit.fee() == null ? "..." : format.formatSatsValue(deposit.fee()) + " sats");
        TableColumn<PastDeposits.PastDeposit, String> sidechainAddress = column("Sidechain Address", 200, deposit -> deposit.sidechainAddress() == null ? "Not readable" : deposit.sidechainAddress());
        amountColumn.setStyle("-fx-alignment: CENTER-RIGHT;");
        fee.setStyle("-fx-alignment: CENTER-RIGHT;");
        block.setStyle("-fx-alignment: CENTER-RIGHT;");
        pastDeposits.getColumns().setAll(List.of(date, block, sidechainColumn, amountColumn, fee, sidechainAddress));

        pastDeposits.setRowFactory(_ -> {
            TableRow<PastDeposits.PastDeposit> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if(event.getClickCount() == 2 && !row.isEmpty()) {
                    EventManager.get().post(new ViewTransactionEvent(pastDeposits.getScene().getWindow(), row.getItem().blockTransaction()));
                }
            });
            row.itemProperty().addListener((_, _, deposit) -> row.setTooltip(deposit == null ? null : new Tooltip("Transaction " + deposit.txid())));
            return row;
        });
    }

    private static TableColumn<PastDeposits.PastDeposit, String> column(String title, double width, Function<PastDeposits.PastDeposit, String> text) {
        TableColumn<PastDeposits.PastDeposit, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setSortable(false);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
        return column;
    }

    private String formatAmount(long sats) {
        return unit == BitcoinUnit.BTC ? format.formatBtcValue(sats) + " ECX" : format.formatSatsValue(sats) + " sats";
    }

    private void refreshPastDeposits() {
        Wallet wallet = getWalletForm().getWallet();
        pastDeposits.getItems().setAll(PastDeposits.find(wallet, fetchedTransactions::get));
        pastDeposits.refresh();

        Set<Sha256Hash> missing = new LinkedHashSet<>(PastDeposits.getMissingTransactions(wallet, fetchedTransactions::get));
        missing.removeAll(requestedTransactions);
        if(missing.isEmpty() || !AppServices.isConnected() || (fetchService != null && fetchService.isRunning())) {
            return;
        }

        requestedTransactions.addAll(missing);
        fetchService = new FetchService(missing);
        fetchService.setOnSucceeded(_ -> {
            fetchedTransactions.putAll(fetchService.getValue());
            refreshPastDeposits();
        });
        fetchService.setOnFailed(_ -> {
            log.warn("Could not fetch the transactions spent by past deposits", fetchService.getException());
            requestedTransactions.removeAll(missing);
        });
        fetchService.start();
    }

    private String getInitialFeeRate() {
        double rate = getSuggestedFeeRate();
        return BigDecimal.valueOf(rate).setScale(2, RoundingMode.CEILING).stripTrailingZeros().toPlainString();
    }

    private static double getSuggestedFeeRate() {
        return getSuggestedFeeRate(AppServices.getTargetBlockFeeRates(), AppServices.getFallbackFeeRate(), AppServices.getMinimumRelayFeeRate());
    }

    /**
     * @return the fee rate for being mined in the next block, but never below {@link #DEPOSIT_FEE_FLOOR} or the minimum relay fee rate
     */
    static double getSuggestedFeeRate(Map<Integer, Double> targetBlockFeeRates, double fallbackFeeRate, double minimumRelayFeeRate) {
        Double nextBlock = targetBlockFeeRates == null ? null : targetBlockFeeRates.get(1);
        return Math.max(Math.max(nextBlock == null ? fallbackFeeRate : nextBlock, DEPOSIT_FEE_FLOOR), minimumRelayFeeRate);
    }

    /**
     * @return about what a typical deposit pays at this fee rate, in sats
     */
    static long getTypicalFee(double rate) {
        return (long)Math.ceil(rate * TYPICAL_DEPOSIT_VBYTES);
    }

    private void updateUnit(UnitFormat unitFormat, BitcoinUnit bitcoinUnit) {
        Long sats = unit == null ? null : getAmount();
        format = unitFormat == null ? UnitFormat.DOT : unitFormat;
        unit = bitcoinUnit == null || bitcoinUnit == BitcoinUnit.AUTO ? getWalletForm().getWallet().getAutoUnit() : bitcoinUnit;
        setAmountText("");
        amount.setTextFormatter(new CoinTextFormatter(format, unit));
        unitLabel.setText(unit == BitcoinUnit.BTC ? "ECX" : "sats");
        showPresetUtxos();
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
        setPresetUtxos(List.of());
        max.setSelected(false);
        setAmountText("");
        feeRate.setText(getInitialFeeRate());
        update();
    }

    @FXML
    private void useAnyCoins(ActionEvent event) {
        setPresetUtxos(List.of());
        update();
    }

    private void setPresetUtxos(List<BlockTransactionHashIndex> utxos) {
        presetUtxos = List.copyOf(utxos);
        showPresetUtxos();
    }

    private void showPresetUtxos() {
        if(presetUtxos.isEmpty()) {
            coins.setText("");
            return;
        }

        long total = presetUtxos.stream().mapToLong(BlockTransactionHashIndex::getValue).sum();
        String value = unit == BitcoinUnit.BTC ? format.formatBtcValue(total) + " ECX" : format.formatSatsValue(total) + " sats";
        coins.setText("Only the " + (presetUtxos.size() == 1 ? "selected coin" : presetUtxos.size() + " selected coins") + " (" + value + ")");
    }

    /**
     * Drops chosen coins that are no longer in the wallet, such as ones spent since they were chosen
     */
    private void prunePresetUtxos() {
        if(presetUtxos.isEmpty()) {
            return;
        }

        Set<BlockTransactionHashIndex> spendable = getWalletForm().getWallet().getSpendableUtxos().keySet();
        List<BlockTransactionHashIndex> remaining = presetUtxos.stream()
                .filter(utxo -> spendable.stream().anyMatch(s -> s.getHash().equals(utxo.getHash()) && s.getIndex() == utxo.getIndex())).toList();
        if(remaining.size() != presetUtxos.size()) {
            if(remaining.isEmpty()) {
                //Never fall back to any coins without being asked: leave Max off so nothing is filled in
                max.setSelected(false);
            }
            setPresetUtxos(remaining);
        }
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
                    Config.get().isGroupByAddress(), Config.get().isIncludeMempoolOutputs(), presetUtxos);
            text = unit == BitcoinUnit.BTC ? format.formatBtcValue(sats) : format.formatSatsValue(sats);
        } catch(InsufficientFundsException e) {
            message = presetUtxos.isEmpty() ? "There is not enough ECX available in this wallet to make a deposit." :
                    "The selected coins are not enough to make a deposit.";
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
        Double typicalRate = getFeeRate();
        feeTotal.setText(typicalRate == null ? "" : "= " + format.formatSatsValue(getTypicalFee(typicalRate)) + " sats");
        String maxMessage = updateMax();
        String message = maxMessage == null ? "" : maxMessage;
        sidechain.setText("");
        int addressSlot = -1;
        boolean valid = false;
        if(!address.getText().isBlank()) {
            try {
                DepositAddress depositAddress = DepositAddress.fromString(address.getText());
                sidechain.setText(Drivechain.getName(depositAddress.slot()) + " (slot " + depositAddress.slot() + ")");
                addressSlot = depositAddress.slot();
                if(depositAddress.slot() != availabilitySlot) {
                    checkAvailability(depositAddress.slot());
                }
                Long sats = getAmount();
                Double rate = getFeeRate();
                if(!max.isSelected() && sats == null) {
                    message = amount.getText().isBlank() ? "" : "Enter a valid amount.";
                } else if(!max.isSelected() && sats < MIN_DEPOSIT) {
                    message = "The minimum deposit is " + format.formatSatsValue(MIN_DEPOSIT) + " sats.";
                } else if(rate == null || rate < AppServices.getMinimumRelayFeeRate()) {
                    message = "The fee rate must be at least " + AppServices.getMinimumRelayFeeRate() + " sats/vB.";
                } else if(availability == Availability.BUSY) {
                    message = availabilityMessage;
                } else if(maxMessage == null) {
                    valid = true;
                    double suggested = getSuggestedFeeRate();
                    if(rate < suggested) {
                        message = "Low fee: this deposit may wait. If another deposit to this sidechain is mined first, this one becomes invalid and must be made again. " +
                                "The suggested fee rate is " + BigDecimal.valueOf(suggested).setScale(2, RoundingMode.CEILING).stripTrailingZeros().toPlainString() + " sats/vB.";
                    }
                }
            } catch(IllegalArgumentException e) {
                message = e.getMessage();
            }
        }
        highlightSidechain(addressSlot);
        if(sidechain.getText().isEmpty() && availabilitySlot >= 0) {
            clearAvailability();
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

    private void checkAvailability(int slot) {
        if(availabilityService != null) {
            availabilityService.cancel();
        }
        availabilitySlot = slot;
        if(!AppServices.isConnected()) {
            showAvailability(Availability.UNKNOWN, null);
            return;
        }

        showAvailability(Availability.CHECKING, null);
        DepositService.StateService service = new DepositService.StateService(slot);
        availabilityService = service;
        service.setOnSucceeded(_ -> {
            if(availabilityService == service) {
                showAvailability(Availability.FREE, null);
            }
        });
        service.setOnFailed(_ -> {
            if(availabilityService == service) {
                Throwable e = service.getException();
                showAvailability(e instanceof DepositService.SidechainBusyException ? Availability.BUSY : Availability.UNCHECKED, e.getMessage());
            }
        });
        service.start();
    }

    private void clearAvailability() {
        if(availabilityService != null) {
            availabilityService.cancel();
            availabilityService = null;
        }
        availabilitySlot = -1;
        showAvailability(Availability.UNKNOWN, null);
    }

    private void showAvailability(Availability availability, String message) {
        this.availability = availability;
        this.availabilityMessage = message;
        sidechainAvailability.getStyleClass().removeAll("sidechain-free", "sidechain-busy");
        sidechainAvailability.setTooltip(null);
        switch(availability) {
            case CHECKING -> sidechainAvailability.setText("Checking whether it is free...");
            case FREE -> {
                sidechainAvailability.setText("Free: a deposit can be made now");
                sidechainAvailability.getStyleClass().add("sidechain-free");
            }
            case BUSY -> {
                sidechainAvailability.setText("Busy: another deposit or withdrawal is waiting");
                sidechainAvailability.getStyleClass().add("sidechain-busy");
                sidechainAvailability.setTooltip(new Tooltip("Only one deposit or withdrawal per sidechain can be mined in each block. " +
                        "This is checked again when the next block arrives."));
            }
            case UNCHECKED -> {
                sidechainAvailability.setText("Could not check whether it is free");
                sidechainAvailability.setTooltip(message == null ? null : new Tooltip(message));
            }
            default -> sidechainAvailability.setText("");
        }
        update();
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
        BuildService buildService = new BuildService(wallet, depositAddress, state.treasury().orElse(null), sats, sendMax, rate, presetUtxos);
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
        String insufficient = presetUtxos.isEmpty() ? "There is not enough ECX available in this wallet for this deposit and its fee." :
                "The selected coins are not enough for this deposit and its fee.";
        setWorking(false, e instanceof InsufficientFundsException ? insufficient : e.getMessage());
    }

    private boolean confirm(DepositAddress depositAddress, DepositService.SidechainState state, WalletTransaction walletTransaction) {
        long deposited = walletTransaction.getPayments().getFirst().getAmount();
        DepositReviewDialog dialog = new DepositReviewDialog(state.sidechain(), depositAddress.address(), format.formatBtcValue(deposited),
                format.formatSatsValue(walletTransaction.getFee()), state.treasury().map(treasury -> format.formatBtcValue(treasury.getValue())).orElse(null));
        dialog.initOwner(createButton.getScene().getWindow());
        AppServices.setStageIcon(dialog.getDialogPane().getScene().getWindow());
        AppServices.moveToActiveWindowScreen(dialog);
        Optional<ButtonType> choice = dialog.showAndWait();
        return choice.isPresent() && choice.get() == DepositReviewDialog.CREATE;
    }

    @Subscribe
    public void unitFormatChanged(UnitFormatChangedEvent event) {
        updateUnit(event.getUnitFormat(), event.getBitcoinUnit());
        update();
        pastDeposits.refresh();
    }

    @Subscribe
    public void bitcoinUnitChanged(BitcoinUnitChangedEvent event) {
        updateUnit(Config.get().getUnitFormat(), event.getBitcoinUnit());
        update();
        pastDeposits.refresh();
    }

    @Subscribe
    public void walletHistoryChanged(WalletHistoryChangedEvent event) {
        if(event.getWallet().equals(getWalletForm().getWallet())) {
            boolean hadPreset = !presetUtxos.isEmpty();
            prunePresetUtxos();
            if(max.isSelected() || hadPreset) {
                update();
            }
            refreshPastDeposits();
        }
    }

    @Subscribe
    public void depositUtxos(DepositUtxosEvent event) {
        if(event.getWallet().equals(getWalletForm().getWallet()) && !event.getUtxos().isEmpty() && !working) {
            setPresetUtxos(event.getUtxos());
            //Deposit all of the chosen coins, less the fee, unless an amount is typed in
            max.setSelected(true);
            update();
        }
    }

    @Subscribe
    public void connection(ConnectionEvent event) {
        requestedTransactions.clear();
        Platform.runLater(() -> {
            if(availabilitySlot >= 0) {
                checkAvailability(availabilitySlot);
            }
            update();
            refreshPastDeposits();
            refreshSidechainList();
        });
    }

    @Subscribe
    public void disconnection(DisconnectionEvent event) {
        Platform.runLater(() -> {
            update();
            refreshSidechainList();
        });
    }

    @Subscribe
    public void newBlock(NewBlockEvent event) {
        //A waiting deposit or withdrawal may have been mined, freeing the sidechain
        Platform.runLater(() -> {
            if(availabilitySlot >= 0 && !working) {
                checkAvailability(availabilitySlot);
            }
            refreshSidechainList();
        });
    }

    private static class FetchService extends Service<Map<Sha256Hash, Transaction>> {
        private final Set<Sha256Hash> txids;

        public FetchService(Set<Sha256Hash> txids) {
            this.txids = txids;
        }

        @Override
        protected Task<Map<Sha256Hash, Transaction>> createTask() {
            return new Task<>() {
                @Override
                protected Map<Sha256Hash, Transaction> call() throws ServerException {
                    ElectrumServer electrumServer = new ElectrumServer();
                    Map<Sha256Hash, Transaction> fetched = new HashMap<>();
                    for(Sha256Hash txid : txids) {
                        BlockTransaction blockTransaction = electrumServer.getTransaction(txid);
                        if(blockTransaction != null && blockTransaction.getTransaction() != null) {
                            fetched.put(txid, blockTransaction.getTransaction());
                        }
                    }
                    return fetched;
                }
            };
        }
    }

    private static class BuildService extends Service<WalletTransaction> {
        private final Wallet wallet;
        private final DepositAddress depositAddress;
        private final Treasury treasury;
        private final long sats;
        private final boolean sendMax;
        private final double rate;
        private final List<BlockTransactionHashIndex> presetUtxos;

        public BuildService(Wallet wallet, DepositAddress depositAddress, Treasury treasury, long sats, boolean sendMax, double rate, List<BlockTransactionHashIndex> presetUtxos) {
            this.wallet = wallet;
            this.depositAddress = depositAddress;
            this.treasury = treasury;
            this.sats = sats;
            this.sendMax = sendMax;
            this.rate = rate;
            this.presetUtxos = presetUtxos;
        }

        @Override
        protected Task<WalletTransaction> createTask() {
            return new Task<>() {
                @Override
                protected WalletTransaction call() throws Exception {
                    return createDeposit(wallet, depositAddress, treasury, sats, sendMax, rate, AppServices.getMinimumRelayFeeRate(), AppServices.getCurrentBlockHeight(),
                            Config.get().isGroupByAddress(), Config.get().isIncludeMempoolOutputs(), presetUtxos);
                }
            };
        }
    }

    /**
     * The treasury affects only the size of the transaction, so any one will do, as will any address of a typical length if there is not one yet
     */
    static long getMaxDeposit(Wallet wallet, DepositAddress depositAddress, double rate, double minRelayFeeRate, Integer blockHeight,
                              boolean groupByAddress, boolean includeMempoolOutputs) throws InsufficientFundsException {
        return getMaxDeposit(wallet, depositAddress, rate, minRelayFeeRate, blockHeight, groupByAddress, includeMempoolOutputs, List.of());
    }

    static long getMaxDeposit(Wallet wallet, DepositAddress depositAddress, double rate, double minRelayFeeRate, Integer blockHeight,
                              boolean groupByAddress, boolean includeMempoolOutputs, Collection<BlockTransactionHashIndex> presetUtxos) throws InsufficientFundsException {
        DepositAddress address = depositAddress == null ? new DepositAddress(9, "1".repeat(28)) : depositAddress;
        Transaction transaction = new Transaction();
        transaction.addInput(Sha256Hash.ZERO_HASH, 0, new Script(new byte[0]));
        transaction.addOutput(1, Drivechain.getTreasuryScript(address.slot()));
        Treasury treasury = new Treasury(address.slot(), transaction, 0);
        return createDeposit(wallet, address, treasury, MIN_DEPOSIT, true, rate, minRelayFeeRate, blockHeight, groupByAddress, includeMempoolOutputs, presetUtxos)
                .getPayments().getFirst().getAmount();
    }

    static WalletTransaction createDeposit(Wallet wallet, DepositAddress depositAddress, Treasury treasury, long sats, boolean sendMax, double rate, double minRelayFeeRate,
                                           Integer blockHeight, boolean groupByAddress, boolean includeMempoolOutputs) throws InsufficientFundsException {
        return createDeposit(wallet, depositAddress, treasury, sats, sendMax, rate, minRelayFeeRate, blockHeight, groupByAddress, includeMempoolOutputs, List.of());
    }

    /**
     * @param presetUtxos when not empty, the deposit spends exactly these coins (any not needed for the amount come back as change), as Send does with Send Selected
     */
    static WalletTransaction createDeposit(Wallet wallet, DepositAddress depositAddress, Treasury treasury, long sats, boolean sendMax, double rate, double minRelayFeeRate,
                                           Integer blockHeight, boolean groupByAddress, boolean includeMempoolOutputs,
                                           Collection<BlockTransactionHashIndex> presetUtxos) throws InsufficientFundsException {
        if(wallet.getPolicyType() == PolicyType.SINGLE_SP) {
            throw new IllegalArgumentException("Silent payment wallets cannot make deposits.");
        }

        DepositPayment payment = new DepositPayment(depositAddress, treasury, sats, sendMax);
        List<UtxoSelector> selectors;
        if(presetUtxos != null && !presetUtxos.isEmpty()) {
            //requireAll: if any chosen coin is no longer spendable, fail rather than quietly deposit from fewer coins
            selectors = List.of(new PresetUtxoSelector(presetUtxos, false, true));
        } else if(sendMax) {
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
