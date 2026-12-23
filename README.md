# QuivrMorphe

Morphe patches for the **Quivr** Android app (`be.kulapp.mobile`).

## About

Adds an Android homescreen widget for viewing daily student restaurant menus directly from your homescreen, complete with a restaurant picker configuration screen, day switcher, opening hours, dietary indicators (vegetarian/vegan), prices, and automatic background updates.

### How to use these patches

Click the button below, or manually add this repository URL to Morphe Manager: `https://github.com/ThatIcyPolarBear/QuivrMorphe`

<a href="https://morphe.software/add-source?github=ThatIcyPolarBear/QuivrMorphe">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Patches list

<!-- PATCHES_START -->
> **[v1.0.1-dev.1](https://github.com/ThatIcyPolarBear/QuivrMorphe/releases/tag/v1.0.1-dev.1)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`dev`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**1 patch** across **1 app**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Quivr**](PATCHES.md#quivr-bekulappmobile) | 1 | `9.2.3`, `9.2.1` | [`be.kulapp.mobile`](https://play.google.com/store/apps/details?id=be.kulapp.mobile) |
<!-- PATCHES_END -->

### Building locally

- Run `./gradlew buildAndroid`
- The built `.mpp` patch bundle is output to `patches/build/libs/patches-*.mpp`
- Patch the Quivr `.xapk` using [Morphe Manager](https://morphe.software) or [Morphe Desktop / CLI](https://github.com/MorpheApp/morphe-cli).

### Using the Student Menu Widget

1. Install the patched Quivr app and open it once while signed in so your Quivr session headers sync to the widget.
2. Long-press your Android homescreen → **Widgets** → **Quivr** → **Student Menu**.
3. Pick your student restaurant in the configuration screen (with optional toggles for showing fixed dishes and prioritizing vegetarian dishes) and tap **Save**.
4. Use `<` / `>` on the widget to browse upcoming days, tap the date to jump back to Today, tap the refresh icon to fetch the latest menu, or tap the settings gear to switch restaurants.

## License

QuivrMorphe Patches are licensed under the [GNU General Public License v3.0](LICENSE).
