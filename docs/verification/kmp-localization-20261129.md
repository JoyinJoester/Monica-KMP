# KMP localization repair

## Stage A: existing languages

Quick setup's Chinese preset, progress, protection and import copy was stored as English in the Chinese resource files. The existing Japanese, Russian and Vietnamese sets also lacked 576 base resource keys each. The repair fills all existing locales to 5,238 keys, reuses Android translations only when the English meaning and argument signature match, and supplements KMP-specific text. Android-main was read only.

The patch also normalizes a legacy unindexed note deletion argument, restores protocol/vendor names such as Markdown, WebAuthn and ChaCha20 after translation review, and removes accidentally Chinese text from the default English resources. Language names and product/format names intentionally retain their native spelling.

Validation: `python tools/verify_localizations.py` reports no missing keys, duplicate keys, invalid placeholder signatures or translation markers. The final desktop run passed five tests with no failures, errors or skips in a 372.4-second build. Tests load every compiled resource in all five existing languages, format indexed arguments, check immediate English-to-Chinese composition, localized setup steps and unchanged technical names. An earlier four-test run also passed; its source audit exposed the unindexed note argument, and wording review then corrected technical-name translations before the final run.

New translations are machine-assisted and checked for resource integrity and selected wording; this is not native-speaker certification of every sentence. No user vault data or credentials were used for translation or included in fixtures. Language expansion and the remaining hardcoded customization-page text are handled in the next stage.
