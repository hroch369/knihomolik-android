# Sestavení APK bez počítače (GitHub Actions)

1. Vytvoř si účet na GitHubu, pokud ho ještě nemáš.
2. V prohlížeči otevři GitHub a vytvoř nový repozitář (např. `knihomolik-android`). Doporučuji Private.
3. Nahraj obsah této složky do repozitáře tak, aby `settings.gradle.kts`, `build.gradle.kts`, složka `app` a `.github` byly přímo v kořeni repozitáře.
4. Otevři záložku **Actions**, povol GitHub Actions, pokud se zeptá, a spusť workflow **Build Knihomolik APK** tlačítkem **Run workflow**.
5. Po dokončení otevři běh workflow a v části **Artifacts** stáhni `Knihomolik-debug-apk`. ZIP rozbal a soubor `app-debug.apk` nainstaluj do telefonu.

Poznámka: Toto je testovací debug APK, nikoli vydání v obchodě. Při instalaci Android může požádat o povolení instalace z daného prohlížeče/správce souborů.
