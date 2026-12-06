package com.sparrowwallet.sparrow.drivechain;

import com.sparrowwallet.drongo.drivechain.Drivechain;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Optional;

public class SidechainInfoTest {
    @Test
    public void everyNamedSidechainHasALogoOrLink() {
        for(int slot = 0; slot < 256; slot++) {
            if(!Drivechain.getName(slot).equals("Slot " + slot)) {
                Assertions.assertTrue(SidechainInfo.get(slot).isPresent(), "No details for " + Drivechain.getName(slot));
            }
        }
    }

    @Test
    public void linksAreHttpsAndLogosExist() {
        SidechainInfo.getKnown().forEach((slot, info) -> {
            if(info.link() != null) {
                Assertions.assertTrue(info.link().startsWith("https://"), info.link());
                Assertions.assertNotNull(info.linkText());
            }
            if(info.getLogoResource() != null) {
                Assertions.assertNotNull(SidechainInfo.class.getResource(info.getLogoResource()), info.getLogoResource());
            }
        });
        Assertions.assertTrue(SidechainInfo.get(200).isEmpty());
    }

    @Test
    public void statusFollowsTheTreasuryCheck() {
        Sidechain thunder = new Sidechain(9, "Thunder");
        Assertions.assertEquals(DepositService.Status.FIRST_DEPOSIT,
                DepositService.getStatus(thunder, () -> new DepositService.SidechainState(thunder, Optional.empty())).status());
        Assertions.assertEquals(DepositService.Status.BUSY,
                DepositService.getStatus(thunder, () -> { throw new DepositService.SidechainBusyException(thunder); }).status());
        DepositService.SidechainStatus unchecked = DepositService.getStatus(thunder, () -> { throw new IOException("offline"); });
        Assertions.assertEquals(DepositService.Status.UNCHECKED, unchecked.status());
        Assertions.assertEquals("offline", unchecked.message());

        //A blocked sidechain is not checked at all
        Sidechain tally = new Sidechain(131, "Tally");
        DepositService.SidechainStatus blocked = DepositService.getStatus(tally, () -> { throw new AssertionError("checked"); });
        Assertions.assertEquals(DepositService.Status.BLOCKED, blocked.status());
        Assertions.assertEquals(tally.getBlockedReason(), blocked.message());
    }
}
