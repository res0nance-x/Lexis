package r3.lexis.dictionary

import java.util.Locale

/**
 * Two-layer phonetic key generation (adapted from WikiExtract):
 * 1. Real IPA skeleton — catches true homophones and near-homophones (colonel/kernel, knight/night).
 * 2. Double Metaphone — works on 100% of words and arbitrary spellings (e.g. "fiziks" -> "physics").
 */
object Phonetics {

    fun doubleMetaphone(input: String, maxCodeLen: Int = 6): Pair<String, String> {
        var value = TextNormalizer.normalizeKey(input).uppercase(Locale.ROOT)
        if (value.indexOf(' ') >= 0) {
            value = value.replace(" ", "")
        }
        val cleaned = StringBuilder(value.length)
        for (ch in value) {
            if (ch in 'A'..'Z') cleaned.append(ch)
        }
        if (cleaned.isEmpty()) return "" to ""
        value = cleaned.toString()

        val slavoGermanic = value.contains('W') || value.contains('K') ||
            value.contains("CZ") || value.contains("WITZ")

        val primary = StringBuilder(maxCodeLen + 2)
        val secondary = StringBuilder(maxCodeLen + 2)

        fun charAt(idx: Int): Char = if (idx in value.indices) value[idx] else '\u0000'
        fun containsAt(start: Int, len: Int, vararg targets: String): Boolean {
            if (start < 0 || start + len > value.length) return false
            val sub = value.substring(start, start + len)
            return targets.any { it == sub }
        }
        fun isVowel(idx: Int): Boolean = charAt(idx) in "AEIOUY"
        fun add(p: String, s: String = p) {
            if (p.isNotEmpty()) primary.append(p)
            if (s.isNotEmpty()) secondary.append(s)
        }

        var index = 0
        if (containsAt(0, 2, "GN", "KN", "PN", "WR", "PS")) {
            index = 1
        }
        if (charAt(0) == 'X') {
            add("S")
            index = 1
        }

        val length = value.length
        while ((primary.length < maxCodeLen || secondary.length < maxCodeLen) && index < length) {
            val ch = charAt(index)
            when (ch) {
                'A', 'E', 'I', 'O', 'U', 'Y' -> {
                    if (index == 0) add("A")
                    index++
                }
                'B' -> {
                    add("P")
                    index += if (charAt(index + 1) == 'B') 2 else 1
                }
                'C' -> {
                    when {
                        index > 1 && !isVowel(index - 2) && containsAt(index - 1, 3, "ACH") &&
                            charAt(index + 2) != 'I' &&
                            (charAt(index + 2) != 'E' || containsAt(index - 2, 6, "BACHER", "MACHER")) -> {
                            add("K"); index += 2
                        }
                        index == 0 && containsAt(index, 6, "CAESAR") -> { add("S"); index += 2 }
                        containsAt(index, 4, "CHIA") -> { add("K"); index += 2 }
                        containsAt(index, 2, "CH") -> {
                            when {
                                index > 0 && containsAt(index, 4, "CHAE") -> { add("K", "X"); index += 2 }
                                index == 0 && (containsAt(index + 1, 5, "HARAC", "HARIS") ||
                                    containsAt(index + 1, 3, "HOR", "HYM", "HIA", "HEM")) &&
                                    !containsAt(0, 5, "CHORE") -> { add("K"); index += 2 }
                                containsAt(0, 4, "VAN ", "VON ") || containsAt(0, 3, "SCH") ||
                                    containsAt(index - 2, 6, "ORCHES", "ARCHIT", "ORCHID") ||
                                    containsAt(index + 2, 1, "T", "S") ||
                                    ((index == 0 || containsAt(index - 1, 1, "A", "O", "U", "E")) &&
                                        containsAt(index + 2, 1, "L", "R", "N", "M", "B", "H", "F", "V", "W", " ")) -> {
                                    add("K"); index += 2
                                }
                                index > 0 -> {
                                    if (containsAt(0, 2, "MC")) add("K") else add("X", "K")
                                    index += 2
                                }
                                else -> { add("X"); index += 2 }
                            }
                        }
                        containsAt(index, 2, "CZ") && !containsAt(index - 2, 4, "WICZ") -> { add("S", "X"); index += 2 }
                        containsAt(index + 1, 3, "CIA") -> { add("X"); index += 3 }
                        containsAt(index, 2, "CC") && !(index == 1 && charAt(0) == 'M') -> {
                            if (containsAt(index + 2, 1, "I", "E", "H") && !containsAt(index + 2, 2, "HU")) {
                                if ((index == 1 && charAt(index - 1) == 'A') ||
                                    containsAt(index - 1, 5, "UCCEE", "UCCES")
                                ) {
                                    add("KS")
                                } else {
                                    add("X")
                                }
                                index += 3
                            } else {
                                add("K"); index += 2
                            }
                        }
                        containsAt(index, 2, "CK", "CG", "CQ") -> { add("K"); index += 2 }
                        containsAt(index, 2, "CI", "CE", "CY") -> {
                            if (containsAt(index, 3, "CIO", "CIE", "CIA")) add("S", "X") else add("S")
                            index += 2
                        }
                        else -> {
                            add("K")
                            index += when {
                                containsAt(index + 1, 2, " C", " Q", " G") -> 3
                                containsAt(index + 1, 1, "C", "K", "Q") && !containsAt(index + 1, 2, "CE", "CI") -> 2
                                else -> 1
                            }
                        }
                    }
                }
                'D' -> {
                    when {
                        containsAt(index, 2, "DG") -> {
                            if (containsAt(index + 2, 1, "I", "E", "Y")) { add("J"); index += 3 }
                            else { add("TK"); index += 2 }
                        }
                        containsAt(index, 2, "DT", "DD") -> { add("T"); index += 2 }
                        else -> { add("T"); index++ }
                    }
                }
                'F' -> { add("F"); index += if (charAt(index + 1) == 'F') 2 else 1 }
                'G' -> {
                    when {
                        charAt(index + 1) == 'H' -> {
                            when {
                                index > 0 && !isVowel(index - 1) -> { add("K"); index += 2 }
                                index == 0 -> {
                                    if (charAt(index + 2) == 'I') add("J") else add("K")
                                    index += 2
                                }
                                (index > 1 && containsAt(index - 2, 1, "B", "H", "D")) ||
                                    (index > 2 && containsAt(index - 3, 1, "B", "H", "D")) ||
                                    (index > 3 && containsAt(index - 4, 1, "B", "H")) -> index += 2
                                index > 2 && charAt(index - 1) == 'U' &&
                                    containsAt(index - 3, 1, "C", "G", "L", "R", "T") -> { add("F"); index += 2 }
                                index > 0 && charAt(index - 1) != 'I' -> { add("K"); index += 2 }
                                else -> index += 2
                            }
                        }
                        charAt(index + 1) == 'N' -> {
                            if (index == 1 && isVowel(0) && !slavoGermanic) add("KN", "N")
                            else if (!containsAt(index + 2, 2, "EY") && charAt(index + 1) != 'Y' && !slavoGermanic) add("N", "KN")
                            else add("KN")
                            index += 2
                        }
                        containsAt(index + 1, 2, "LI") && !slavoGermanic -> { add("KL", "L"); index += 2 }
                        index == 0 && (charAt(index + 1) == 'Y' ||
                            containsAt(index + 1, 2, "ES", "EP", "EB", "EL", "EY", "IB", "IL", "IN", "IE", "EI", "ER")) -> {
                            add("K", "J"); index += 2
                        }
                        (containsAt(index + 1, 2, "ER") || charAt(index + 1) == 'Y') &&
                            !containsAt(0, 6, "DANGER", "RANGER", "MANGER") &&
                            !containsAt(index - 1, 1, "E", "I") &&
                            !containsAt(index - 1, 3, "RGY", "OGY") -> {
                            add("K", "J"); index += 2
                        }
                        containsAt(index + 1, 1, "E", "I", "Y") || containsAt(index - 1, 4, "AGGI", "OGGI") -> {
                            if (containsAt(0, 4, "VAN ", "VON ") || containsAt(0, 3, "SCH") ||
                                containsAt(index + 1, 2, "ET")
                            ) {
                                add("K")
                            } else if (containsAt(index + 1, 4, "IER ")) {
                                add("J")
                            } else {
                                add("J", "K")
                            }
                            index += 2
                        }
                        charAt(index + 1) == 'G' -> { add("K"); index += 2 }
                        else -> { add("K"); index++ }
                    }
                }
                'H' -> {
                    if ((index == 0 || isVowel(index - 1)) && isVowel(index + 1)) {
                        add("H"); index += 2
                    } else {
                        index++
                    }
                }
                'J' -> {
                    when {
                        containsAt(index, 4, "JOSE") || containsAt(0, 4, "SAN ") -> {
                            if ((index == 0 && charAt(index + 4) == ' ') || containsAt(0, 4, "SAN ")) add("H")
                            else add("J", "H")
                            index++
                        }
                        index == 0 && !containsAt(index, 4, "JOSE") -> { add("J", "A"); index += if (charAt(index + 1) == 'J') 2 else 1 }
                        isVowel(index - 1) && !slavoGermanic && (charAt(index + 1) == 'A' || charAt(index + 1) == 'O') -> {
                            add("J", "H"); index += if (charAt(index + 1) == 'J') 2 else 1
                        }
                        index == length - 1 -> { add("J", ""); index++ }
                        !containsAt(index + 1, 1, "L", "T", "K", "S", "N", "M", "B", "Z") &&
                            !containsAt(index - 1, 1, "S", "K", "L") -> {
                            add("J"); index += if (charAt(index + 1) == 'J') 2 else 1
                        }
                        else -> index += if (charAt(index + 1) == 'J') 2 else 1
                    }
                }
                'K' -> { add("K"); index += if (charAt(index + 1) == 'K') 2 else 1 }
                'L' -> {
                    if (charAt(index + 1) == 'L') {
                        if ((index == length - 3 && containsAt(index - 1, 4, "ILLO", "ILLA", "ALLE")) ||
                            ((containsAt(length - 2, 2, "AS", "OS") || containsAt(length - 1, 1, "A", "O")) &&
                                containsAt(index - 1, 4, "ALLE"))
                        ) {
                            add("L", "")
                        } else {
                            add("L")
                        }
                        index += 2
                    } else {
                        add("L"); index++
                    }
                }
                'M' -> {
                    add("M")
                    index += if (containsAt(index - 1, 3, "UMB") && (index + 1 == length - 1 || containsAt(index + 2, 2, "ER"))) 2
                    else if (charAt(index + 1) == 'M') 2 else 1
                }
                'N' -> { add("N"); index += if (charAt(index + 1) == 'N') 2 else 1 }
                'P' -> {
                    if (charAt(index + 1) == 'H') { add("F"); index += 2 }
                    else { add("P"); index += if (containsAt(index + 1, 1, "P", "B")) 2 else 1 }
                }
                'Q' -> { add("K"); index += if (charAt(index + 1) == 'Q') 2 else 1 }
                'R' -> {
                    if (index == length - 1 && !slavoGermanic && containsAt(index - 2, 2, "IE") &&
                        !containsAt(index - 4, 2, "ME", "MA")
                    ) add("", "R") else add("R")
                    index += if (charAt(index + 1) == 'R') 2 else 1
                }
                'S' -> {
                    when {
                        containsAt(index - 1, 3, "ISL", "YSL") -> index++
                        index == 0 && containsAt(index, 5, "SUGAR") -> { add("X", "S"); index++ }
                        containsAt(index, 2, "SH") -> {
                            if (containsAt(index + 1, 4, "HEIM", "HOEK", "HOLM", "HOLZ")) add("S") else add("X")
                            index += 2
                        }
                        containsAt(index, 3, "SIO", "SIA") || containsAt(index, 4, "SIAN") -> {
                            if (slavoGermanic) add("S") else add("S", "X")
                            index += 3
                        }
                        (index == 0 && containsAt(index + 1, 1, "M", "N", "L", "W")) || charAt(index + 1) == 'Z' -> {
                            add("S", "X")
                            index += if (charAt(index + 1) == 'Z') 2 else 1
                        }
                        containsAt(index, 2, "SC") -> {
                            when {
                                charAt(index + 2) == 'H' -> {
                                    when {
                                        containsAt(index + 3, 2, "OO", "ER", "EN", "UY", "ED", "EM") -> {
                                            if (containsAt(index + 3, 2, "ER", "EN")) add("X", "SK") else add("SK")
                                        }
                                        index == 0 && !isVowel(3) && charAt(3) != 'W' -> add("X", "S")
                                        else -> add("X")
                                    }
                                    index += 3
                                }
                                containsAt(index + 2, 1, "I", "E", "Y") -> { add("S"); index += 3 }
                                else -> { add("SK"); index += 3 }
                            }
                        }
                        index == length - 1 && containsAt(index - 2, 2, "AI", "OI") -> { add("", "S"); index++ }
                        else -> { add("S"); index += if (containsAt(index + 1, 1, "S", "Z")) 2 else 1 }
                    }
                }
                'T' -> {
                    when {
                        containsAt(index, 4, "TION") -> { add("X"); index += 3 }
                        containsAt(index, 3, "TIA", "TCH") -> { add("X"); index += 3 }
                        containsAt(index, 2, "TH") || containsAt(index, 3, "TTH") -> {
                            if (containsAt(index + 2, 2, "OM", "AM") || containsAt(0, 4, "VAN ", "VON ") ||
                                containsAt(0, 3, "SCH")
                            ) add("T") else add("0", "T")
                            index += 2
                        }
                        else -> { add("T"); index += if (containsAt(index + 1, 1, "T", "D")) 2 else 1 }
                    }
                }
                'V' -> { add("F"); index += if (charAt(index + 1) == 'V') 2 else 1 }
                'W' -> {
                    when {
                        containsAt(index, 2, "WR") -> { add("R"); index += 2 }
                        index == 0 && (isVowel(index + 1) || containsAt(index, 2, "WH")) -> {
                            if (isVowel(index + 1)) add("A", "F") else add("A")
                            index++
                        }
                        (index == length - 1 && isVowel(index - 1)) ||
                            containsAt(index - 1, 5, "EWSKI", "EWSKY", "OWSKI", "OWSKY") ||
                            containsAt(0, 3, "SCH") -> { add("", "F"); index++ }
                        containsAt(index, 4, "WICZ", "WITZ") -> { add("TS", "FX"); index += 4 }
                        else -> index++
                    }
                }
                'X' -> {
                    if (!(index == length - 1 &&
                            (containsAt(index - 3, 3, "IAU", "EAU") || containsAt(index - 2, 2, "AU", "OU")))
                    ) {
                        add("KS")
                    }
                    index += if (containsAt(index + 1, 1, "C", "X")) 2 else 1
                }
                'Z' -> {
                    if (charAt(index + 1) == 'H') { add("J"); index += 2 }
                    else {
                        if (containsAt(index + 1, 2, "ZO", "ZI", "ZA") || (slavoGermanic && index > 0 && charAt(index - 1) != 'T')) {
                            add("S", "TS")
                        } else add("S")
                        index += if (charAt(index + 1) == 'Z') 2 else 1
                    }
                }
                else -> index++
            }
        }

        val p = if (primary.length > maxCodeLen) primary.substring(0, maxCodeLen) else primary.toString()
        val s = if (secondary.length > maxCodeLen) secondary.substring(0, maxCodeLen) else secondary.toString()
        return p to s
    }
}
