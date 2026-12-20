# Genesis PDF – 0.3.0 testovací verze

Offline Android editor, bez reklam a bez účtu. Otevření a export pomocí systémového výběru souboru.

- Klepnutí na stránku: vložení textu (Unicode font Android), úprava/smazání jednoduchých původních textových operátorů Tj, nikoliv bílé překrytí. Složité, opakované či nerozpoznané úseky jsou odmítnuty.
- Podpis: detekce blízké horizontální linky z vykreslené stránky (heuristika), přesouvatelná oblast, fialové tlačítko Podepsat, vlastní podpis nebo lokálně uložený podpis.
- Vektorový podpis do PDF, posuvník velikosti a mezery, pevná spodní hrana, barva; ruční/automatická orientace.
- Volitelné šifrované uložení podpisu v Android Keystore (bez zálohy), odstranění.
- Navigace, zoom, undo/redo (8 stavů), uložení jako kopie.

**Omezení:** Testovací verze. Úprava původního textu není univerzální, není bezpečnou redakcí dokumentů. Grafický podpis není kvalifikovaný elektronický podpis. Automatické prodloužení linky, robustní rozpoznávání formulářů, OCR, pokročilé zarovnání a kompletní sdílený backend Genesis jsou plánované, viz GENESIS_ROADMAP.md. Firebase, Drive, členství ani reklamy nejsou zatím zapojené. Testovat na reálných PDF a telefonu.

## Build
GitHub Actions > Build GenesisPDF APK, spouští se po push na main.
