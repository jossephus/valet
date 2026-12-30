package com.jossephus.valet.ui.keyboard

/** A character key: [label] is typed on tap, [hint] (shown top-right) on long-press. */
data class CharKey(val label: String, val hint: String? = null)

enum class KeyboardPage { Letters, Symbols, MoreSymbols, Emoji, Menu }

enum class ShiftState { Off, Once, Locked }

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

    /** A short, fixed set; a full picker with categories and search can come later. */
    val emoji: List<String> =
        (
            "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥳 " +
                "😏 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭 🤫 " +
                "🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 💀 👻 " +
                "👍 👎 👌 ✌️ 🤞 🤟 🤘 👏 🙌 👐 🤲 🙏 💪 👋 🤝 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 💯 🔥 ✨ 🎉 ⭐ ☕"
            ).split(' ')
}
