# QuivrMorphe

Morphe patches for the **Quivr** Android app (`be.kulapp.mobile`).

## About

Adds Morphe patches for the Quivr student app:

- **Student menu widget**: An Android homescreen widget for viewing daily student restaurant menus directly from your homescreen, complete with a restaurant picker configuration screen, day switcher, opening hours, dietary indicators (vegetarian/vegan), prices, and automatic background updates.
- **Favorite menu items**: Lets you favorite any menu item in both the Quivr app and the Student Menu widget, pins and highlights favorited dishes at the top of the menu, and pushes a toggleable daily notification when your favorite restaurant serves a favorited dish today.

### How to use these patches

Click the button below, or manually add this repository URL to Morphe Manager: `https://github.com/ThatIcyPolarBear/QuivrMorphe`

<a href="https://morphe.software/add-source?github=ThatIcyPolarBear/QuivrMorphe">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Patches list

<!-- PATCHES_START -->
> **[v1.1.0-dev.1](https://github.com/ThatIcyPolarBear/QuivrMorphe/releases/tag/v1.1.0-dev.1)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`dev`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**2 patches** across **1 app**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Quivr**](PATCHES.md#quivr-bekulappmobile) | 2 | `9.2.3`, `9.2.1` | [`be.kulapp.mobile`](https://play.google.com/store/apps/details?id=be.kulapp.mobile) |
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

### Using Favorite Menu Items

1. **In the Quivr app**: Open any restaurant menu, tap a dish to open its detail sheet, and tap the heart icon to favorite or unfavorite it. Favorited dishes automatically move to the top of the menu and are highlighted with a golden card accent.
2. **In the Student Menu widget**: Tap the star icon on any dish row to favorite or unfavorite it directly from your homescreen — favorites stay in sync between the app and widget and appear highlighted in a **★ Favorites** section at the top.
3. **Daily favorite-dish notifications**: Make sure you have set a favorite restaurant in Quivr (long-press a restaurant in Quivr's restaurant list). When that restaurant serves one of your favorited dishes today, Quivr pushes a notification.
4. **Toggling & managing alerts**: Toggle notifications on/off anytime from:
   - Quivr's **More → Settings → Notifications** screen (**Favorite dishes** switch),
   - The **Favorite dishes** launcher shortcut (long-press the Quivr app icon → **Favorite dishes**) where you can also customize the daily check time, test today's menu, or manage saved dishes,
   - The **Student Menu Widget** configuration screen, or
   - The **Turn off** action button directly on any favorite-dish notification.

## License

QuivrMorphe Patches are licensed under the [GNU General Public License v3.0](LICENSE).
