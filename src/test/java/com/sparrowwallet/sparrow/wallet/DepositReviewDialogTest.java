package com.sparrowwallet.sparrow.wallet;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class DepositReviewDialogTest {
    @Test
    public void addressEndsArePickedOutAsOnEcxSigner() {
        Assertions.assertArrayEquals(new String[] {"fl1q8z2", "u5yq3m6f0x4d7w9c2t5n8v3k6j0h", "4s2ad9g"},
                DepositReviewDialog.splitAddress("fl1q8z2u5yq3m6f0x4d7w9c2t5n8v3k6j0h4s2ad9g"));
        Assertions.assertArrayEquals(new String[] {"short", "", ""}, DepositReviewDialog.splitAddress("short"));
        Assertions.assertArrayEquals(new String[] {"12345678901234", "", ""}, DepositReviewDialog.splitAddress("12345678901234"));
    }

    @Test
    public void longAddressesBreakIntoEvenLines() {
        Assertions.assertEquals(java.util.List.of("7xKXtg2CW87d97TXJSDpbD", "5jBkheTqA83TZRuJosgAsU"), DepositReviewDialog.addressLines("7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"));
        Assertions.assertEquals(java.util.List.of("s47_3QJmnh7fWbGvXqP", "2kLzR9tYc5uE8dNs1Va"), DepositReviewDialog.addressLines("s47_3QJmnh7fWbGvXqP2kLzR9tYc5uE8dNs1Va"));
        for(String line : DepositReviewDialog.addressLines("fl1q8z2u5yq3m6f0x4d7w9c2t5n8v3k6j0h4s2ad9g")) {
            Assertions.assertTrue(line.length() <= DepositReviewDialog.ADDRESS_LINE_MAX);
        }
        Assertions.assertEquals(java.util.List.of("short"), DepositReviewDialog.addressLines("short"));
    }
}
