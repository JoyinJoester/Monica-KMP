# KMP language parity

KMP now offers the same 19 languages as the Android reference, including Hong Kong/Taiwan Traditional Chinese and Portugal/Brazil Portuguese. Each locale covers all 5,253 resource keys. Language selection scrolls and accommodates enlarged text. Switching language refreshes resources and text direction without resetting quick setup progress.

Validation: the final desktop run passed all seven methods across `LocalizationCompletenessTest` and `LanguageSelectionInteractionTest`, including all 19 languages in actual quick setup, switching languages mid-step, and the language picker at 1.5× text size. Locale normalization and existing localization checks also passed in the preceding run. Source completeness, duplicate keys, and format argument checks passed. Earlier failing state-refresh runs are retained locally; the final implementation invalidates the static composition local without replacing the UI subtree.

The Android main repository was used only as a translation reference. KMP-specific hardcoded UI text extraction is a separate follow-up. Validation used synthetic vaults and did not reset the user's vault.
