# ImageToolbox slider adaptation

The former shared `MonicaSlider` and `SliderWheelShape` ported Monica for Android's filled slider and rolling thumb to KMP. As of 2026-12-03 they have been replaced by the upstream Material3 slider. The former notice/license are retained for provenance and older-source distribution. Original ImageToolbox revision: `ab763ce76effd13ae3b8c7cfea37835eb9e0f8b9` ([repository](https://github.com/T8RIN/ImageToolbox)).

Historical versions retained the original Apache-2.0 copyright headers and adapted Android path conversion to common Compose `Matrix`. The current slider no longer contains that drawing implementation; Material3 supplies its visuals and input behavior.

The [notice](../../composeApp/src/commonMain/composeResources/files/licenses/ImageToolbox-NOTICE.txt) and [complete license](../../composeApp/src/commonMain/composeResources/files/licenses/ImageToolbox-Apache-2.0.txt) are bundled as Compose resources in both desktop and Android distributions.
