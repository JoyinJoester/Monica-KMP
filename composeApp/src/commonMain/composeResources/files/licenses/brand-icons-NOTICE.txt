# Bundled brand icons and Emoji data

The 1,078 PNG files in `composeApp/src/commonMain/composeResources/files/stratum_icons/icons` and `extraicons` are copied byte-for-byte from Monica Android's bundled Stratum Auth app v1.4.0 assets. Monica Android's README_ZH.md attributes those assets to the following source:

- Upstream: https://github.com/stratumauth/app
- Version: https://github.com/stratumauth/app/releases/tag/v1.4.0
- Original directories: https://github.com/stratumauth/app/tree/v1.4.0/icons and https://github.com/stratumauth/app/tree/v1.4.0/extraicons
- License: GPL-3.0; the full unmodified upstream v1.4.0 LICENSE is retained as `stratum-GPL-3.0.txt` beside this document and in bundled resources.
- Brand names and logos are trademarks of their respective owners. No endorsement is implied.

`manifest.tsv` records each copied PNG's relative filename, SHA-256 and byte size. Light/dark variants are retained. No images were downloaded from brand websites. The source `.gitkeep` is not an icon and is not bundled.

The Emoji properties and registered sequences were adapted from Monica Android's `EmojiUnicodeRanges.kt` and `EmojiUnicodeSequences.kt`, generated from Unicode 17.0.0. Their source URLs and Unicode copyright notices remain in the Kotlin files. The full Unicode-3.0 license is retained in `unicode-emoji-license.txt` beside this document and in bundled resources. The validator is a common Kotlin adaptation of Monica Android's validator; data and acceptance rules are preserved.

Monica Android code is GPL-3.0-or-later, Copyright (C) 2025 JoyinJoester, as stated in its LICENSE; Monica KMP retains that project license. These copies do not change the original Android repository.
