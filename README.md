# Knihomolík – nativní Android prototyp

Toto je první nativní Android Studio projekt, který nahrazuje problematické HTML předčítání v prohlížeči.

## Co prototyp obsahuje
- Předčítání přes systémový Android TextToSpeech v samostatné foreground službě.
- Průběžné ukládání pozice podle callbacku `onRangeStart`.
- Pauza a pokračování od uloženého místa; tlačítko Zastavit vrací pozici na začátek.
- Ovládání Pauza / Pokračovat / Zastavit také v oznámení Androidu.
- Částečný WakeLock, aby systém při zhasnutém displeji neuspal CPU během čtení.
- Import PDF: textová vrstva se vytáhne přes PDFBox; stránky bez textové vrstvy se převedou na obrázek a načtou přes ML Kit OCR.
- Import fotografie přes ML Kit OCR.
- Text a pozice se ukládají do soukromých dat aplikace.

## Jak projekt otevřít a vytvořit APK
1. Na počítači nainstaluj Android Studio (verze podporující Android Gradle Plugin 8.7.3).
2. Rozbal ZIP a v Android Studiu zvol **Open** → složka `KnihomolikAndroid`.
3. Počkej na Gradle Sync a povol stažení knihoven z Google Maven a Maven Central.
4. Připoj telefon s povoleným USB debuggingem, nebo vytvoř APK přes **Build → Build APK(s)**.
5. Při prvním spuštění povol oznámení. V telefonu musí být nainstalovaný český hlas v nastavení Převod textu na řeč.

## Důležité pro telefony s agresivním šetřením baterie
Pokud výrobce telefonu omezuje aplikace na pozadí, nastav pro Knihomolíka baterii na **Bez omezení** a povol běh na pozadí / automatické spouštění, pokud taková volba v telefonu existuje. Předčítání používá foreground service a částečný WakeLock, ale některé nadstavby Androidu mohou služby přesto ukončovat.

## Stav prototypu
Toto je zdrojový projekt pro první instalovatelnou verzi, nikoli hotové podepsané APK. V tomto prostředí není nainstalované Android SDK ani Gradle, takže APK zde nelze zkompilovat a ověřit na telefonu. Před ostrým používáním je potřeba projekt sestavit v Android Studiu a otestovat na konkrétním telefonu.
