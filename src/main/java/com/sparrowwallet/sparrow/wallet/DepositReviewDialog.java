package com.sparrowwallet.sparrow.wallet;

import com.sparrowwallet.drongo.drivechain.Drivechain;
import com.sparrowwallet.sparrow.AppServices;
import com.sparrowwallet.sparrow.drivechain.Sidechain;
import com.sparrowwallet.sparrow.drivechain.SidechainInfo;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;
import java.util.ArrayList;
import java.util.List;

/**
 * Asks the user to check a deposit before its transaction is created. Laid out like ECX Signer's "Deposit to" screen, so
 * the two can be compared: the sidechain's name and logo, the amount, and the sidechain address with its start and end
 * picked out, then the fee and the treasury.
 */
class DepositReviewDialog extends Dialog<ButtonType> {
    static final ButtonType BACK = new ButtonType("Back", ButtonBar.ButtonData.CANCEL_CLOSE);
    static final ButtonType CREATE = new ButtonType("Create Transaction", ButtonBar.ButtonData.OK_DONE);

    //The most address characters on one line of the dialog
    static final int ADDRESS_LINE_MAX = 30;

    //How many characters at each end of the address are picked out, as on ECX Signer
    static final int ADDRESS_ENDS = 7;

    /**
     * @param treasury the ECX already in the sidechain's treasury, or null if this is its first deposit
     */
    DepositReviewDialog(Sidechain sidechain, String sidechainAddress, String amount, String fee, String treasury) {
        int slot = sidechain.slot();
        String name = Drivechain.getName(slot);
        if(name.equals("Slot " + slot) && !sidechain.title().isEmpty()) {
            name = sidechain.title();
        }

        setTitle("Review Deposit");
        DialogPane pane = getDialogPane();
        pane.getStylesheets().add(AppServices.class.getResource("general.css").toExternalForm());
        pane.getStylesheets().add(AppServices.class.getResource("wallet/wallet.css").toExternalForm());
        pane.getStyleClass().add("deposit-review");

        Label title = new Label("Deposit to " + name);
        title.getStyleClass().add("deposit-review-title");
        Node logo = DepositController.createSidechainLogo(SidechainInfo.get(slot).map(SidechainInfo::getLogoResource).orElse(null), name, 72);
        Label amountLabel = new Label(amount + " ECX");
        amountLabel.getStyleClass().add("deposit-review-amount");
        TextFlow address = createAddress(sidechainAddress);

        VBox top = new VBox(14, title, logo, amountLabel, address);
        top.setAlignment(Pos.CENTER);

        GridPane details = new GridPane(14, 6);
        details.getStyleClass().add("deposit-review-details");
        addDetail(details, 0, "Sidechain:", sidechain.toString());
        addDetail(details, 1, "Fee:", fee + " sats");
        addDetail(details, 2, "Treasury:", treasury == null ? "None yet: this is the first deposit to this sidechain, and creates its treasury." :
                "The transaction's treasury output also includes the " + treasury + " ECX already in the sidechain. That is not coming from your wallet.");

        Label note = new Label("Moving ECX back from a sidechain is started from the sidechain's own wallet, needs approval by miners, and can take a long time.");
        note.setWrapText(true);
        note.getStyleClass().add("deposit-review-note");

        VBox content = new VBox(18, top, new Separator(), details, note);
        pane.setContent(content);
        pane.getButtonTypes().addAll(BACK, CREATE);
        pane.setPrefWidth(480);
        setResizable(true);
    }

    private static void addDetail(GridPane grid, int row, String label, String value) {
        Label name = new Label(label);
        name.getStyleClass().add("deposit-review-label");
        name.setMinWidth(Region.USE_PREF_SIZE);
        Label text = new Label(value);
        text.setWrapText(true);
        GridPane.setValignment(name, javafx.geometry.VPos.TOP);
        grid.add(name, 0, row);
        grid.add(text, 1, row);
    }

    private static TextFlow createAddress(String address) {
        TextFlow flow = new TextFlow();
        int start = 0;
        List<String> lines = addressLines(address);
        for(int l = 0; l < lines.size(); l++) {
            if(l > 0) {
                flow.getChildren().add(new Text("\n"));
            }
            String line = lines.get(l);
            //Within the line, colour the address's first and last characters, with a space either side of the middle
            int headEnd = Math.min(line.length(), Math.max(0, ADDRESS_ENDS - start));
            int tailStart = Math.max(headEnd, Math.min(line.length(), address.length() - ADDRESS_ENDS - start));
            if(address.length() <= 2 * ADDRESS_ENDS) {
                headEnd = line.length();
                tailStart = line.length();
            }
            addAddressText(flow, line.substring(0, headEnd), "deposit-review-address-end");
            String middle = line.substring(headEnd, tailStart);
            if(!middle.isEmpty()) {
                addAddressText(flow, (headEnd > 0 ? " " : "") + middle + (tailStart < line.length() ? " " : ""), "deposit-review-address-middle");
            } else if(headEnd > 0 && tailStart < line.length()) {
                addAddressText(flow, " ", "deposit-review-address-middle");
            }
            addAddressText(flow, line.substring(tailStart), "deposit-review-address-end");
            start += line.length();
        }
        flow.setTextAlignment(TextAlignment.CENTER);
        flow.setMaxWidth(400);
        return flow;
    }

    private static void addAddressText(TextFlow flow, String value, String styleClass) {
        if(!value.isEmpty()) {
            Text text = new Text(value);
            text.getStyleClass().addAll("deposit-review-address", styleClass);
            flow.getChildren().add(text);
        }
    }

    /**
     * Splits an address into lines of even length, so a long address breaks in its middle rather than after its start
     */
    static List<String> addressLines(String address) {
        int lineCount = Math.max(1, (address.length() + ADDRESS_LINE_MAX - 1) / ADDRESS_LINE_MAX);
        int perLine = (address.length() + lineCount - 1) / lineCount;
        List<String> lines = new ArrayList<>();
        for(int i = 0; i < address.length(); i += perLine) {
            lines.add(address.substring(i, Math.min(address.length(), i + perLine)));
        }
        return lines;
    }

    /**
     * @return the address's start, middle and end; a short address is all start
     */
    static String[] splitAddress(String address) {
        if(address.length() <= 2 * ADDRESS_ENDS) {
            return new String[] {address, "", ""};
        }
        return new String[] {address.substring(0, ADDRESS_ENDS), address.substring(ADDRESS_ENDS, address.length() - ADDRESS_ENDS), address.substring(address.length() - ADDRESS_ENDS)};
    }
}
