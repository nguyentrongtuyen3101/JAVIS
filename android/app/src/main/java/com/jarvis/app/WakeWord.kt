package com.jarvis.app

/** Tách lệnh ra khỏi câu có từ gọi. Máy nghe tiếng Việt hay ghi "Jarvis" thành chữ khác, nên có nhiều cách viết. */
object WakeWord {
    const val DEFAULT = "jarvis, javis, jar vis, gia vít, gia vis, già vít, giá vít, da vít, ja vít, cha vít, chà vít, travis"

    private val FILLER = Regex("""^(ơi|à|ạ|này|nè|hãy|[\s,.!?])+(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val STOP = Regex("""^(thôi )?(dừng|ngừng|huỷ|hủy|thôi|stop)( lại)?( đi| nhé| ngay)?$""")

    /** null: không gọi Jarvis. Chuỗi rỗng: chỉ gọi tên. Còn lại: lệnh cần làm. */
    fun command(text: String, words: String): String? {
        val names = words.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("jarvis") }
        val pattern = names.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val match = Regex("""(?<!\p{L})($pattern)(?!\p{L})""", RegexOption.IGNORE_CASE).find(text) ?: return null
        val after = text.substring(match.range.last + 1).trim().replace(FILLER, "").trim()
        if (after.isNotEmpty()) return after
        val before = text.substring(0, match.range.first).trim(' ', ',', '.')
        return if (before.lowercase() in setOf("này", "ê", "hey", "ok", "alo", "chào")) "" else before
    }

    fun isStop(command: String) = STOP.matches(command.lowercase().trim(' ', ',', '.', '!'))
}
