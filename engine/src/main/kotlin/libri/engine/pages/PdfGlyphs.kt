package libri.engine.pages

/*
 * What a PDF font's character codes mean when the font carries no ToUnicode map: the named encodings (ISO 32000-1,
 * Annex D), the Symbol font's own, and glyph names as fonts use them (the Latin and Greek ones, the punctuation, and the
 * mathematical ones of TeX's fonts). Only for reading a page's words; nothing here draws.
 */
internal object PdfGlyphs {
    /** The text a glyph name stands for, or null when the name says nothing (g123, a61, cid00045). */
    fun text(name: String): String? {
        NAMES[name]?.let { return it }
        // "uni" and four hex digits (several in a row for a ligature), or "u" and four to six.
        if (name.startsWith("uni") && name.length >= 7 && (name.length - 3) % 4 == 0) hexes(name, 3, 4)?.let { return it }
        if (name.length in 5..7 && name[0] == 'u') hexes(name, 1, name.length - 1)?.let { return it }
        // A variant keeps its base's meaning: "a.sc", "one.oldstyle", "f_f_i", "summationdisplay", "parenleftBig".
        val dot = name.indexOf('.')
        if (dot > 0) return text(name.substring(0, dot))
        if ('_' in name) {
            val parts = name.split('_')
            val out = StringBuilder()
            for (p in parts) out.append(text(p) ?: return null)
            return out.toString()
        }
        for (suffix in SUFFIXES) {
            if (name.length > suffix.length && name.endsWith(suffix)) NAMES[name.substring(0, name.length - suffix.length)]?.let {
                // TeX's large symbols hang from where they are set (a sum's own baseline is at its top): how far is told
                // on with the character, for whoever puts the page's lines together.
                val hang = HANGS.indexOf(suffix)
                return if (hang >= 0) it + (HANG + hang) else it
            }
        }
        if (name.endsWith("small") && name.length > 5) NAMES[name.substring(0, name.length - 5)]?.let { return it.lowercase() }
        return null
    }

    /**
     * After a character, in a glyph's text: the glyph hangs below where it is set by [hangOf] ems (TeX's sums, roots and
     * tall brackets, by their names: "summationtext", "radicalbig", "parenleftBigg"). Never shown: taken off by the reader of lines.
     */
    const val HANG = '\uE0F0'
    private val HANGS = listOf("text", "display", "big", "Big", "bigg", "Bigg")
    private val HANG_DEPTH = floatArrayOf(1.0f, 1.4f, 1.2f, 1.8f, 2.4f, 3.0f)

    /** How far, in ems, a glyph whose text ends in `c` hangs below where it is set; 0 for a character that says nothing of it. */
    fun hangOf(c: Char): Float = if (c >= HANG && c < HANG + HANG_DEPTH.size) HANG_DEPTH[c - HANG] else 0f

    private fun hexes(name: String, from: Int, each: Int): String? {
        val out = StringBuilder()
        var i = from
        while (i + each <= name.length) {
            var v = 0
            for (k in i until i + each) {
                val h = PdfLexer.hexValue(name[k].code)
                if (h < 0) return null
                v = (v shl 4) or h
            }
            if (v == 0 || v > 0x10FFFF || v in 0xD800..0xDFFF) return null
            out.appendCodePoint(v)
            i += each
        }
        return if (out.isEmpty()) null else out.toString()
    }

    /** TeX's extensible and sized glyphs name their size after the plain name. */
    private val SUFFIXES = listOf("display", "text", "Bigg", "bigg", "Big", "big", "wide", "wider", "widest", "top", "btm", "bt", "tp", "mid", "ex", "math", "alt", "oldstyle", "inferior", "superior", "1", "2", "3", "4")

    private val NAMES: HashMap<String, String> by lazy {
        val map = HashMap<String, String>(1024)
        for (c in 'A'..'Z') map[c.toString()] = c.toString()
        for (c in 'a'..'z') map[c.toString()] = c.toString()
        val table = TABLE.trim().split(Regex("\\s+"))
        var i = 0
        while (i + 1 < table.size) {
            val out = StringBuilder()
            for (h in table[i + 1].split('+')) out.appendCodePoint(h.toInt(16))
            map[table[i]] = out.toString()
            i += 2
        }
        map
    }

    /** The encodings the specification names, as the text each code stands for ('\u0000' for none). */
    val STANDARD: CharArray by lazy { encoding(STANDARD_HIGH, true) }
    val WIN_ANSI: CharArray by lazy {
        val e = CharArray(256) { if (it < 32) '\u0000' else it.toChar() }
        for (i in WIN_HIGH.indices) e[0x80 + i] = WIN_HIGH[i]
        // Codes with no character of their own show a bullet; 0xA0 is a space and 0xAD a hyphen.
        for (c in intArrayOf(0x7F, 0x81, 0x8D, 0x8F, 0x90, 0x9D)) e[c] = '\u2022'
        e[0xA0] = ' '; e[0xAD] = '-'
        e
    }
    val MAC_ROMAN: CharArray by lazy {
        val e = CharArray(256) { if (it < 32 || it == 127) '\u0000' else it.toChar() }
        for (i in MAC_HIGH.indices) e[0x80 + i] = MAC_HIGH[i]
        e
    }
    val SYMBOL: CharArray by lazy {
        val e = CharArray(256) { '\u0000' }
        for (i in SYMBOL_LOW.indices) e[0x20 + i] = SYMBOL_LOW[i]
        for (i in SYMBOL_HIGH.indices) e[0xA0 + i] = SYMBOL_HIGH[i]
        e
    }

    /** TeX's old text encoding (OT1), for a bitmap font that names its glyphs by number alone: most of them are set in it. */
    val TEX_TEXT: CharArray by lazy {
        val e = CharArray(256) { if (it in 33..126) it.toChar() else '\u0000' }
        val low = "\u0393\u0394\u0398\u039B\u039E\u03A0\u03A3\u03A5\u03A6\u03A8\u03A9\uFB00\uFB01\uFB02\uFB03\uFB04\u0131\u0237`\u00B4\u02C7\u02D8\u00AF\u02DA\u00B8\u00DF\u00E6\u0153\u00F8\u00C6\u0152\u00D8"
        for (i in low.indices) e[i] = low[i]
        e[0x20] = ' '; e[0x22] = '\u201D'; e[0x27] = '\u2019'; e[0x3C] = '\u00A1'; e[0x3E] = '\u00BF'; e[0x5C] = '\u201C'
        e[0x5E] = '\u02C6'; e[0x5F] = '\u02D9'; e[0x60] = '\u2018'; e[0x7B] = '\u2013'; e[0x7C] = '\u2014'; e[0x7D] = '\u02DD'; e[0x7E] = '\u02DC'; e[0x7F] = '\u00A8'
        e
    }

    private fun encoding(high: String, standard: Boolean): CharArray {
        val e = CharArray(256) { if (it < 32 || it >= 127) '\u0000' else it.toChar() }
        if (standard) { e[0x27] = '\u2019'; e[0x60] = '\u2018' }
        val parts = high.trim().split(Regex("\\s+"))
        var i = 0
        while (i + 1 < parts.size) { e[parts[i].toInt(16)] = parts[i + 1].toInt(16).toChar(); i += 2 }
        return e
    }

    /** StandardEncoding from 0xA1 up: code and character, in hex. */
    private const val STANDARD_HIGH = """
        A1 A1 A2 A2 A3 A3 A4 2044 A5 A5 A6 192 A7 A7 A8 A4 A9 27 AA 201C AB AB AC 2039 AD 203A AE FB01 AF FB02
        B1 2013 B2 2020 B3 2021 B4 B7 B6 B6 B7 2022 B8 201A B9 201E BA 201D BB BB BC 2026 BD 2030 BF BF
        C1 60 C2 B4 C3 2C6 C4 2DC C5 AF C6 2D8 C7 2D9 C8 A8 CA 2DA CB B8 CD 2DD CE 2DB CF 2C7 D0 2014
        E1 C6 E3 AA E8 141 E9 D8 EA 152 EB BA F1 E6 F5 131 F8 142 F9 F8 FA 153 FB DF"""

    /** Windows-1252 from 0x80 to 0x9F. */
    private val WIN_HIGH = charArrayOf(
        '\u20AC', '\u0000', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021', '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u0000', '\u017D', '\u0000',
        '\u0000', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014', '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u0000', '\u017E', '\u0178',
    )

    /** Mac OS Roman from 0x80 up. */
    private const val MAC_HIGH =
        "\u00C4\u00C5\u00C7\u00C9\u00D1\u00D6\u00DC\u00E1\u00E0\u00E2\u00E4\u00E3\u00E5\u00E7\u00E9\u00E8" +
        "\u00EA\u00EB\u00ED\u00EC\u00EE\u00EF\u00F1\u00F3\u00F2\u00F4\u00F6\u00F5\u00FA\u00F9\u00FB\u00FC" +
        "\u2020\u00B0\u00A2\u00A3\u00A7\u2022\u00B6\u00DF\u00AE\u00A9\u2122\u00B4\u00A8\u2260\u00C6\u00D8" +
        "\u221E\u00B1\u2264\u2265\u00A5\u00B5\u2202\u2211\u220F\u03C0\u222B\u00AA\u00BA\u03A9\u00E6\u00F8" +
        "\u00BF\u00A1\u00AC\u221A\u0192\u2248\u2206\u00AB\u00BB\u2026 \u00C0\u00C3\u00D5\u0152\u0153" +
        "\u2013\u2014\u201C\u201D\u2018\u2019\u00F7\u25CA\u00FF\u0178\u2044\u20AC\u2039\u203A\uFB01\uFB02" +
        "\u2021\u00B7\u201A\u201E\u2030\u00C2\u00CA\u00C1\u00CB\u00C8\u00CD\u00CE\u00CF\u00CC\u00D3\u00D4" +
        "\uF8FF\u00D2\u00DA\u00DB\u00D9\u0131\u02C6\u02DC\u00AF\u02D8\u02D9\u02DA\u00B8\u02DD\u02DB\u02C7"

    /** The Symbol font from 0x20 to 0x7E. */
    private const val SYMBOL_LOW =
        " !\u2200#\u2203%&\u220B()\u2217+,\u2212./0123456789:;<=>?" +
        "\u2245\u0391\u0392\u03A7\u0394\u0395\u03A6\u0393\u0397\u0399\u03D1\u039A\u039B\u039C\u039D\u039F" +
        "\u03A0\u0398\u03A1\u03A3\u03A4\u03A5\u03C2\u03A9\u039E\u03A8\u0396[\u2234]\u22A5_" +
        "\u203E\u03B1\u03B2\u03C7\u03B4\u03B5\u03C6\u03B3\u03B7\u03B9\u03D5\u03BA\u03BB\u03BC\u03BD\u03BF" +
        "\u03C0\u03B8\u03C1\u03C3\u03C4\u03C5\u03D6\u03C9\u03BE\u03C8\u03B6{|}\u223C"

    /** And from 0xA0 up. */
    private const val SYMBOL_HIGH =
        "\u20AC\u03D2\u2032\u2264\u2044\u221E\u0192\u2663\u2666\u2665\u2660\u2194\u2190\u2191\u2192\u2193" +
        "\u00B0\u00B1\u2033\u2265\u00D7\u221D\u2202\u2022\u00F7\u2260\u2261\u2248\u2026\u23D0\u23AF\u21B5" +
        "\u2135\u2111\u211C\u2118\u2297\u2295\u2205\u2229\u222A\u2283\u2287\u2284\u2282\u2286\u2208\u2209" +
        "\u2220\u2207\u00AE\u00A9\u2122\u220F\u221A\u22C5\u00AC\u2227\u2228\u21D4\u21D0\u21D1\u21D2\u21D3" +
        "\u25CA\u2329\u00AE\u00A9\u2122\u2211\u239B\u239C\u239D\u23A1\u23A2\u23A3\u23A7\u23A8\u23A9\u23AA" +
        "\u0000\u232A\u222B\u2320\u23AE\u2321\u239E\u239F\u23A0\u23A4\u23A5\u23A6\u23AB\u23AC\u23AD\u0000"

    /** Glyph names and the characters they stand for, in hex ('+' between the characters of a ligature). */
    private const val TABLE = """
        space 20 exclam 21 quotedbl 22 numbersign 23 dollar 24 percent 25 ampersand 26 quotesingle 27 parenleft 28
        parenright 29 asterisk 2A plus 2B comma 2C hyphen 2D period 2E slash 2F zero 30 one 31 two 32 three 33 four 34
        five 35 six 36 seven 37 eight 38 nine 39 colon 3A semicolon 3B less 3C equal 3D greater 3E question 3F at 40
        bracketleft 5B backslash 5C bracketright 5D asciicircum 5E underscore 5F grave 60 braceleft 7B bar 7C
        braceright 7D asciitilde 7E exclamdown A1 cent A2 sterling A3 currency A4 yen A5 brokenbar A6 section A7
        dieresis A8 copyright A9 ordfeminine AA guillemotleft AB logicalnot AC sfthyphen AD registered AE macron AF
        degree B0 plusminus B1 twosuperior B2 threesuperior B3 acute B4 mu B5 paragraph B6 periodcentered B7 cedilla B8
        onesuperior B9 ordmasculine BA guillemotright BB onequarter BC onehalf BD threequarters BE questiondown BF
        Agrave C0 Aacute C1 Acircumflex C2 Atilde C3 Adieresis C4 Aring C5 AE C6 Ccedilla C7 Egrave C8 Eacute C9
        Ecircumflex CA Edieresis CB Igrave CC Iacute CD Icircumflex CE Idieresis CF Eth D0 Ntilde D1 Ograve D2 Oacute D3
        Ocircumflex D4 Otilde D5 Odieresis D6 multiply D7 Oslash D8 Ugrave D9 Uacute DA Ucircumflex DB Udieresis DC
        Yacute DD Thorn DE germandbls DF agrave E0 aacute E1 acircumflex E2 atilde E3 adieresis E4 aring E5 ae E6
        ccedilla E7 egrave E8 eacute E9 ecircumflex EA edieresis EB igrave EC iacute ED icircumflex EE idieresis EF
        eth F0 ntilde F1 ograve F2 oacute F3 ocircumflex F4 otilde F5 odieresis F6 divide F7 oslash F8 ugrave F9
        uacute FA ucircumflex FB udieresis FC yacute FD thorn FE ydieresis FF
        Amacron 100 amacron 101 Abreve 102 abreve 103 Aogonek 104 aogonek 105 Cacute 106 cacute 107 Ccircumflex 108
        ccircumflex 109 Cdotaccent 10A cdotaccent 10B Ccaron 10C ccaron 10D Dcaron 10E dcaron 10F Dcroat 110 dcroat 111
        Emacron 112 emacron 113 Ebreve 114 ebreve 115 Edotaccent 116 edotaccent 117 Eogonek 118 eogonek 119 Ecaron 11A
        ecaron 11B Gcircumflex 11C gcircumflex 11D Gbreve 11E gbreve 11F Gdotaccent 120 gdotaccent 121 Gcommaaccent 122
        gcommaaccent 123 Hcircumflex 124 hcircumflex 125 Hbar 126 hbar 127 Itilde 128 itilde 129 Imacron 12A imacron 12B
        Ibreve 12C ibreve 12D Iogonek 12E iogonek 12F Idotaccent 130 dotlessi 131 IJ 132 ij 133 Jcircumflex 134
        jcircumflex 135 Kcommaaccent 136 kcommaaccent 137 Lacute 139 lacute 13A Lcommaaccent 13B lcommaaccent 13C
        Lcaron 13D lcaron 13E Ldot 13F ldot 140 Lslash 141 lslash 142 Nacute 143 nacute 144 Ncommaaccent 145
        ncommaaccent 146 Ncaron 147 ncaron 148 Eng 14A eng 14B Omacron 14C omacron 14D Obreve 14E obreve 14F
        Ohungarumlaut 150 ohungarumlaut 151 OE 152 oe 153 Racute 154 racute 155 Rcommaaccent 156 rcommaaccent 157
        Rcaron 158 rcaron 159 Sacute 15A sacute 15B Scircumflex 15C scircumflex 15D Scedilla 15E scedilla 15F
        Scaron 160 scaron 161 Tcommaaccent 162 tcommaaccent 163 Tcaron 164 tcaron 165 Tbar 166 tbar 167 Utilde 168
        utilde 169 Umacron 16A umacron 16B Ubreve 16C ubreve 16D Uring 16E uring 16F Uhungarumlaut 170 uhungarumlaut 171
        Uogonek 172 uogonek 173 Wcircumflex 174 wcircumflex 175 Ycircumflex 176 ycircumflex 177 Ydieresis 178
        Zacute 179 zacute 17A Zdotaccent 17B zdotaccent 17C Zcaron 17D zcaron 17E longs 17F florin 192
        Scommaaccent 218 scommaaccent 219 dotlessj 237 circumflex 2C6 caron 2C7 breve 2D8 dotaccent 2D9 ring 2DA
        ogonek 2DB tilde 2DC hungarumlaut 2DD
        Alpha 391 Beta 392 Gamma 393 Delta 394 Epsilon 395 Zeta 396 Eta 397 Theta 398 Iota 399 Kappa 39A Lambda 39B
        Mu 39C Nu 39D Xi 39E Omicron 39F Pi 3A0 Rho 3A1 Sigma 3A3 Tau 3A4 Upsilon 3A5 Phi 3A6 Chi 3A7 Psi 3A8
        Omega 3A9 alpha 3B1 beta 3B2 gamma 3B3 delta 3B4 epsilon 3B5 zeta 3B6 eta 3B7 theta 3B8 iota 3B9 kappa 3BA
        lambda 3BB nu 3BD xi 3BE omicron 3BF pi 3C0 rho 3C1 sigma1 3C2 sigma 3C3 tau 3C4 upsilon 3C5 phi 3C6 chi 3C7
        psi 3C8 omega 3C9 theta1 3D1 Upsilon1 3D2 phi1 3D5 omega1 3D6 pi1 3D6 rho1 3F1 epsilon1 3F5 varkappa 3F0
        Omegainv 2127 mho 2127 digamma 3DD
        endash 2013 emdash 2014 quoteleft 2018 quoteright 2019 quotesinglbase 201A quotedblleft 201C quotedblright 201D
        quotedblbase 201E dagger 2020 daggerdbl 2021 bullet 2022 ellipsis 2026 perthousand 2030 minute 2032 second 2033
        prime 2032 guilsinglleft 2039 guilsinglright 203A fraction 2044 Euro 20AC euro 20AC trademark 2122
        ff FB00 fi FB01 fl FB02 ffi FB03 ffl FB04 nbspace 20 nonbreakingspace 20 visiblespace 2423 suppress 20
        hyphenchar 2D compwordmark 200C perthousandzero 2030 cwm 200C
        arrowleft 2190 arrowup 2191 arrowright 2192 arrowdown 2193 arrowboth 2194 arrowbothv 2195 arrowupdn 2195
        arrownorthwest 2196 arrownortheast 2197 arrowsoutheast 2198 arrowsouthwest 2199 arrowdblleft 21D0
        arrowdblup 21D1 arrowdblright 21D2 arrowdbldown 21D3 arrowdblboth 21D4 arrowdblbothv 21D5 mapsto 21A6
        arrowhookleft 21A9 arrowhookright 21AA harpoonleftup 21BC harpoonleftdown 21BD harpoonrightup 21C0
        harpoonrightdown 21C1 carriagereturn 21B5 universal 2200 partialdiff 2202 existential 2203 emptyset 2205
        increment 2206 gradient 2207 nabla 2207 element 2208 notelement 2209 owner 220B suchthat 220B product 220F
        coproduct 2210 summation 2211 minus 2212 minusplus 2213 asteriskmath 2217 openbullet 2218 bulletmath 2219
        radical 221A proportional 221D infinity 221E angle 2220 divides 2223 parallel 2225 bardbl 2016 logicaland 2227
        logicalor 2228 intersection 2229 union 222A integral 222B contintegral 222E therefore 2234 because 2235
        similar 223C wreathproduct 2240 similarequal 2243 congruent 2245 approxequal 2248 equivasymptotic 224D
        notequal 2260 equivalence 2261 lessequal 2264 greaterequal 2265 lessmuch 226A greatermuch 226B precedes 227A
        follows 227B propersubset 2282 propersuperset 2283 notsubset 2284 reflexsubset 2286 reflexsuperset 2287
        unionmulti 228E subsetsqequal 2291 supersetsqequal 2292 intersectionsq 2293 unionsq 2294 circleplus 2295
        circleminus 2296 circlemultiply 2297 circledivide 2298 circledot 2299 turnstileleft 22A2 turnstileright 22A3
        latticetop 22A4 perpendicular 22A5 dotmath 22C5 diamondmath 22C4 star 22C6 ceilingleft 2308 ceilingright 2309
        floorleft 230A floorright 230B angbracketleft 27E8 angbracketright 27E9 angleleft 27E8 angleright 27E9
        precedesequal 2AAF followsequal 2AB0 triangle 25B3 triangleinv 25BD triangleright 25B7 triangleleft 25C1
        circlecopyrt 25CB lozenge 25CA club 2663 diamond 2662 heart 2661 spade 2660 flat 266D natural 266E sharp 266F
        aleph 2135 Ifractur 2111 Rfractur 211C weierstrass 2118 lscript 2113 negationslash 338 vector 20D7 tie 2040
        slurbelow 2323 slurabove 2322 lessorequalslant 2A7D greaterorequalslant 2A7E square 25A1 squaresolid 25A0
        check 2713 checkmark 2713 maltesecross 2720 circleR AE circleS 24C8 yen A5 forall 2200 exists 2203
        arrowlongright 27F6 arrowlongleft 27F5 longrightarrow 27F6 implies 21D2 notexistential 2204 complement 2201
        epsiloninv 3F6 planckover2pi 210F hslash 210F planckover2pi1 210F dotplus 2214 backslash 5C setminus 2216
        smile 2323 frown 2322 lessdot 22D6 greaterdot 22D7 approxorequal 224A defines 225C geomequal 2251
        lessorsimilar 2272 greaterorsimilar 2273 lessorgreater 2276 greaterorless 2277 notless 226E notgreater 226F
        notlessequal 2270 notgreaterequal 2271 subsetnotequal 228A supersetnotequal 228B multimap 22B8
        forces 22A9 satisfies 22A8 curlyvee 22CE curlywedge 22CF uprise 22CF downfall 22CE boxplus 229E
        boxminus 229F boxmultiply 22A0 boxdot 22A1 squaredot 22A1 squareplus 229E squaremultiply 22A0 squareminus 229F
        intercal 22BA veebar 22BB barwedge 22BC Finv 2132 Gmir 2141 beth 2136 gimel 2137 daleth 2138 eth F0
        integerdivide 2216 dblarrowleft 21C7 dblarrowright 21C9 orunderscore 22BB
        """
}
