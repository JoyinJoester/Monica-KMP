# Authenticator options and desktop tiles

The original Monica Android editor (`AddEditTotpScreen`, `OtpParametersDraft`)
starts with TOTP, 30 seconds, six digits and SHA1. Its save validation accepts
4–10 numeric digits and positive periods. In KMP, the editor, generator and
stored model now agree on these limits. An ordinary six-digit card displays
two groups of three; the ten-digit fixture is a separate layout check.

| Type | Parameters and compatibility |
| --- | --- |
| TOTP | Positive period in seconds, 4–10 digits, SHA1/SHA256/SHA512. |
| HOTP | Nonnegative counter instead of a period. Same digits and algorithms. |
| Steam Guard | Five characters, 30 seconds. |
| Yandex | Explicit Monica Android compatibility: Android's `generateYandexCode` delegates to ordinary TOTP. Not the proprietary Yandex Key algorithm. Unmarked old records or PIN-bearing keys do not silently produce TOTP codes. |
| Mobile-OTP | Four-digit PIN and ten-second steps. New records use the original Monica Android six-decimal-digit mode; existing KMP records keep the standard six hexadecimal characters. The editor exposes the choice. |

The desktop grid uses the original Android tile's 8 dp corners, 12 dp padding,
and 142 dp baseline height. Columns adapt to pane width and font scale;
the normal six-digit code keeps its spacing and larger type. The synthetic
1060-wide fixture displays five columns at normal size and three at 150%.

Windows: 39 tests passed across OTP vectors, draft validation, actual editor
save/cold reopen, gestures and tile layout. Tests exercise both Mobile-OTP
algorithms, untouched old Yandex records, and a ten-digit Android-compatible
record selected and saved from the real editor (SHA1 at Unix second 59).
Visual review used synthetic fixtures; no personal screenshots or secrets are
included. These checks cover local vaults, not live authentication services.
