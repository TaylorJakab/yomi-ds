# Contributing

## Reporting a problem

Open an issue and include your device, Android version, Yomi-DS version and the game or emulator. A screenshot of the text helps a lot.

## Common small fixes

- **Wrong furigana or a missing game word:** add it to the word list in `tools/dict.py` and rebuild `words.dict` (see the README).
- **Wrong menu translation:** edit `LABELS` in `Words.java`.

## Pull requests

- Keep each pull request to one change, and say how you tested it and on what device.
- Watch memory use. Yomi-DS runs beside games that fill the RAM, so nothing heavy should stay loaded between scans, and live translation must cost nothing while it is off.
- Never commit signing keys.
