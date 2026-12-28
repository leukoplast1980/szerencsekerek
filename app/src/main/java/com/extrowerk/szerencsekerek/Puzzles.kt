package com.extrowerk.szerencsekerek

class Puzzle(val category: String, val text: String)

const val BOARD_COLS = 13
const val BOARD_ROWS = 4

/** Csak szóköznél és kötőjel után tör; a táblára legfeljebb 4 sor, soronként 13 betű fér. */
fun wrap(text: String): List<String> = wrapAt(text).map { it.second }

/** A sorok a kezdőhelyükkel az eredeti szövegben. */
fun wrapAt(text: String): List<Pair<Int, String>> {
    val lines = mutableListOf("")
    for (w in text.split(Regex("(?<=[ -])"))) {
        if ((lines.last() + w).trimEnd().length <= BOARD_COLS) lines[lines.size - 1] += w
        else lines += w
    }
    var start = 0
    return lines.map { line -> (start to line.trimEnd()).also { start += line.length } }
}

private fun list(category: String, items: String) =
    items.trim().lines().map { Puzzle(category, it.trim()) }

val PUZZLES: List<Puzzle> = list("Közmondás", """
    Ki korán kel, aranyat lel
    Addig jár a korsó a kútra, míg el nem törik
    Nem esik messze az alma a fájától
    Sok lúd disznót győz
    Lassan járj, tovább érsz
    Aki mer, az nyer
    Jó munkához idő kell
    Ajándék lónak ne nézd a fogát
    Minden jó, ha vége jó
    Kutyából nem lesz szalonna
    Mindenütt jó, de legjobb otthon
    Éhes disznó makkal álmodik
    Vak tyúk is talál szemet
    Több szem többet lát
    Rossz pénz nem vész el
    Nem minden arany, ami fénylik
    Sok bába közt elvész a gyerek
    Nyugtával dicsérd a napot
    Addig üsd a vasat, amíg meleg
    Ki mint vet, úgy arat
    Kicsi a bors, de erős
    A kutya ugat, a karaván halad
    Lassú víz partot mos
    Evés közben jön meg az étvágy
    Bagoly mondja verébnek, hogy nagyfejű
""") + list("Szólás", """
    Bakot lő
    Kivágja a rezet
    Itatja az egereket
    Töri a fejét
    Egy húron pendülnek
    Fején találta a szöget
    Lógatja az orrát
    Eltörött a mécses
    Borsot tör az orra alá
    Kígyót-békát kiált rá
    Két legyet üt egy csapásra
    Kiteszi a szűrét
""") + list("Földrajz", """
    Hortobágyi Nemzeti Park
    Tihanyi-félsziget
    Kékestető
    Szentendrei-sziget
    Baradla-barlang
    Dunakanyar
    Velencei-tó
    Nyíregyháza
    Szombathely
    Badacsony
    Csendes-óceán
    Szahara
    Egyesült Királyság
    Dél-Amerika
    Skandináv-félsziget
    Fokváros
    Balatonfüred
    Kecskemét
""") + list("Magyar nevezetesség", """
    Budavári Sikló
    Halászbástya
    Széchenyi lánchíd
    Pannonhalmi apátság
    Egri vár
    Hősök tere
    Gellért-hegy
    Kilenclyukú híd
    Esztergomi bazilika
    Margitsziget
    Visegrádi fellegvár
    Mátyás-templom
""") + list("Film", """
    Indul a bakterház
    A tanú
    Macskafogó
    Mephisto
    Egri csillagok
    A Pál utcai fiúk
    Csinibaba
    Moszkva tér
    Üvegtigris
    Régi idők focija
    Szinbád
    Hyppolit, a lakáj
    Elfújta a szél
    Vissza a jövőbe
    Reszkessetek, betörők
    A nagy füzet
""") + list("Irodalom", """
    Az ember tragédiája
    János vitéz
    Bánk bán
    A kőszívű ember fiai
    Az arany ember
    Légy jó mindhalálig
    Tüskevár
    Abigél
    Rómeó és Júlia
    Háború és béke
    A kis herceg
    Utas és holdvilág
    Szent Péter esernyője
    Lúdas Matyi
""") + list("Étel-ital", """
    Szegedi halászlé
    Dobostorta
    Paprikás csirke
    Töltött káposzta
    Somlói galuska
    Túrós csusza
    Lángos tejföllel
    Gundel-palacsinta
    Rakott krumpli
    Hideg meggyleves
    Mákos guba
    Tokaji aszú
    Bécsi szelet
    Kakaós csiga
    Bableves füstölt csülökkel
    Gesztenyepüré tejszínhabbal
    Kürtőskalács
    Málnaszörp
""") + list("Kilencvenes évek", """
    Magnókazetta
    Videókazetta
    Telefonkártya
    Kockás füzet
    Walkman és discman
    Kvarcóra
    Tamagocsi
    Lambada
    Jojó
    Floppilemez
    Görkorcsolya
    Telefonfülke
    Kazettás magnó
    Betárcsázós internet
""") + list("Állat", """
    Fekete gólya
    Magyar szürke marha
    Aranyhal
    Mezei nyúl
    Rackajuh
    Jegesmedve
    Vörös mókus
    Óriáspanda
    Tarajos sül
    Zsiráf
    Magyar vizsla
    Katicabogár
""") + list("Otthon", """
    Porszívó
    Hűtőszekrény
    Kávédaráló
    Konyharuha
    Függönykarnis
    Kenyérpirító
    Állólámpa
    Ébresztőóra
    Szobanövény
    Fürdőköpeny
    Virágcserép
    Esernyőtartó
""") + MORE_PUZZLES
