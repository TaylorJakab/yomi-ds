# Changelog

## 3.1 - 2026-12-31

- Live translation is much faster: it watches the strip where text appears, notices as soon as dialogue stops typing, and keeps one connection open.
- Live translation uses more of the processor while it is open. Nothing changes when it is off.

## 3.0.1 - 2026-12-31

- Furigana drawn by the game itself is no longer read as separate text.
- Spaces in pixel-font dialogue are kept, so kana-only games split into words and translate better.
- Fixed common misreads such as ポ for ボ, and small っ for つ.
- Live translation keeps left-aligned dialogue in place.

## 3.0 - 2026-12-31

- Renamed from Yomi to Yomi-DS.
- Added optional live translation: a moving mirror of the other screen in English.
- Scans wait for the picture to settle and retry before reporting that there is no text.

## 2.1 - 2026-12-31

- Added furigana above kanji.
- Better word splitting, using a built-in dictionary.

## 2.0 - 2026-12-31

- Much lower memory use: native interface, and text reading in a process that exits after each scan.
- Highlighted text, zoom to the selected line, and large word buttons.
- English overlay on the scanned picture.

## 1.1 - 2026-12-30

- Tap a word or drag a phrase to translate only that.

## 1.0 - 2026-12-30

- First version.
