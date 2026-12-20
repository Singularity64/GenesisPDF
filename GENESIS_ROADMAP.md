# Genesis PDF a ekosystém – zadání 20. 12. 2026

Stav: návrh k implementaci, nikoli hotové funkce. Zachovat existující zdrojový kód.

## PDF editor
- Android telefon první, adaptivní tablet; desktop/iOS až podle poptávky. Offline-first, bez reklam v PDF.
- Úprava skutečného textu PDF (nejprve textové PDF, OCR později), přidávání textu, skutečné odstranění obsahu, nikoli bílé překrytí. Undo/redo, uložení a sdílení. Ošetřit fonty, rozložení a ověřit odstranění i extrakcí textu.
- Podpis: nástroj v horní liště, klepnutí u podpisové čáry, detekce plné/tečkované čáry, popisku a volného místa; případné prodloužení čáry pouze bez kolize. Náhradní posuvný obdélník s přichytáváním. Fialové tlačítko Podepsat s tužkou uvnitř výběru, druhý dotyk otevře kreslení nebo uložený podpis.
- Automatická velikost, ukotvení vlevo dole, růst nahoru a doprava; posuvníky velikosti a odstupu, barva, reset. Ořez prázdných okrajů, zachování poměru stran. Automatická i ruční rotace nezávisle na systémovém přepínači, během kreslení nerotovat; zachovat kresbu. Rotace PDF.
- Uložené podpisy volitelné, lokálně šifrované pomocí Android Keystore, volitelná biometrie, odstranění, vyloučit ze záloh. Grafický podpis není kvalifikovaný elektronický podpis.

## Členství napříč Genesis
- Prvních 1000 skutečných členů: Founder Gold, unikátní číslo #0001–#1000, doživotní prémiové funkce bez reklam; rozsah budoucích nákladných služeb vymezit před spuštěním. Zlatá virtuální karta, skutečné veřejné počítadlo, export obrázku není licence.
- Transparentně oznámit model předem. Základ zdarma, návrh Plus 29 Kč/měsíc za ekosystém. Alternativa dobrovolné odměňované reklamy po probuzení v Clock, nikoli v PDF ani během zvonění; maximálně jedna denně jako návrh, odměny jen v souladu s pravidly reklamní sítě, bez hotovosti. Ekonomiku ověřit.
- Google přihlášení preferované, e-mailová verifikace možná, bez povinného telefonu/SMS. Bez účtu základní funkce. Firebase Auth + Firestore v EU pro členství, serverové atomické přidělení čísla, ochrana proti automatizaci, limity, Play Integrity jako doplněk. Zvážit aktivaci po třech dnech používání (zatím návrh). Jedna licence na účet, návrh max. 3 aktivní zařízení, možnost odebrat staré. Nezaručuje jednoho člověka na účet.
- Server ověřuje oprávnění, nikoli obrázek karty. Podepsané lokální oprávnění pro offline režim; návrh kontroly po 7 dnech, základní funkce vždy dostupné. Zálohovat databázi členství. Firebase konfigurace a pravidla přístupu teprve vytvořit; žádné tajné klíče v repozitáři.

## Soukromí
- Minimalizace údajů: identifikátor účtu, číslo a typ členství, datum registrace, platnost, zařízení v nezbytném rozsahu. Bez jména, adresy, telefonu či data narození, pokud nejsou nezbytné. PDF a podpisy lokálně. Google Drive pouze volitelně pro osobní data, nikdy jako autorita licencí.
- Google Play Data Safety, veřejné zásady ochrany údajů a odkaz v aplikaci, odstranění účtu v aplikaci i na webu, souhlasy dle skutečného zpracování a reklamních SDK. Právní kontrola před vydáním.

## Společný synchronizační modul (primárně Calendar)
- Osobní Google Drive uživatele, omezený rozsah oprávnění appDataFolder; lokální databáze je funkční offline. Pro různé aplikace ověřit oddělení OAuth úložišť. Automatická synchronizace po propojení, Wi-Fi i mobilní data, volitelně pouze Wi-Fi.
- Změny uložit okamžitě lokálně a do trvalé fronty. Odeslat po 30 sekundách od poslední změny (debounce); více změn sloučit. Po obnovení internetu zkusit odeslat čekající změny, opakování s backoff. Kontrola vzdálených změn při otevření a výchozí perioda 30 minut přes WorkManager; Android může úlohu odložit.
- Každá položka má UUID a verzi; porovnávat kanonický obsah/hash s posledním úspěšně potvrzeným stavem, ignorovat technická časová razítka. Návrat na původní hodnotu před odesláním ruší lokální zápis; vytvoření a smazání dosud neodeslané položky rovněž. Nezrušit kontrolu vzdálených změn. Ošetřit souběžné editace, tombstones, konflikty, opakované požadavky a potvrzení zápisu; nepřepisovat celou databázi slepě.
- Režimy inteligentní (výchozí), vlastní interval 15/30/60/180/360/720/1440 min, pouze ručně; tlačítko synchronizovat nyní, stav a čas poslední úspěšné synchronizace. Změřit baterii na reálných zařízeních.
- Synchronizace není historická záloha: samostatně navrhnout obnovitelné verze. PDF dokumenty automaticky neodesílat, podpisy nikdy. Modul sdílet napříč aplikacemi podle jejich potřeb.

## Pořadí realizace
1. Funkční offline PDF editor a testy skutečné editace a podpisů.
2. Společný účet a bezpečné členství; právní dokumentace.
3. Synchronizační modul pro kalendář a další vhodná data, test konfliktů a baterie.
4. Monetizace až po ověření pravidel, ekonomiky a zájmu uživatelů.
