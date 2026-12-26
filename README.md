# A17 Link

Two small apps that make a Nokia 6303i classic a companion for a Samsung Galaxy A17, over Bluetooth:

- Keys 1 to 9 talk to Claude, each with its own conversation. The A17 turns speech into words and asks Claude
  with a key that its owner types in. The key and the conversations stay on the A17.
- Messages from the A17, with typed and saved replies. WhatsApp calls ring on the Nokia.
- Find my A17, and photos from the Nokia's camera sent to the A17.

- `nokia/` is the Nokia app (Java ME). `android/` is the A17 app. `Wire.java` is the same file in both.
- `download/` holds the newest built apps. The A17 app looks at `download/update.json` for updates.

## Building

1. `./setup.sh` once.
2. `UPDATES=https://raw.githubusercontent.com/Monkeyman-1/nokia-link/main/download/ KEYS=<folder> ./build.sh`

`KEYS` is a folder with `key.jks` and `password.txt`. It is kept outside this repository and must never be
added to it. The A17 only accepts updates signed with the same key.

Most updates run after a restart, without Android's install screen: `Shell` starts a downloaded version from the app's private folder once `Update` has checked its signature. Raise `SHELL_CODE` in `build.sh` when `Shell`, the manifest or `res` changes, and the A17 asks for a normal install.

To release, raise `V` and `CODE` in `build.sh` (and `NOKIA` if the Nokia app changed), build, run the tests, then copy `A17LinkTest.apk`,
`A17LinkTest.jar` and `update.json` from `out/` to `download/`.

## Tests

- `test/check.sh` checks the gym timer's counting, and that copying into the Nokia's calendar never touches its owner's own entries
- `test/run-link.sh`, and the same with `calls`, `messages`, `camera`, `news`, `plan`, `gym`, `exit`, `silent` or `reverse`, runs the real Nokia app in an emulator
  against the A17's link code, over emulated Bluetooth. Run them one at a time.
- `test/droid/run.sh` runs the A17 app in a simulated Android 16. Its `lib/` comes from
  `mvn dependency:copy-dependencies -DoutputDirectory=lib` in that folder. `stubs/` stands in for two
  small AndroidX test parts.

Weather data by [Open-Meteo.com](https://open-meteo.com/) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)).
