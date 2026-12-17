# eCash Nest

A desktop wallet for eCash (ECX), forked from [Sparrow Wallet](https://github.com/sparrowwallet/sparrow) 2.5.7, with
drivechain deposits.

**Early software, not audited. Use it only with amounts you can afford to lose.** There are no release downloads yet.
eCash Nest is not affiliated with or endorsed by Sparrow Wallet; please don't send its bugs to Sparrow.

- ECX is the only chain. There is no replay protection or coin splitting: a spend of coins from before the fork could
  also be valid on the other chain.
- **Deposit to Sidechain**: builds the deposit and checks the sidechain's treasury against the Electrum server.
- **Withdrawal Bundles**: shows miners' votes on sidechain withdrawals. Withdrawals are started in the sidechain's wallet.
- Receive addresses can be reserved for a sidechain withdrawal.
- Intended for use with ECX Signer by QR code; that has not been tested on a device yet.

Sidechain data comes from a hosted enforcer (`enforcerUrl` in the config file). Wallet data is kept in `~/.ecashnest`.

## Download

Releases are on the [Releases page](https://github.com/vake21/ecash-nest/releases): for now, a
macOS app for Apple silicon. eCash Nest is experimental and the app is not signed by Apple, so the
first time macOS blocks it: open System Settings > Privacy & Security, scroll down, and click
Open Anyway next to eCash Nest. Check the download first. Releases are signed with
this key ([release-key.asc](release-key.asc)):

```
18DC FBE8 E248 B2BE CA80  8A00 0E66 5934 BE29 0047
```

```bash
gpg --import release-key.asc                  # once
gpg --verify SHA256SUMS.asc SHA256SUMS         # must say "Good signature" from that fingerprint
shasum -a 256 --check --ignore-missing SHA256SUMS   # must say OK for the zip
```

## Building
Requires Java 25. Developed on macOS; other platforms are untested.

    git clone --recursive https://github.com/vake21/ecash-nest.git
    cd ecash-nest
    ./gradlew run

`./gradlew test` runs the tests.

## License
Apache License 2.0: see [LICENSE](LICENSE), [NOTICE](NOTICE) and [licenses/](licenses/). The packaged app also
contains Tor, which is GPL-3.0, so the app as distributed follows the GPL-3.0 as a whole; NOTICE says where the
complete source is. The eCash Nest logo is all rights reserved and not covered by either licence (see NOTICE). Sparrow, drongo and lark are by
Craig Raw and contributors.
