# Swamp Wallet logo

A bird's nest of twigs holding eCash coins, in eCash gold (#E8A84A) on the app's dark green.
`swamp-wallet-1024.png` is drawn by `nest.py` (Python, Pillow); nothing in it comes from another image.

`python3 nest.py --install` redraws it and writes every app icon made from it: the window, Welcome and
default wallet icons in `src/main/resources/image/`, the single-colour menu-bar icons, and the macOS
`.icns` (needs `iconutil`, so run it on a Mac), Windows `.ico` and Linux icon in `src/main/deploy/package/`.
"Sparrow" file names are kept so upstream merges stay easy.

The earlier painted alligator logo and its script are in git history (commit 92812897).
