# Campus Connect

![Ready, signing in and connected screens](docs/preview.png)

One-tap login for the college JioNet Wi-Fi. Android 6.0 and above. Plain Java, no libraries.

## Install
1. On your Android phone, download `CampusConnect-1.5.apk` from the [Releases page](https://github.com/pavanteja2024/campus-connect/releases/latest).
2. Open it, and allow the install if your phone asks.
3. Type your JioID and password once, then tap Continue.
4. From then on, just open the app and it signs you in.

## How it works
1. Asks you to turn on Wi-Fi if it is off, joins the college network (Android 10+), and checks whether the internet already works.
2. If not, opens the Wi-Fi login page in a hidden WebView, sent through Wi-Fi even when mobile data is on.
3. `assets/portal.js` picks the JioID tab, fills the login, ticks the terms, and presses Login and Continue.
4. Checks the internet again and shows the data left.

## Safety
- The login is encrypted with Android Keystore and stays on the phone. There is no server.
- The password is filled only on an `https` page under `jio.in` or `jio.com`.
- The password is submitted at most twice per tap, and never again after Jio rejects it.

## Build
Run `./build.sh` (Ubuntu/Debian; the packages it needs are listed inside).
Keep `release.keystore` and `keystore.pass` private. Every update must be signed with them.

## Test
`python3 test/test.py` runs the login script against a mock portal (needs Playwright).

Fonts: Bodoni Moda and Jost, under the SIL Open Font License (see `assets/fonts`).

## Made by
- Pavan Teja ([@pavanteja2024](https://github.com/pavanteja2024))
- HemaSri ([@Hemasri-1239321](https://github.com/Hemasri-1239321))

Student project. Not affiliated with Jio.
