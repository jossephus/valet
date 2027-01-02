package com.jossephus.valet.ui.keyboard

/** A character key: [label] is typed on tap, [hint] (shown top-right) on long-press. */
data class CharKey(val label: String, val hint: String? = null)

enum class KeyboardPage {
    Letters,
    Symbols,
    /** The number pad, where digit-only fields open. */
    Numbers,
    MoreSymbols,
    Emoji,
    Menu,
    Clipboard,
}

enum class ShiftState {
    Off,
    Once,
    Locked,
}

internal object Layouts {
    val letters: List<List<CharKey>> =
        listOf(
            "qwertyuiop".mapIndexed { i, c -> CharKey(c.toString(), ((i + 1) % 10).toString()) },
            "asdfghjkl".map { CharKey(it.toString()) },
            "zxcvbnm".map { CharKey(it.toString()) },
        )

    val symbols: List<List<CharKey>> =
        listOf(
            "1234567890".map { CharKey(it.toString()) },
            "@#\$_&-+()/".map { CharKey(it.toString()) },
            "*\"':;!?".map { CharKey(it.toString()) },
        )

    val moreSymbols: List<List<CharKey>> =
        listOf(
            "~`|•√π÷×¶∆".map { CharKey(it.toString()) },
            "£¢€¥^°={}\\".map { CharKey(it.toString()) },
            "%©®™✓[]".map { CharKey(it.toString()) },
        )

    val digits: List<List<CharKey>> =
        listOf("123", "456", "789").map { row -> row.map { CharKey(it.toString()) } }

    /**
     * The number pad's keys either side of 0, or null where the field would reject the character. A
     * phone's , and ; (pause and wait in a dial string) sit behind long-press on * and #.
     */
    fun numberPadSides(field: FieldKind): Pair<CharKey?, CharKey?> =
        when (field) {
            is FieldKind.Number ->
                Pair(
                    if (field.signed) CharKey("-") else null,
                    if (field.decimal) CharKey(".") else null,
                )
            FieldKind.Phone -> Pair(CharKey("*", ","), CharKey("#", ";"))
            FieldKind.DateTime -> Pair(CharKey("/", "-"), CharKey(":", "."))
            FieldKind.Text -> Pair(null, null)
        }

    /** 0, with + on long-press for phone numbers, as on a dialer. */
    fun zero(field: FieldKind): CharKey =
        if (field == FieldKind.Phone) CharKey("0", "+") else CharKey("0")

    /** Ge'ez punctuation replacing the least-used symbols when typing Amharic. */
    val geezSymbols: List<CharKey> = "፡፤፥፦፧፨".map { CharKey(it.toString()) }

    /**
     * The syllable picker's consonants, ~30 of them as on fyn ግዕዝ. The homophones ኀ ሠ ዐ ፀ sit
     * behind long-press on ሀ ሰ አ ጸ to keep rows 11 wide.
     */
    val syllables: List<List<CharKey>> =
        listOf("ሀለሐመረሰሸቀበቨተ", "ቸነኘአከኸወዘዠየደ", "ጀገጠጨጰጸፈፐ").map { row ->
            row.map { c -> CharKey(c.toString(), SYLLABLE_ALTERNATES[c]?.toString()) }
        }

    /** Shown above the picker's consonants until one is tapped. */
    val geezPunctuation: List<String> = "።፡፣፤፥፦፧?!፨".map(Char::toString)

    /** A short, fixed set; a full picker with categories and search can come later. */
    val emoji: List<String> =
        ("😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥳 " +
                "😏 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭 🤫 " +
                "🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 💀 👻 " +
                "👍 👎 👌 ✌️ 🤞 🤟 🤘 👏 🙌 👐 🤲 🙏 💪 👋 🤝 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💯 🔥 ✨ 🎉 ⭐ ☕")
            .split(' ')
}

private val SYLLABLE_ALTERNATES: Map<Char, Char> =
    mapOf('ሀ' to 'ኀ', 'ሰ' to 'ሠ', 'አ' to 'ዐ', 'ጸ' to 'ፀ')
