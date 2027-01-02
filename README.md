# Szerencsekerék

Pörgess, mondj egy betűt, fejtsd meg a feladványt! Szókitalálós játék Androidra és Windowsra, a kilencvenes évek tévés vetélkedőinek hangulatában, 2–3 játékosnak.

[<img src="kepek/kicsi/jatek.png" width="180" alt="Játék közben: tábla, kerék és betűk">](kepek/jatek.png)
[<img src="kepek/kicsi/megfejtes.png" width="180" alt="Megfejtés beírása a táblára">](kepek/megfejtes.png)
[<img src="kepek/kicsi/nyeremenyek.png" width="180" alt="A választható főnyeremények">](kepek/nyeremenyek.png)
[<img src="kepek/kicsi/dijatado.png" width="180" alt="Díjátadó konfettivel">](kepek/dijatado.png)

[<img src="kepek/kicsi/windows.png" width="480" alt="A windowsos változat játék közben">](kepek/windows.png)

## Mit tud?

- Játszhattok **egy telefont körbeadva**, vagy **mindenki a sajátján**: a házigazda QR-kódot mutat, a többiek beolvassák.
- Több mint 1100 magyar feladvány, a közmondásoktól a retró csokikig.
- A megfejtést beírhatod a táblára, vagy be is diktálhatod.
- Hangja van a Csődnek, a Kimaradsznak, a hiányzó betűnek és a győzelemnek.
- Ha megszakad a kapcsolat, a játék megvár, és ott folytatjátok, ahol abbamaradt.
- A győztes nyereményt választ. Igen, van Helia-D ajándékcsomag is.

## Hogyan kell játszani?

1. Pörgesd meg a kereket, és mondj egy mássalhangzót. Annyiszor kapod meg a pörgetett összeget, ahányszor a betű szerepel a táblán.
2. Magánhangzót 250 forintért vehetsz.
3. Ha tudod a megfejtést, ne várj: csak az viszi haza a kör pénzét, aki megfejti.
4. A Csőd elviszi a körben gyűjtött pénzedet, a Kimaradsz pedig a körödet.

Három kör után a leggazdagabb játékos nyer.

## Telepítés

Mindkét változat a [kiadások](https://github.com/leukoplast1980/szerencsekerek/releases) között van.

**Android:** töltsd le és telepítsd a `szerencsekerek.apk` fájlt. Android 8 vagy újabb kell hozzá, 64 bites ARM processzorral, vagyis szinte bármelyik mai telefon megfelel.

A diktáláshoz legyen a telefonon magyarul értő beszédfelismerő.

**Windows:** csomagold ki a `szerencsekerek-windows.zip` fájlt, és indítsd el benne a `Szerencsekerek.exe`-t. Telepíteni nem kell. A Windows az első indításkor ismeretlen kiadóra figyelmeztethet. Itt egy gépen játszhattok, egérrel és billentyűzettel; telefonokkal közös játék és diktálás egyelőre nincs benne.

## Saját feladványok

Írd be őket a [`MorePuzzles.kt`](kozos/src/com/extrowerk/szerencsekerek/MorePuzzles.kt) fájlba, soronként egyet. Fordítás:

```
./gradlew :app:assembleRelease   # Android
./gradlew :windows:csomag        # Windows, windowsos gépen
```

---

Nosztalgiából készült, nem hivatalos játék: a tévéműsorhoz és a nyeremények között szereplő márkákhoz nincs köze.
