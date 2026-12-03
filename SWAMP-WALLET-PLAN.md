# Swamp Wallet: a full-feature ECX desktop wallet (Sparrow fork) with drivechain deposits

## Context
The user wants a full ECX desktop wallet that also builds drivechain deposits and works with ECX Signer by QR.
Fork Sparrow (and its `drongo` library), both Apache-2.0. Upstream source read: 2.5.8 (latest release 2.5.7).

## User decisions
- Name **Swamp Wallet** (known minor clashes: dead SWP portfolio tracker, an Ergo wallet repo). Trademarks not searched.
- All files in **`~/Desktop/Swamp Wallet/`**.
- **No coin splitting, no replay protection**: no locktime marker, warnings or checks. Consequence accepted: a spend of
  pre-fork coins could also be valid on the other chain. Do not re-raise.
- **ECX is the only chain.** No Bitcoin network, servers, names, units, links or price sources in the app.
- **QR only** with ECX Signer; no microSD work and no ECX Signer changes planned. (Sparrow's existing PSBT file
  save/load is simply left in.)
- Nothing pushed or published until asked. Local commits at milestones. macOS first.

## Layout
`~/Desktop/Swamp Wallet/swamp-wallet/` (Sparrow, branch `ecx` off the latest release tag) with `drongo` and `lark`
submodules; local `ecx` branch in drongo (and lark if needed); `upstream` remotes kept; plan in `SWAMP-WALLET-PLAN.md`.
Keep ECX code in few new files so upstream merges stay easy.

## Findings that shape the work
- `drongo/psbt/PSBT.java` **shuffles outputs**; a deposit needs its OP_RETURN directly after the treasury output.
- That constructor builds inputs only from wallet UTXOs; the treasury input must be added.
- `Wallet.finalise()` / `finaliseExternalInput()` skip a script without signatures; the treasury input needs an explicit
  empty finalization. Check `canSignAllInputs`, `isSigned`, signature progress and fee display too.
- `Wallet.createWalletTransaction()` takes payments to addresses; a treasury script has none.
- `HeaderChainState.java` hardcodes 2016-block retargets. ECX (`pow.cpp`, ecash-v1.2.0-core32.1): bits reset to
  `0x1901a6e1` at 973,728, then retargets with target = old x (6T + measured) / 7T, measured clamped to [T/4, 4T],
  window start max(interval start - 1, fork). Interval 288 (T = 172,800 s), confirmed in consensus/params.h.
  The existing header pins end below the fork, so they are part of ECX's history and stay valid.
- Hosted enforcer `https://seed.ecash.eu.com/enforcer` answered GetSidechains and GetCtip on 2026-12-03.
- The Mac has no Java; Sparrow needs Java 25.

## Steps (check in with the user after each)
### 1. Baseline (DONE 2026-12-03: base is 2.5.7; 1,174 upstream tests pass, app launches)
Create the folder, install Temurin 25, clone with submodules, run `./gradlew test`, launch the unmodified app.

### 2. ECX base layer (DONE 2026-12-03)
Result: all 23,086 real headers 963,648-986,733 validate; live app synced the same headers from fulcrum.ecash.ninja with
that as its only remote connection; `~/.sparrow` untouched, data folder `~/.swampwallet`. All tests pass except 4 disabled
(live lookups of payment names). Not yet looked at: the screens themselves.
Left for step 5: launcher/package names (Linux/Windows files, bundle ID, icons, SPARROW dialog image, welcome text), dead
code for PayNym/update check/payjoin (switched off or hidden, not deleted), default ECX node data folder in server settings,
hardware-wallet code in lark (linked docs URL). Header pins must not be extended past the fork without also storing the
previous interval's last header time (see HeaderChainState).
- `EcxParams.java`: fork height/bits, OP_DRIVECHAIN 0xb7, slot names. MAINNET becomes ECX; keep regtest for testing,
  remove the other networks from the UI.
- ECX rules in `HeaderChainState`, tested on real headers across the fork to the tip. A server on any other chain
  then fails header validation; no separate check.
- Servers `fulcrum.ecash.ninja:50002` and `fulcrum.ecash.com:50002`; explorer `explorer.ecash.ninja`; fee rates from
  the server. Remove other fee, price and broadcast sources, payjoin and Sparrow's update check.
- Locktime/sequence behaviour left as Sparrow has it.
- Own data folder (`~/.swampwallet`), bundle ID, `ecx:` URI scheme; ECX units and wording throughout the UI.

### 3. Drivechain deposits
- `EnforcerClient`: GetSidechains, GetCtip; configurable URL. Cross-check the treasury's parent transaction from the
  Electrum server (txid, script `b7 01 <slot> 51`, value, unspent).
- `DepositAddress`: `s<slot>_<address>_<checksum>`, checksum = first 3 bytes of sha256("s<slot>_<address>_"), hex.
- Builder reusing coin selection and fees: wallet inputs, treasury input last, new treasury = old + deposit,
  OP_RETURN next, change. Cover the first-ever deposit (no CTIP) and correct vsize.
- PSBT: output pair kept adjacent; treasury input with witness_utxo; empty finalization; correct fee.
- "Deposit to sidechain" UI: active slots, address, amount, review. Block inactive slots and Tally (131: eCash docs say
  no software, do not deposit). Re-check the CTIP before signing and broadcast; offer rebuild if stale.
- v1: no RBF/CPFP on deposits; withdrawals out of scope (they start in the sidechain's wallet).

**Step 3 done (2026-12-03).** Core in drongo `drivechain/`; app side in `sparrow/drivechain/` (EnforcerClient,
DepositService, `wallet/DepositController`, DepositLabels), the "Deposit to Sidechain" side tab. Enforcer URL: `enforcerUrl` in the config
file (no settings screen). A stale treasury stops the broadcast and asks for the deposit to be created again.
Read-only mainnet check: all 8 usable slots' treasuries agreed between enforcer and server; an unsigned Thunder deposit
was built on the live treasury with a made-up coin. Left for step 4 (regtest): clicking through the tab with a funded
wallet, signing in the app, the broadcast re-check, acceptance by node and enforcer.

**Withdrawal Bundles side tab (2026-12-03, user request).** Read-only, from the enforcer: GetWithdrawalBundleProposals
(pending, votes), GetTwoWayPegData (finished, ~7 s per sidechain so loaded only on request), GetChainInfo (thresholds).
Both use `sidechainId`, unlike GetCtip's `sidechainNumber`. No bundle had been paid or failed yet, so that display is
tested only with made-up data.

**Withdrawal addresses (2026-12-03, user request).** An address given to a sidechain is marked by the label prefix
`Drivechain.WITHDRAWAL_LABEL` ("Sidechain withdrawal"): stored, exported and passed to the payment like any label, with
no database change. `Wallet.getFreshNode` skips it, Receive warns, and "watch last" still watches it.

### 4. ECX Signer interoperability (QR)
Animated QR out and back. Run wallet PSBTs through the ECX Signer app's parser and signer on the Mac
(`~/Desktop/ECX Signer/.venv`): slot name, address, amount, fee, change; signed PSBT merges and finalizes. PSBT v2 both
ways. Also xpub import by QR from ECX Signer, and ordinary sends. Camera-to-screen test waits for the board.

### 5. Branding and packaging
Remove Sparrow name and artwork; original swamp/alligator logo (concepts for the user to choose); README credits
Sparrow; Apache licence/notices kept. macOS app package (unsigned without an Apple Developer ID).

## Verification
- Unit tests: header rules, deposit address, output adjacency over many shuffles, fee maths, finalization, stale CTIP.
- Search UI strings and network code for leftover Bitcoin names and endpoints.
- ECX regtest: normal send, then a deposit signed by ECX Signer's code, accepted by the node **and** a local
  `bip300301_enforcer` with an activated slot (the plain node doesn't enforce BIP300).
- Mainnet read-only: sync a watch-only wallet, list treasuries, build a deposit PSBT, no broadcast.
- Real-coin test only with separate explicit approval.

## Effort
Rough: steps 1-2 about 1-2 sessions, steps 3-4 about 2-4, step 5 and hardening more. Least certain: the JavaFX UI and
header validation.
