# Yomi-DS

Translate Japanese games on one screen while you play them on the other. Made for the AYN Thor.

![Two games on the top screen, with Yomi-DS translating them on the bottom screen](docs/banner.jpg)

Yomi-DS runs on one screen of a dual-screen Android handheld and reads the other. It works out which screen it is on by itself. Tap to scan, then tap any word to see what it means and how it is read.

## Features

- **Scan:** highlights every piece of Japanese on the other screen. Tap a word or drag across a phrase to translate it.
- **English overlay:** places the translation over the original text.
- **Furigana:** small hiragana above kanji, from a built-in dictionary.
- **Live translation (optional):** a moving mirror of the other screen with its Japanese in English.
- **Floating dot (optional):** a small button over any app that opens the translator.
- **Light on memory:** text reading runs in its own process and exits after each scan, leaving RAM for the game.
- Horizontal and vertical text, pixel fonts, and no account or ads.

## Screenshots

| Tap a word | Live translation |
|---|---|
| ![A word picked from Zelda dialogue, with furigana](docs/words.jpg) | ![An item description translated live](docs/live.jpg) |
| **Pixel fonts** | **Menus** |
| ![Pokémon dialogue translated live](docs/pokemon.jpg) | ![Every label on a Pikmin 4 results screen highlighted](docs/scan.jpg) |

<sub>Made by running Yomi-DS's own text reader and interface on real game screenshots, with the game on the top screen and Yomi-DS below. The English is from the offline model. Game images belong to Nintendo and The Pokémon Company and are shown only to demonstrate the app.</sub>

## Install

1. Download the APK from the [latest release](../../releases/latest).
2. Open it on your device and allow installs from that app if Android asks.
3. Open Yomi-DS on the screen you are not playing on.
4. Tap anywhere, then choose **Start now** when Android asks about screen capture. It asks once each time the app is launched.

**Requirements:** Android 11 or later on a 64-bit ARM device. Built for the AYN Thor on Android 13. Other dual-screen devices may work but are untested.

### Optional: floating dot, or reading the bottom screen from the top

Both need Yomi-DS turned on under Android's Accessibility settings. **Settings > Floating dot > Set up** walks you through it. If the switch is greyed out, open App info, tap the three dots, choose **Allow restricted settings**, and try again.

## Settings

| Setting | Default | What it does |
|---|---|---|
| Live translation | Off | Mirrors the other screen in English as you play |
| Online translation | On | Uses Google Translate. Off uses the built-in offline model |
| Furigana | On | Shows readings above kanji |
| Word size | Medium | Size of the word buttons |
| Floating dot | Hidden | Shows the dot over other apps |

## Memory

| Mode | Extra memory for reading text |
|---|---|
| Between scans | None |
| During a scan | About 93 MB, briefly |
| Live translation | About 165 MB while it is open |
| Offline translation | About 650 MB while it is translating |

These were measured or estimated on a computer, so expect different numbers on a handheld. If a game already fills your RAM, keep Online translation on and Live translation off.

## Privacy

- Pictures of your screen never leave the device. Text reading and furigana are fully offline.
- With **Online translation** on, the Japanese text that was read is sent to Google. In live mode this happens continuously.
- With it off, nothing is sent anywhere.
- The Accessibility service only takes a picture of the other screen and draws the floating dot. It does not read what you type or tap.

## Known limits

- Online translation uses Google Translate's public web endpoint, which is unofficial and could change or stop working. The offline model takes over if there is enough free memory.
- Single words are translated without the rest of the sentence, so select more text when a result looks off.
- Furigana can be wrong for invented names and kanji with several readings.
- Apps that block screen capture show up black and can't be read.

## Build

You need JDK 17 and the Android SDK.

```
git clone <this repo>
cd yomi-ds
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. For a signed release, copy `keystore.properties.example` to `keystore.properties`, fill it in, and run `./gradlew assembleRelease`.

To rebuild the dictionary, install NumPy, clone [mecab](https://github.com/taku910/mecab), and run:

```
python3 tools/dict.py path/to/mecab/mecab-ipadic app/src/main/assets/ja/words.dict
```

### How it fits together

| File | Job |
|---|---|
| `Face.java` | The whole interface: layout, drawing and touch |
| `Ui.java` | Connects the interface to capture, reading and translation |
| `Projector.java`, `Reader.java` | Screen capture |
| `ReadService.java` | Text reading, in its own short-lived process |
| `Ocr.java`, `Blocks.java` | Text detection, recognition and grouping |
| `Dict.java`, `Words.java` | Word splitting, furigana and game vocabulary |
| `Live.java`, `Look.java` | Live translation, created only while it is open |
| `Online.java`, `LocalService.java` | Online and offline translation |

## Contributing

Bug reports and pull requests are welcome. For a misread or a wrong reading, a screenshot of the game helps most. See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE) for the source code. Bundled models, dictionary and font have their own licenses, listed in [THIRD_PARTY.md](THIRD_PARTY.md).

Not affiliated with AYN, Google, Nintendo or The Pokémon Company.
