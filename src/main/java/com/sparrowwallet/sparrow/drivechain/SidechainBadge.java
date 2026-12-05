package com.sparrowwallet.sparrow.drivechain;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.Map;

/**
 * A small round badge identifying a sidechain: a colored circle with the sidechain's initials. Each known sidechain has its own
 * color, and a slot without a known name gets a grey badge with its slot number.
 */
public final class SidechainBadge {
    private record Style(String initials, String color) {
    }

    //Colors are dark enough for white initials to be readable on them
    private static final Map<Integer, Style> STYLES = Map.of(
            8, new Style("S", "#7b3fe4"),     //Solana
            9, new Style("T", "#c2410c"),     //Thunder
            24, new Style("E+", "#0f766e"),   //Elements+
            46, new Style("F", "#1d4ed8"),    //Flush
            47, new Style("Sh", "#b45309"),   //Shuttle
            88, new Style("SP", "#be185d"),   //Sidepot
            98, new Style("Z", "#047857"),    //zSide
            130, new Style("FB", "#4338ca"),  //FreeBank
            131, new Style("Ta", "#6b7280")   //Tally, which cannot be used
    );

    private static final String UNKNOWN_COLOR = "#52525b";

    private SidechainBadge() {
    }

    public static String getInitials(int slot) {
        Style style = STYLES.get(slot);
        return style == null ? Integer.toString(slot) : style.initials();
    }

    public static String getColor(int slot) {
        Style style = STYLES.get(slot);
        return style == null ? UNKNOWN_COLOR : style.color();
    }

    /**
     * @param slot the sidechain's slot
     * @param size the badge's diameter in pixels
     */
    public static Node create(int slot, double size) {
        Circle circle = new Circle(size / 2, Color.web(getColor(slot)));
        circle.setStroke(Color.web("#ffffff", 0.35));
        circle.setStrokeWidth(Math.max(1, size / 20));

        String initials = getInitials(slot);
        Label label = new Label(initials);
        label.setTextFill(Color.WHITE);
        label.setFont(Font.font(null, FontWeight.BOLD, size * (initials.length() > 2 ? 0.32 : initials.length() > 1 ? 0.38 : 0.5)));
        label.setMinSize(Label.USE_PREF_SIZE, Label.USE_PREF_SIZE);

        StackPane badge = new StackPane(circle, label);
        badge.setAlignment(Pos.CENTER);
        badge.setMinSize(size, size);
        badge.setPrefSize(size, size);
        badge.setMaxSize(size, size);
        badge.getStyleClass().add("sidechain-badge");
        return badge;
    }
}
