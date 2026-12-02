# ImageToolbox slider adaptation

The shared `MonicaSlider` and `SliderWheelShape` port Monica for Android's filled slider and rolling thumb to KMP. Original ImageToolbox revision: `ab763ce76effd13ae3b8c7cfea37835eb9e0f8b9` ([repository](https://github.com/T8RIN/ImageToolbox)).

The original Apache-2.0 copyright headers remain in both sources. Changes replace Android path conversion with common Compose `Matrix`, retain Material3 input/semantics and callback ownership, and use app/framework animation preferences. Android-specific haptics are not included in this desktop adaptation.

The [notice](../../composeApp/src/commonMain/composeResources/files/licenses/ImageToolbox-NOTICE.txt) and [complete license](../../composeApp/src/commonMain/composeResources/files/licenses/ImageToolbox-Apache-2.0.txt) are bundled as Compose resources in both desktop and Android distributions.
