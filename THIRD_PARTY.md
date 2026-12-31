# Third-party components

The MIT license in `LICENSE` covers the Yomi-DS source code. These bundled parts keep their own licenses. Full texts are in [`licenses/`](licenses).

| Component | Where | License |
|---|---|---|
| PP-OCRv6 text models by PaddlePaddle, packaged by [RapidOCR](https://github.com/RapidAI/RapidOCR) | `assets/ocr/` | Apache 2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) by Microsoft | Gradle dependency | MIT |
| [Firefox Translations](https://github.com/mozilla/translations) Japanese to English model by Mozilla | `assets/mt/model.bin`, `lex.bin`, `vocab.spm` | MPL 2.0 |
| [Bergamot Translator](https://github.com/browsermt/bergamot-translator) | `assets/mt/engine.js`, `engine.wasm` | MPL 2.0 |
| [IPADIC](https://github.com/taku910/mecab) Japanese dictionary by NAIST | `assets/ja/words.dict` | IPADIC license |
| [Geist](https://github.com/vercel/geist-font) typeface by Vercel | `assets/g4.ttf`, `g5.ttf` | SIL OFL 1.1 |

Changes made to them:

- `rec.onnx` returns the best character and its score instead of the full probability table.
- `engine.js` grows its memory in smaller steps.
- `words.dict` is IPADIC repacked by `tools/dict.py`, with a few dozen game words and number readings added.
- The Geist files are the Latin set converted from WOFF2 to TTF.
