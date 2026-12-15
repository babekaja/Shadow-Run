# Shadow Run

Build Jam 2026 · Track mobile

Shadow Run est un jeu de course sans fin en 3D développé avec Kotlin Multiplatform pour Android, iOS et le Web. Changez de voie, sautez et glissez pour éviter les obstacles. Collectez des pièces pour améliorer votre aimant et votre bouclier.

## Jouer

Sur écran tactile, balayez horizontalement pour changer de voie. Balayez vers le haut pour sauter et vers le bas pour glisser. Les mêmes commandes sont disponibles avec les boutons à l’écran.

## Compiler

- **Android** — ouvrez le projet dans Android Studio avec le JDK 21 et le SDK Android 37.1, puis lancez `androidApp`. En ligne de commande, utilisez `./gradlew :androidApp:assembleDebug`.
- **iOS** — ouvrez `iosApp/iosApp.xcodeproj` dans Xcode, puis sélectionnez un iPhone.
- **Web** — lancez `./gradlew --no-configuration-cache :webApp:jsBrowserDevelopmentWebpack`. Le rendu 3D utilise WebGL 2.

## Crédits

Les ressources et leurs attributions sont décrites dans les [crédits du menu](androidApp/src/main/assets/shadow/MENU-CREDITS.txt), les [crédits des décors](androidApp/src/main/assets/shadow/TRACK-CREDITS.txt) et les [licences](androidApp/src/main/assets/shadow/licenses/). Les [crédits de Rosie](androidApp/src/main/assets/shadow/ROSIE-CREDITS.txt) et la [licence de Filament](shared/media/Filament-LICENSE.txt) sont également inclus.
