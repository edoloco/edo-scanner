package com.edo.scanner

/**
 * Traduce caracteres a teclas físicas (códigos HID) según la distribución de teclado configurada en el PC.
 * El PC interpreta las teclas con SU distribución, por eso hay que elegir la misma en Ajustes.
 */
object Keymap {
    data class Key(val code: Int, val mod: Int = 0, val dead: Boolean = false)

    const val SHIFT = 0x02
    const val ALTGR = 0x40 // Alt derecho
    const val ENTER = 0x28
    const val TAB = 0x2B
    const val SPACE = 0x2C

    val LAYOUTS = linkedMapOf(
        "latam" to "Español (Latinoamérica)",
        "es" to "Español (España)",
        "us" to "Inglés (EE. UU.)",
    )

    private val common: Map<Char, Key> = buildMap {
        for (c in 'a'..'z') { put(c, Key(0x04 + (c - 'a'))); put(c.uppercaseChar(), Key(0x04 + (c - 'a'), SHIFT)) }
        for (d in '1'..'9') put(d, Key(0x1E + (d - '1')))
        put('0', Key(0x27)); put(' ', Key(SPACE)); put('\n', Key(ENTER)); put('\t', Key(TAB))
    }

    private val us: Map<Char, Key> = common + mapOf(
        '!' to Key(0x1E, SHIFT), '@' to Key(0x1F, SHIFT), '#' to Key(0x20, SHIFT), '$' to Key(0x21, SHIFT),
        '%' to Key(0x22, SHIFT), '^' to Key(0x23, SHIFT), '&' to Key(0x24, SHIFT), '*' to Key(0x25, SHIFT),
        '(' to Key(0x26, SHIFT), ')' to Key(0x27, SHIFT), '-' to Key(0x2D), '_' to Key(0x2D, SHIFT),
        '=' to Key(0x2E), '+' to Key(0x2E, SHIFT), '[' to Key(0x2F), '{' to Key(0x2F, SHIFT),
        ']' to Key(0x30), '}' to Key(0x30, SHIFT), '\\' to Key(0x31), '|' to Key(0x31, SHIFT),
        ';' to Key(0x33), ':' to Key(0x33, SHIFT), '\'' to Key(0x34), '"' to Key(0x34, SHIFT),
        '`' to Key(0x35), '~' to Key(0x35, SHIFT), ',' to Key(0x36), '<' to Key(0x36, SHIFT),
        '.' to Key(0x37), '>' to Key(0x37, SHIFT), '/' to Key(0x38), '?' to Key(0x38, SHIFT),
    )

    private val latam: Map<Char, Key> = common + mapOf(
        '|' to Key(0x35), '°' to Key(0x35, SHIFT), '¬' to Key(0x35, ALTGR),
        '!' to Key(0x1E, SHIFT), '"' to Key(0x1F, SHIFT), '#' to Key(0x20, SHIFT), '$' to Key(0x21, SHIFT),
        '%' to Key(0x22, SHIFT), '&' to Key(0x23, SHIFT), '/' to Key(0x24, SHIFT), '(' to Key(0x25, SHIFT),
        ')' to Key(0x26, SHIFT), '=' to Key(0x27, SHIFT),
        '\'' to Key(0x2D), '?' to Key(0x2D, SHIFT), '\\' to Key(0x2D, ALTGR),
        '¿' to Key(0x2E), '¡' to Key(0x2E, SHIFT),
        '´' to Key(0x2F, dead = true), '¨' to Key(0x2F, SHIFT, dead = true),
        '+' to Key(0x30), '*' to Key(0x30, SHIFT), '~' to Key(0x30, ALTGR),
        'ñ' to Key(0x33), 'Ñ' to Key(0x33, SHIFT),
        '{' to Key(0x34), '[' to Key(0x34, SHIFT), '^' to Key(0x34, ALTGR, dead = true),
        '}' to Key(0x31), ']' to Key(0x31, SHIFT), '`' to Key(0x31, ALTGR, dead = true),
        '<' to Key(0x64), '>' to Key(0x64, SHIFT),
        ',' to Key(0x36), ';' to Key(0x36, SHIFT), '.' to Key(0x37), ':' to Key(0x37, SHIFT),
        '-' to Key(0x38), '_' to Key(0x38, SHIFT), '@' to Key(0x14, ALTGR),
    )

    private val es: Map<Char, Key> = common + mapOf(
        'º' to Key(0x35), 'ª' to Key(0x35, SHIFT), '\\' to Key(0x35, ALTGR),
        '!' to Key(0x1E, SHIFT), '|' to Key(0x1E, ALTGR), '"' to Key(0x1F, SHIFT), '@' to Key(0x1F, ALTGR),
        '·' to Key(0x20, SHIFT), '#' to Key(0x20, ALTGR), '$' to Key(0x21, SHIFT), '~' to Key(0x21, ALTGR),
        '%' to Key(0x22, SHIFT), '&' to Key(0x23, SHIFT), '¬' to Key(0x23, ALTGR), '/' to Key(0x24, SHIFT),
        '(' to Key(0x25, SHIFT), ')' to Key(0x26, SHIFT), '=' to Key(0x27, SHIFT),
        '\'' to Key(0x2D), '?' to Key(0x2D, SHIFT), '¡' to Key(0x2E), '¿' to Key(0x2E, SHIFT),
        '`' to Key(0x2F, dead = true), '^' to Key(0x2F, SHIFT, dead = true), '[' to Key(0x2F, ALTGR),
        '+' to Key(0x30), '*' to Key(0x30, SHIFT), ']' to Key(0x30, ALTGR),
        'ñ' to Key(0x33), 'Ñ' to Key(0x33, SHIFT),
        '´' to Key(0x34, dead = true), '¨' to Key(0x34, SHIFT, dead = true), '{' to Key(0x34, ALTGR),
        'ç' to Key(0x31), 'Ç' to Key(0x31, SHIFT), '}' to Key(0x31, ALTGR),
        '<' to Key(0x64), '>' to Key(0x64, SHIFT),
        ',' to Key(0x36), ';' to Key(0x36, SHIFT), '.' to Key(0x37), ':' to Key(0x37, SHIFT),
        '-' to Key(0x38), '_' to Key(0x38, SHIFT),
    )

    private val accents = mapOf('á' to 'a', 'é' to 'e', 'í' to 'i', 'ó' to 'o', 'ú' to 'u',
        'Á' to 'A', 'É' to 'E', 'Í' to 'I', 'Ó' to 'O', 'Ú' to 'U')

    /** Secuencia de teclas para escribir el texto. Los caracteres sin tecla se omiten. */
    fun keysFor(text: String, layout: String): List<Key> {
        val map = when (layout) { "es" -> es; "us" -> us; else -> latam }
        val out = ArrayList<Key>()
        for (ch in text) {
            val k = map[ch]
            when {
                k != null -> { out.add(k); if (k.dead) out.add(Key(SPACE)) }
                ch in accents && map.containsKey('´') -> { out.add(map['´']!!); out.add(map[accents[ch]!!]!!) }
                ch in accents -> out.add(map[accents[ch]!!]!!)
            }
        }
        return out
    }
}
