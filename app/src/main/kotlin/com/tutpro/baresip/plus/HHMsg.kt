package com.tutpro.baresip.plus

import android.content.Context
import android.provider.Telephony.Sms
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

/** Ссылка в тексте сообщения: [start, end) и куда ведёт (https:, tel:, mailto:). */
data class HHLink(val start: Int, val end: Int, val url: String)

/** Чистая логика сообщений (без Android): ссылки, коды, цитата, ключ беседы. */
object HHMsgLogic {
    private val url = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"«»]+""")
    private val email = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
    private val phone = Regex("""(?<![\w+])\+?\d[\d\- ()]{5,}\d(?!\w)""")
    private val codeWord = Regex("""(?i)код|code|կոդ|парол|password|otp|pin|verif|подтвержд|գաղտնաբառ""")
    private val digits = Regex("""(?<![\d+\-])\d{4,8}(?![\d\-])""")

    /** Одноразовый код: в тексте есть слово «код/code/…» — первое отдельное число из 4–8 цифр. */
    fun otpCode(text: String): String? = if (codeWord.containsMatchIn(text)) digits.find(text)?.value else null

    /** Ссылки, почта и номера телефонов (от 7 цифр; одноразовый код номером не считается). */
    fun links(text: String): List<HHLink> {
        val out = mutableListOf<HHLink>()
        fun free(r: IntRange) = out.none { r.first < it.end && r.last + 1 > it.start }
        url.findAll(text).forEach { m ->
            val v = m.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
            out += HHLink(m.range.first, m.range.first + v.length, if (v.startsWith("www.", true)) "https://$v" else v)
        }
        email.findAll(text).forEach { if (free(it.range)) out += HHLink(it.range.first, it.range.last + 1, "mailto:" + it.value) }
        val code = otpCode(text)
        phone.findAll(text).forEach { m ->
            val n = m.value.filter { it.isDigit() || it == '+' }
            if (n.count { it.isDigit() } >= 7 && n != code && free(m.range)) out += HHLink(m.range.first, m.range.last + 1, "tel:$n")
        }
        return out.sortedBy { it.start }
    }

    /** Цитата для ответа: первая строка, не длиннее 60 символов. */
    fun quote(text: String): String {
        val line = text.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: ""
        return "«" + (if (line.length > 60) line.take(60).trimEnd() + "…" else line) + "»\n"
    }

    /** Ключ беседы для закрепления/архива: +374 91 … и 091 … — одна беседа (последние 8 цифр). */
    fun chatKey(aor: String, peer: String): String {
        if (peer.startsWith("mms:")) return "$aor|$peer"
        val k = HHUiLogic.peerKey(peer)
        val d = k.filter { it.isDigit() }
        return aor + "|" + if (k.none { it.isLetter() } && d.length >= 8) d.takeLast(8) else k.lowercase()
    }

    /** Экранирование для LIKE … ESCAPE '\'. */
    fun likeArg(q: String): String = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
}

/** Закреплённые и архивные беседы: состояние Compose + SharedPreferences hh_chats. */
object HHChatPrefs {
    val pinned = mutableStateOf<Set<String>>(emptySet())
    val archived = mutableStateOf<Set<String>>(emptySet())
    private var loaded = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("hh_chats", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        val p = prefs(ctx)
        pinned.value = p.getStringSet("pinned", emptySet())!!.toSet()
        archived.value = p.getStringSet("archived", emptySet())!!.toSet()
        loaded = true
    }

    fun togglePin(ctx: Context, key: String) {
        pinned.value = pinned.value.let { if (key in it) it - key else it + key }
        prefs(ctx).edit().putStringSet("pinned", pinned.value).apply()
    }

    /** В архив — заодно открепить (закреплённая беседа в архиве не нужна). */
    fun toggleArchive(ctx: Context, key: String) {
        archived.value = archived.value.let { if (key in it) it - key else it + key }
        if (key in archived.value && key in pinned.value) togglePin(ctx, key)
        prefs(ctx).edit().putStringSet("archived", archived.value).apply()
    }
}

/** Поиск по тексту SMS в системной базе (до 50 свежих) и по сообщениям станции. MMS не ищем. */
fun hhSearchMessages(ctx: Context, q: String): List<Message> {
    val needle = q.trim()
    if (needle.length < 2) return emptyList()
    val sms = if (!HHSms.canRead(ctx)) emptyList() else try {
        ctx.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.TYPE),
            "${Sms.BODY} LIKE ? ESCAPE '\\'", arrayOf(HHMsgLogic.likeArg(needle)), "${Sms.DATE} DESC LIMIT 50")?.use { c ->
            buildList {
                while (c.moveToNext()) add(Message(HHSms.MOBILE, "tel:" + (c.getString(1) ?: ""), c.getString(2) ?: "", c.getLong(3),
                    if (c.getInt(4) == Sms.MESSAGE_TYPE_INBOX) MESSAGE_DOWN else MESSAGE_UP, 0, "", false, smsId = c.getLong(0)))
            }
        } ?: emptyList()
    } catch (e: Exception) { Log.e("HHMsg", "SMS search failed: $e"); emptyList() }
    val own = synchronized(BaresipService.messagesLock) {
        BaresipService.messages.filter { it.aor != HHSms.MOBILE && it.message.contains(needle, true) }
    }.sortedByDescending { it.timeStamp }.take(50)
    return (sms + own).sortedByDescending { it.timeStamp }
}

/** Текст сообщения: ссылки, почта и номера нажимаются (номер — в нашу звонилку). */
@Composable
fun HHMessageText(text: String, color: Color, bold: Boolean) {
    val linkColor = MaterialTheme.colorScheme.primary
    val styled = remember(text, linkColor) {
        val links = HHMsgLogic.links(text)
        buildAnnotatedString {
            var at = 0
            links.forEach { l ->
                append(text.substring(at, l.start))
                withLink(LinkAnnotation.Url(l.url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) {
                    append(text.substring(l.start, l.end))
                }
                at = l.end
            }
            append(text.substring(at))
        }
    }
    Text(styled, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}

/** Текст в буфер обмена. */
fun hhCopy(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
        .setPrimaryClip(android.content.ClipData.newPlainText("sms", text))
}
