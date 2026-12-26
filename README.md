# A17 Link

Two small apps that link a Nokia 6303i classic to a Samsung Galaxy A17 over Bluetooth. This is the
connection test: messages, a pretend call, WhatsApp call keys, speech to text and "find my phone".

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

- `test/run-link.sh`, and the same with `silent` or `reverse`, runs the real Nokia app in an emulator
  against the A17's link code, over emulated Bluetooth. Run them one at a time.
- `test/droid/run.sh` runs the A17 app in a simulated Android 16. Its `lib/` comes from
  `mvn dependency:copy-dependencies -DoutputDirectory=lib` in that folder. `stubs/` stands in for two
  small AndroidX test parts.
