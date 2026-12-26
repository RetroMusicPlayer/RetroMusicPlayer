/*
 * Copyright (c) 2020 Hemanth Savarla.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 */
package code.name.monkey.retromusic.helper

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import code.name.monkey.retromusic.R
import java.util.Locale

/**
 * Per-language voice search filler words, spoken number replacements, and Favorites aliases
 * covering every language supported by RetroMusicPlayer (plus active Android string resources).
 *
 * Keeping rules scoped to the active app/system locale plus English avoids cross-language
 * false positives (for example Swedish "en" = "1" colliding with Spanish/French "en",
 * or German "die" colliding with English "die").
 */
object VoiceSearchLocales {

    data class LanguageProfile(
        val fillerWords: Set<String> = emptySet(),
        val numberWords: Map<String, String> = emptyMap(),
        val favoriteAliases: Set<String> = emptySet()
    )

    data class LocaleRules(
        val fillerWords: Set<String>,
        val numberWords: Map<String, String>,
        val favoriteAliases: Set<String>
    )

    val defaultRules: LocaleRules by lazy { rulesForLanguages(setOf("en")) }

    fun rulesFor(context: Context): LocaleRules {
        val languages = activeLanguageCodes(context)
        val base = rulesForLanguages(languages)

        val resourceFillers = buildSet {
            addAll(base.fillerWords)
            listOf(
                R.string.song,
                R.string.songs,
                R.string.album,
                R.string.albums,
                R.string.artist,
                R.string.artists,
                R.string.playlists,
                R.string.genre,
                R.string.genres
            ).forEach { resId ->
                val normalized = FuzzySearchMatcher.normalizeRaw(context.getString(resId))
                if (normalized.isNotEmpty() && !normalized.contains(' ')) {
                    add(normalized)
                }
            }
        }

        val favoriteAliases = buildSet {
            addAll(base.favoriteAliases)
            add(context.getString(R.string.favorites))
        }

        return LocaleRules(
            fillerWords = resourceFillers,
            numberWords = base.numberWords,
            favoriteAliases = favoriteAliases
        )
    }

    fun rulesForLanguages(languageCodes: Set<String>): LocaleRules {
        val fillers = LinkedHashSet<String>()
        val numbers = LinkedHashMap<String, String>()
        val favorites = LinkedHashSet<String>()

        // Apply active non-English languages first so their number/filler mappings take precedence,
        // then always include English as the universal music metadata language.
        val ordered = LinkedHashSet<String>().apply {
            languageCodes.forEach { add(canonicalLanguageCode(it)) }
            add("en")
        }

        for (lang in ordered) {
            val profile = profiles[lang] ?: continue
            fillers.addAll(profile.fillerWords)
            profile.numberWords.forEach { (word, digit) ->
                numbers.putIfAbsent(word, digit)
            }
            favorites.addAll(profile.favoriteAliases)
        }

        return LocaleRules(
            fillerWords = fillers,
            numberWords = numbers,
            favoriteAliases = favorites
        )
    }

    fun activeLanguageCodes(context: Context): Set<String> {
        val codes = LinkedHashSet<String>()
        val appLocales = AppCompatDelegate.getApplicationLocales()
        for (i in 0 until appLocales.size()) {
            appLocales[i]?.language?.takeIf { it.isNotBlank() }?.let {
                codes.add(canonicalLanguageCode(it))
            }
        }
        val configLocales = context.resources.configuration.locales
        for (i in 0 until configLocales.size()) {
            configLocales[i]?.language?.takeIf { it.isNotBlank() }?.let {
                codes.add(canonicalLanguageCode(it))
            }
        }
        Locale.getDefault().language.takeIf { it.isNotBlank() }?.let {
            codes.add(canonicalLanguageCode(it))
        }
        codes.add("en")
        return codes
    }

    private fun canonicalLanguageCode(code: String): String {
        return when (val lowered = code.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')) {
            "in" -> "id"
            "tl" -> "fil"
            "ku" -> "kmr"
            else -> lowered
        }
    }

    // All keys are stored in FuzzySearchMatcher.normalizeRaw() form (lowercase, diacritics stripped).
    private val profiles: Map<String, LanguageProfile> = mapOf(
        "en" to LanguageProfile(
            fillerWords = setOf(
                "the", "a", "an", "of", "by", "from", "and", "with", "in", "on", "to",
                "feat", "featuring", "ft", "song", "songs", "track", "music", "album",
                "playlist", "artist", "band", "genre", "play"
            ),
            numberWords = mapOf(
                "zero" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4",
                "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9",
                "ten" to "10", "eleven" to "11", "twelve" to "12", "thirteen" to "13",
                "fourteen" to "14", "fifteen" to "15", "sixteen" to "16", "seventeen" to "17",
                "eighteen" to "18", "nineteen" to "19", "twenty" to "20",
                "60s" to "60", "sixties" to "60", "70s" to "70", "seventies" to "70",
                "80s" to "80", "eighties" to "80", "90s" to "90", "nineties" to "90",
                "2000s" to "2000"
            ),
            favoriteAliases = setOf("favorites", "favourites", "liked songs", "favorite songs")
        ),
        "de" to LanguageProfile(
            fillerWords = setOf(
                "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem", "einer",
                "von", "vom", "und", "mit", "aus", "im", "in", "am", "an",
                "lied", "lieder", "titel", "musik", "wiedergabeliste", "kunstler", "kuenstler", "spiele"
            ),
            numberWords = mapOf(
                "null" to "0", "eins" to "1", "zwei" to "2", "zwo" to "2", "drei" to "3",
                "vier" to "4", "funf" to "5", "fuenf" to "5", "sechs" to "6", "sieben" to "7",
                "acht" to "8", "neun" to "9", "zehn" to "10", "elf" to "11", "zwolf" to "12",
                "zwoelf" to "12", "dreizehn" to "13", "vierzehn" to "14", "funfzehn" to "15",
                "fuenfzehn" to "15", "sechzehn" to "16", "siebzehn" to "17", "achtzehn" to "18",
                "neunzehn" to "19", "zwanzig" to "20",
                "sechziger" to "60", "60er" to "60", "siebziger" to "70", "70er" to "70",
                "achtziger" to "80", "80er" to "80", "neunziger" to "90", "90er" to "90",
                "zweitausender" to "2000", "2000er" to "2000"
            ),
            favoriteAliases = setOf("favoriten", "lieblingslieder", "lieblingssongs")
        ),
        "es" to LanguageProfile(
            fillerWords = setOf(
                "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "por",
                "con", "en", "y", "e", "cancion", "canciones", "musica", "lista", "artista", "reproduce"
            ),
            numberWords = mapOf(
                "cero" to "0", "uno" to "1", "dos" to "2", "tres" to "3", "cuatro" to "4",
                "cinco" to "5", "seis" to "6", "siete" to "7", "ocho" to "8", "nueve" to "9",
                "diez" to "10", "once" to "11", "doce" to "12", "trece" to "13", "catorce" to "14",
                "quince" to "15", "dieciseis" to "16", "diecisiete" to "17", "dieciocho" to "18",
                "diecinueve" to "19", "veinte" to "20", "ochenta" to "80", "noventa" to "90"
            ),
            favoriteAliases = setOf("favoritos", "favoritas", "canciones favoritas")
        ),
        "fr" to LanguageProfile(
            fillerWords = setOf(
                "le", "la", "les", "un", "une", "des", "du", "de", "d", "par", "avec", "et", "dans",
                "chanson", "chansons", "titre", "musique", "artiste", "liste", "joue"
            ),
            numberWords = mapOf(
                "zero" to "0", "deux" to "2", "trois" to "3", "quatre" to "4", "cinq" to "5",
                "six" to "6", "sept" to "7", "huit" to "8", "neuf" to "9", "dix" to "10",
                "onze" to "11", "douze" to "12", "treize" to "13", "quatorze" to "14",
                "quinze" to "15", "seize" to "16", "vingt" to "20"
            ),
            favoriteAliases = setOf("favoris", "favori", "titres favoris")
        ),
        "it" to LanguageProfile(
            fillerWords = setOf(
                "il", "lo", "la", "i", "gli", "le", "un", "uno", "una", "di", "da", "del", "della",
                "con", "e", "in", "per", "canzone", "canzoni", "brano", "musica", "artista", "riproduci"
            ),
            numberWords = mapOf(
                "zero" to "0", "uno" to "1", "due" to "2", "tre" to "3", "quattro" to "4",
                "cinque" to "5", "sei" to "6", "sette" to "7", "otto" to "8", "nove" to "9",
                "dieci" to "10", "undici" to "11", "dodici" to "12", "tredici" to "13",
                "quattordici" to "14", "quindici" to "15", "sedici" to "16", "diciassette" to "17",
                "diciotto" to "18", "diciannove" to "19", "venti" to "20",
                "ottanta" to "80", "novanta" to "90"
            ),
            favoriteAliases = setOf("preferiti", "preferite", "brani preferiti")
        ),
        "pt" to LanguageProfile(
            fillerWords = setOf(
                "o", "a", "os", "as", "um", "uma", "de", "do", "da", "dos", "das", "por", "com",
                "e", "em", "musica", "musicas", "cancao", "faixa", "artista", "tocar", "toca"
            ),
            numberWords = mapOf(
                "zero" to "0", "dois" to "2", "duas" to "2", "tres" to "3", "quatro" to "4",
                "cinco" to "5", "seis" to "6", "sete" to "7", "oito" to "8", "nove" to "9",
                "dez" to "10", "onze" to "11", "doze" to "12", "treze" to "13", "catorze" to "14",
                "quatorze" to "14", "quinze" to "15", "dezesseis" to "16", "dezasseis" to "16",
                "dezessete" to "17", "dezassete" to "17", "dezoito" to "18", "dezenove" to "19",
                "dezanove" to "19", "vinte" to "20"
            ),
            favoriteAliases = setOf("favoritos", "favoritas", "musicas favoritas")
        ),
        "nl" to LanguageProfile(
            fillerWords = setOf(
                "de", "het", "een", "van", "en", "met", "uit", "op", "in",
                "nummer", "nummers", "lied", "liedje", "muziek", "afspeellijst", "artiest", "speel"
            ),
            numberWords = mapOf(
                "nul" to "0", "twee" to "2", "drie" to "3", "vier" to "4", "vijf" to "5",
                "zes" to "6", "zeven" to "7", "acht" to "8", "negen" to "9", "tien" to "10",
                "elf" to "11", "twaalf" to "12", "dertien" to "13", "veertien" to "14",
                "vijftien" to "15", "zestien" to "16", "zeventien" to "17", "achttien" to "18",
                "negentien" to "19", "twintig" to "20", "tachtig" to "80", "negentig" to "90"
            ),
            favoriteAliases = setOf("favorieten", "favoriete nummers")
        ),
        "pl" to LanguageProfile(
            fillerWords = setOf(
                "i", "z", "w", "na", "do", "od", "przez", "dla",
                "piosenka", "piosenke", "utwor", "muzyka", "muzyke", "wykonawca", "playlista", "odtworz", "zagraj"
            ),
            numberWords = mapOf(
                "zero" to "0", "jeden" to "1", "dwa" to "2", "trzy" to "3", "cztery" to "4",
                "piec" to "5", "szesc" to "6", "siedem" to "7", "osiem" to "8", "dziewiec" to "9",
                "dziesiec" to "10", "jedenascie" to "11", "dwanascie" to "12", "trzynascie" to "13",
                "czternascie" to "14", "pietnascie" to "15", "szesnascie" to "16",
                "siedemnascie" to "17", "osiemnascie" to "18", "dziewietnascie" to "19", "dwadziescia" to "20"
            ),
            favoriteAliases = setOf("ulubione", "ulubione utwory")
        ),
        "ru" to LanguageProfile(
            fillerWords = setOf(
                "и", "в", "на", "с", "от", "по", "из", "песня", "песню", "трек", "музыка",
                "музыку", "альбом", "плейлист", "исполнитель", "включи", "поставь"
            ),
            numberWords = mapOf(
                "ноль" to "0", "один" to "1", "два" to "2", "три" to "3", "четыре" to "4",
                "пять" to "5", "шесть" to "6", "семь" to "7", "восемь" to "8", "девять" to "9",
                "десять" to "10", "одиннадцать" to "11", "двенадцать" to "12", "тринадцать" to "13",
                "четырнадцать" to "14", "пятнадцать" to "15", "шестнадцать" to "16",
                "семнадцать" to "17", "восемнадцать" to "18", "девятнадцать" to "19", "двадцать" to "20"
            ),
            favoriteAliases = setOf("избранное", "любимые", "любимые треки")
        ),
        "uk" to LanguageProfile(
            fillerWords = setOf(
                "і", "та", "в", "у", "на", "з", "від", "пісня", "пісню", "трек", "музика",
                "музику", "альбом", "плейлист", "виконавець", "увімкни"
            ),
            numberWords = mapOf(
                "нуль" to "0", "один" to "1", "два" to "2", "три" to "3", "чотири" to "4",
                "пять" to "5", "шість" to "6", "сім" to "7", "вісім" to "8", "девять" to "9",
                "десять" to "10", "двадцять" to "20"
            ),
            favoriteAliases = setOf("улюблені", "вибране", "обране")
        ),
        "tr" to LanguageProfile(
            fillerWords = setOf(
                "ve", "ile", "bir", "bu", "da", "de", "sarki", "sarkisi", "muzik", "album",
                "calma", "listesi", "sanatci", "cal"
            ),
            numberWords = mapOf(
                "sifir" to "0", "iki" to "2", "uc" to "3", "dort" to "4", "bes" to "5",
                "alti" to "6", "yedi" to "7", "sekiz" to "8", "dokuz" to "9", "on" to "10",
                "yirmi" to "20", "seksenler" to "80", "doksanlar" to "90"
            ),
            favoriteAliases = setOf("favoriler", "favorilerim", "begenilenler")
        ),
        "cs" to LanguageProfile(
            fillerWords = setOf(
                "a", "v", "na", "s", "z", "od", "pisen", "pisnicku", "skladbu", "hudba",
                "hudbu", "album", "playlist", "interpret", "prehraj", "pust"
            ),
            numberWords = mapOf(
                "nula" to "0", "jedna" to "1", "dva" to "2", "tri" to "3", "ctyri" to "4",
                "pet" to "5", "sest" to "6", "sedm" to "7", "osm" to "8", "devet" to "9",
                "deset" to "10", "dvacet" to "20"
            ),
            favoriteAliases = setOf("oblibene", "oblibene skladby")
        ),
        "da" to LanguageProfile(
            fillerWords = setOf(
                "en", "et", "den", "det", "de", "af", "og", "med", "fra", "i", "pa",
                "sang", "musik", "afspilningsliste", "kunstner", "afspil"
            ),
            numberWords = mapOf(
                "nul" to "0", "to" to "2", "tre" to "3", "fire" to "4", "fem" to "5",
                "seks" to "6", "syv" to "7", "otte" to "8", "ni" to "9", "ti" to "10",
                "elleve" to "11", "tolv" to "12", "tyve" to "20"
            ),
            favoriteAliases = setOf("favoritter")
        ),
        "sv" to LanguageProfile(
            fillerWords = setOf(
                "en", "ett", "den", "det", "de", "av", "och", "med", "fran", "i", "pa",
                "lat", "sang", "musik", "spellista", "artist", "spela"
            ),
            numberWords = mapOf(
                "noll" to "0", "tva" to "2", "tre" to "3", "fyra" to "4", "fem" to "5",
                "sex" to "6", "sju" to "7", "atta" to "8", "nio" to "9", "tio" to "10",
                "elva" to "11", "tolv" to "12", "tjugo" to "20"
            ),
            favoriteAliases = setOf("favoriter")
        ),
        "hu" to LanguageProfile(
            fillerWords = setOf(
                "a", "az", "egy", "es", "tol", "val", "vel", "dal", "dalt", "zene", "zenet",
                "album", "lejatszasi", "lista", "eloado", "jatszd"
            ),
            numberWords = mapOf(
                "nulla" to "0", "ketto" to "2", "ket" to "2", "harom" to "3", "negy" to "4",
                "ot" to "5", "hat" to "6", "het" to "7", "nyolc" to "8", "kilenc" to "9",
                "tiz" to "10", "husz" to "20"
            ),
            favoriteAliases = setOf("kedvencek")
        ),
        "ro" to LanguageProfile(
            fillerWords = setOf(
                "un", "o", "de", "la", "cu", "si", "din", "melodie", "cantec", "muzica",
                "album", "playlist", "artist", "reda"
            ),
            numberWords = mapOf(
                "zero" to "0", "unu" to "1", "doi" to "2", "trei" to "3", "patru" to "4",
                "cinci" to "5", "sase" to "6", "sapte" to "7", "opt" to "8", "noua" to "9",
                "zece" to "10", "douazeci" to "20"
            ),
            favoriteAliases = setOf("favorite", "preferate")
        ),
        "hr" to LanguageProfile(
            fillerWords = setOf(
                "i", "u", "na", "s", "sa", "od", "pjesma", "pjesmu", "glazba", "muzika",
                "album", "popis", "izvodac", "pusti"
            ),
            numberWords = mapOf(
                "nula" to "0", "jedan" to "1", "dva" to "2", "tri" to "3", "cetiri" to "4",
                "pet" to "5", "sest" to "6", "sedam" to "7", "osam" to "8", "devet" to "9",
                "deset" to "10", "dvadeset" to "20"
            ),
            favoriteAliases = setOf("favoriti", "omiljene", "omiljeno")
        ),
        "sr" to LanguageProfile(
            fillerWords = setOf(
                "i", "u", "na", "s", "sa", "od", "pesma", "pesmu", "muzika", "pusti",
                "и", "у", "на", "с", "са", "од", "песма", "песму", "музика", "пусти"
            ),
            numberWords = mapOf(
                "nula" to "0", "jedan" to "1", "dva" to "2", "tri" to "3", "cetiri" to "4",
                "pet" to "5", "sest" to "6", "sedam" to "7", "osam" to "8", "devet" to "9",
                "deset" to "10", "dvadeset" to "20",
                "нула" to "0", "један" to "1", "два" to "2", "три" to "3", "четири" to "4",
                "пет" to "5", "шест" to "6", "седам" to "7", "осам" to "8", "девет" to "9",
                "десет" to "10", "двадесет" to "20"
            ),
            favoriteAliases = setOf("omiljene", "omiljeno", "омиљене", "омиљено")
        ),
        "bg" to LanguageProfile(
            fillerWords = setOf(
                "и", "в", "на", "с", "от", "песен", "музика", "албум", "плейлист", "изпълнител", "пусни"
            ),
            numberWords = mapOf(
                "нула" to "0", "едно" to "1", "две" to "2", "три" to "3", "четири" to "4",
                "пет" to "5", "шест" to "6", "седем" to "7", "осем" to "8", "девет" to "9",
                "десет" to "10", "двадесет" to "20"
            ),
            favoriteAliases = setOf("любими")
        ),
        "el" to LanguageProfile(
            fillerWords = setOf(
                "ο", "η", "το", "οι", "τα", "του", "της", "των", "απο", "με", "και",
                "τραγουδι", "μουσικη", "αλμπουμ", "καλλιτεχνης", "παιξε"
            ),
            numberWords = mapOf(
                "μηδεν" to "0", "ενα" to "1", "δυο" to "2", "τρια" to "3", "τεσσερα" to "4",
                "πεντε" to "5", "εξι" to "6", "επτα" to "7", "εφτα" to "7", "οκτω" to "8",
                "οχτω" to "8", "εννεα" to "9", "εννια" to "9", "δεκα" to "10", "εικοσι" to "20"
            ),
            favoriteAliases = setOf("αγαπημενα")
        ),
        "ca" to LanguageProfile(
            fillerWords = setOf(
                "el", "la", "els", "les", "un", "una", "de", "del", "per", "amb", "i",
                "canco", "musica", "llista", "artista", "reprodueix"
            ),
            numberWords = mapOf(
                "zero" to "0", "dos" to "2", "tres" to "3", "quatre" to "4", "cinc" to "5",
                "sis" to "6", "set" to "7", "vuit" to "8", "nou" to "9", "deu" to "10", "vint" to "20"
            ),
            favoriteAliases = setOf("preferits", "preferides", "favorits")
        ),
        "eu" to LanguageProfile(
            fillerWords = setOf(
                "eta", "abestia", "kanta", "musika", "albuma", "zerrenda", "artista", "erreproduzitu"
            ),
            numberWords = mapOf(
                "zero" to "0", "bat" to "1", "bi" to "2", "hiru" to "3", "lau" to "4",
                "bost" to "5", "sei" to "6", "zazpi" to "7", "zortzi" to "8", "bederatzi" to "9",
                "hamar" to "10", "hogei" to "20"
            ),
            favoriteAliases = setOf("gogokoak")
        ),
        "lv" to LanguageProfile(
            fillerWords = setOf(
                "un", "ar", "no", "dziesma", "dziesmu", "muzika", "albums", "atskanot"
            ),
            numberWords = mapOf(
                "nulle" to "0", "viens" to "1", "divi" to "2", "tris" to "3", "cetri" to "4",
                "pieci" to "5", "sesi" to "6", "septini" to "7", "astoni" to "8", "devini" to "9",
                "desmit" to "10", "divdesmit" to "20"
            ),
            favoriteAliases = setOf("izlase", "milakas")
        ),
        "kmr" to LanguageProfile(
            fillerWords = setOf("u", "ji", "bi", "stran", "muzik", "album", "listeya", "hunermend"),
            numberWords = mapOf(
                "sifir" to "0", "yek" to "1", "du" to "2", "se" to "3", "car" to "4",
                "penc" to "5", "ses" to "6", "heft" to "7", "hest" to "8", "neh" to "9",
                "deh" to "10", "bist" to "20"
            ),
            favoriteAliases = setOf("bijarte", "hezkiri")
        ),
        "ckb" to LanguageProfile(
            fillerWords = setOf("و", "له", "به", "گوراني", "موزيك", "ئەلبوم", "هونەرمەند"),
            numberWords = mapOf(
                "سفر" to "0", "يهك" to "1", "دوو" to "2", "سي" to "3", "چوار" to "4",
                "پينج" to "5", "شهش" to "6", "حهوت" to "7", "ههشت" to "8", "نو" to "9", "ده" to "10"
            ),
            favoriteAliases = setOf("دڵخوازەکان", "دڵخواز")
        ),
        "ar" to LanguageProfile(
            fillerWords = setOf(
                "في", "من", "الي", "علي", "عن", "مع", "و", "اغنيه", "اغاني", "موسيقي",
                "البوم", "قائمه", "فنان", "شغل"
            ),
            numberWords = mapOf(
                "صفر" to "0", "واحد" to "1", "اثنين" to "2", "اثنان" to "2", "ثلاثه" to "3",
                "اربعه" to "4", "خمسه" to "5", "سته" to "6", "سبعه" to "7", "ثمانيه" to "8",
                "تسعه" to "9", "عشره" to "10", "عشرين" to "20"
            ),
            favoriteAliases = setOf("المفضله", "مفضله")
        ),
        "fa" to LanguageProfile(
            fillerWords = setOf(
                "از", "در", "به", "با", "و", "اهنگ", "موسيقي", "البوم", "ليست", "هنرمند", "پخش"
            ),
            numberWords = mapOf(
                "صفر" to "0", "يك" to "1", "دو" to "2", "سه" to "3", "چهار" to "4",
                "پنج" to "5", "شش" to "6", "هفت" to "7", "هشت" to "8", "نه" to "9",
                "ده" to "10", "بيست" to "20"
            ),
            favoriteAliases = setOf("علاقه مندي ها", "مورد علاقه")
        ),
        "id" to LanguageProfile(
            fillerWords = setOf(
                "yang", "dan", "dari", "oleh", "dengan", "di", "lagu", "musik", "album",
                "daftar", "putar", "artis"
            ),
            numberWords = mapOf(
                "nol" to "0", "satu" to "1", "dua" to "2", "tiga" to "3", "empat" to "4",
                "lima" to "5", "enam" to "6", "tujuh" to "7", "delapan" to "8", "sembilan" to "9",
                "sepuluh" to "10", "dua puluh" to "20"
            ),
            favoriteAliases = setOf("favorit", "lagu favorit")
        ),
        "fil" to LanguageProfile(
            fillerWords = setOf(
                "ang", "ng", "sa", "ni", "at", "kanta", "awit", "musika", "album", "playlist", "patugtugin"
            ),
            numberWords = mapOf(
                "sero" to "0", "isa" to "1", "dalawa" to "2", "tatlo" to "3", "apat" to "4",
                "lima" to "5", "anim" to "6", "pito" to "7", "walo" to "8", "siyam" to "9",
                "sampu" to "10", "dalawampu" to "20"
            ),
            favoriteAliases = setOf("mga paborito", "paborito")
        ),
        "vi" to LanguageProfile(
            fillerWords = setOf(
                "cua", "va", "voi", "bai", "hat", "nhac", "album", "danh", "sach", "nghe", "si", "phat", "mo"
            ),
            numberWords = mapOf(
                "khong" to "0", "mot" to "1", "hai" to "2", "ba" to "3", "bon" to "4",
                "nam" to "5", "sau" to "6", "bay" to "7", "tam" to "8", "chin" to "9", "muoi" to "10"
            ),
            favoriteAliases = setOf("yeu thich", "ua thich")
        ),
        "hi" to LanguageProfile(
            fillerWords = setOf(
                "का", "के", "की", "से", "और", "गाना", "गाने", "संगीत", "एल्बम", "प्लेलिस्ट", "कलाकार", "बजाओ"
            ),
            numberWords = mapOf(
                "शून्य" to "0", "एक" to "1", "दो" to "2", "तीन" to "3", "चार" to "4",
                "पांच" to "5", "छह" to "6", "सात" to "7", "आठ" to "8", "नौ" to "9", "दस" to "10"
            ),
            favoriteAliases = setOf("पसंदीदा")
        ),
        "ta" to LanguageProfile(
            fillerWords = setOf("பாடல்", "பாடல்கள்", "இசை", "ஆல்பம்", "கலைஞர்", "இயக்கு"),
            numberWords = mapOf(
                "பூஜ்யம்" to "0", "ஒன்று" to "1", "இரண்டு" to "2", "மூன்று" to "3",
                "நான்கு" to "4", "ஐந்து" to "5", "ஆறு" to "6", "ஏழு" to "7",
                "எட்டு" to "8", "ஒன்பது" to "9", "பத்து" to "10"
            ),
            favoriteAliases = setOf("பிடித்தவை")
        ),
        "te" to LanguageProfile(
            fillerWords = setOf("పాట", "పాటలు", "సంగీతం", "ఆల్బమ్", "కళాకారుడు", "ప్లే"),
            numberWords = mapOf(
                "సున్నా" to "0", "ఒకటి" to "1", "రెండు" to "2", "మూడు" to "3",
                "నాలుగు" to "4", "ఐదు" to "5", "ఆరు" to "6", "ఏడు" to "7",
                "ఎనిమిది" to "8", "తొమ్మిది" to "9", "పది" to "10"
            ),
            favoriteAliases = setOf("ఇష్టమైనవి")
        ),
        "kn" to LanguageProfile(
            fillerWords = setOf("ಹಾಡು", "ಹಾಡುಗಳು", "ಸಂಗೀತ", "ಆಲ್ಬಮ್", "ಕಲಾವಿದ", "ಪ್ಲೇ"),
            numberWords = mapOf(
                "ಸೊನ್ನೆ" to "0", "ಒಂದು" to "1", "ಎರಡು" to "2", "ಮೂರು" to "3",
                "ನಾಲ್ಕು" to "4", "ಐದು" to "5", "ಆರು" to "6", "ಏಳು" to "7",
                "ಎಂಟು" to "8", "ಒಂಬತ್ತು" to "9", "ಹತ್ತು" to "10"
            ),
            favoriteAliases = setOf("ಮೆಚ್ಚಿನವುಗಳು")
        ),
        "ml" to LanguageProfile(
            fillerWords = setOf("പാട്ട്", "പാട്ടുകൾ", "സംഗീതം", "ആൽബം", "കലാകാരൻ"),
            numberWords = mapOf(
                "പൂജ്യം" to "0", "ഒന്ന്" to "1", "രണ്ട്" to "2", "മൂന്ന്" to "3",
                "നാല്" to "4", "അഞ്ച്" to "5", "ആറ്" to "6", "ഏഴ്" to "7",
                "എട്ട്" to "8", "ഒമ്പത്" to "9", "പത്ത്" to "10"
            ),
            favoriteAliases = setOf("പ്രിയപ്പെട്ടവ")
        ),
        "or" to LanguageProfile(
            fillerWords = setOf("ଗୀତ", "ସଙ୍ଗୀତ", "ଆଲବମ୍", "କଳାକାର"),
            numberWords = mapOf(
                "ଶୂନ୍ୟ" to "0", "ଏକ" to "1", "ଦୁଇ" to "2", "ତିନି" to "3",
                "ଚାରି" to "4", "ପାଞ୍ଚ" to "5", "ଛଅ" to "6", "ସାତ" to "7",
                "ଆଠ" to "8", "ନଅ" to "9", "ଦଶ" to "10"
            ),
            favoriteAliases = setOf("ପସନ୍ଦ")
        ),
        "zh" to LanguageProfile(
            fillerWords = setOf("的", "歌曲", "音乐", "音樂", "专辑", "專輯", "播放列表", "歌单", "歌單", "播放"),
            numberWords = mapOf(
                "零" to "0", "一" to "1", "二" to "2", "两" to "2", "兩" to "2",
                "三" to "3", "四" to "4", "五" to "5", "六" to "6", "七" to "7",
                "八" to "8", "九" to "9", "十" to "10"
            ),
            favoriteAliases = setOf("收藏", "我的最爱", "我的最愛", "喜欢", "喜歡")
        ),
        "ja" to LanguageProfile(
            fillerWords = setOf("の", "きょく", "曲", "おんがく", "音楽", "あるばむ", "ぷれいりすと", "さいせい", "再生"),
            numberWords = mapOf(
                "ぜろ" to "0", "いち" to "1", "に" to "2", "さん" to "3", "よん" to "4",
                "ご" to "5", "ろく" to "6", "なな" to "7", "はち" to "8", "きゅう" to "9", "じゅう" to "10",
                "一" to "1", "二" to "2", "三" to "3", "四" to "4", "五" to "5",
                "六" to "6", "七" to "7", "八" to "8", "九" to "9", "十" to "10"
            ),
            favoriteAliases = setOf("お気に入り", "おきにいり")
        ),
        "ko" to LanguageProfile(
            fillerWords = setOf("의", "노래", "곡", "음악", "앨범", "재생목록", "플레이리스트", "아티스트", "재생", "틀어줘"),
            numberWords = mapOf(
                "영" to "0", "공" to "0", "하나" to "1", "일" to "1", "둘" to "2", "이" to "2",
                "셋" to "3", "삼" to "3", "넷" to "4", "사" to "4", "다섯" to "5", "오" to "5",
                "여섯" to "6", "육" to "6", "일곱" to "7", "칠" to "7", "여덟" to "8", "팔" to "8",
                "아홉" to "9", "구" to "9", "열" to "10", "십" to "10"
            ),
            favoriteAliases = setOf("즐겨찾기", "좋아요")
        ),
        "th" to LanguageProfile(
            fillerWords = setOf("เพลง", "ดนตรี", "อัลบั้ม", "เพลย์ลิสต์", "ศิลปิน", "เล่น", "ของ"),
            numberWords = mapOf(
                "ศูนย์" to "0", "หนึ่ง" to "1", "สอง" to "2", "สาม" to "3", "สี่" to "4",
                "ห้า" to "5", "หก" to "6", "เจ็ด" to "7", "แปด" to "8", "เก้า" to "9", "สิบ" to "10"
            ),
            favoriteAliases = setOf("รายการโปรด", "เพลงโปรด")
        ),
        "my" to LanguageProfile(
            fillerWords = setOf("သီချင်း", "တေးဂီတ", "အယ်လ်ဘမ်", "အနုပညာရှင်", "ဖွင့်"),
            numberWords = mapOf(
                "သုည" to "0", "တစ်" to "1", "နှစ်" to "2", "သုံး" to "3", "လေး" to "4",
                "ငါး" to "5", "ခြောက်" to "6", "ခုနစ်" to "7", "ရှစ်" to "8", "ကိုး" to "9", "တစ်ဆယ်" to "10"
            ),
            favoriteAliases = setOf("အကြိုက်ဆုံး")
        )
    )
}
