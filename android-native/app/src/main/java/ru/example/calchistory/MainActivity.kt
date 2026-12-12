package ru.example.calchistory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private val Bg = Color.Black
private val Panel = Color(0xFF131313)
private val NumberKey = Color(0xFF292929)
private val UtilityKey = Color(0xFF525252)
private val OperationKey = Color(0xFF3B3B3B)
private val Orange = Color(0xFFFF7A1F)
private val Secondary = Color(0xFF9E9E9E)
private val HistoryBg = Color(0xFF0E0E0E)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent { CalculatorApp() }
    }
}

private data class Entry(val id: String, val expression: String, val result: String, val time: Long)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalculatorApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("calc_history", 0) }
    var expression by remember { mutableStateOf("0") }
    var resultText by remember { mutableStateOf("0") }
    var final by remember { mutableStateOf(false) }
    var lastValue by remember { mutableStateOf<Double?>(null) }
    var history by remember {
        mutableStateOf(runCatching {
            val a = JSONArray(prefs.getString("entries", "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Entry(o.getString("id"), o.getString("expression"), o.getString("result"), o.getLong("time"))
            }.sortedByDescending { it.time }
        }.getOrDefault(emptyList()))
    }
    var showHistory by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun persist(items: List<Entry>) {
        history = items
        val a = JSONArray()
        items.forEach { e -> a.put(JSONObject().put("id", e.id).put("expression", e.expression).put("result", e.result).put("time", e.time)) }
        prefs.edit().putString("entries", a.toString()).apply()
    }
    fun display(): String = if (final) resultText else runCatching { formatNumber(Parser(expression).parse()) }.getOrDefault("0")
    fun prepare(startNew: Boolean) {
        if (final) { expression = if (startNew) "0" else formatNumber(lastValue ?: 0.0); final = false }
    }
    fun digit(d: String) {
        prepare(true)
        expression = if (expression == "0" || expression.isEmpty()) d else if (expression.endsWith("%")) expression + "×" + d else expression + d
    }
    fun decimal() {
        prepare(true)
        if (expression.isEmpty()) { expression = "0,"; return }
        if (expression.endsWith("%")) { expression += "×0,"; return }
        if (expression.last() in "+−×÷") { expression += "0,"; return }
        val tail = expression.reversed().takeWhile { it.isDigit() || it == ',' }
        if (tail.contains(',')) return
        expression = if (expression == "0") "0," else expression + ","
    }
    fun op(symbol: String) {
        prepare(false)
        if (expression == "0") { if (symbol == "−") expression = "−"; return }
        if (expression.isEmpty()) return
        if (expression.last() == ',') expression += "0"
        val last = expression.last()
        if (last in "+−×÷") {
            if (symbol == "−" && last != '−') expression += symbol
            else if (expression.length > 1 || last != '−') expression = expression.dropLast(1) + symbol
        } else if (last.isDigit() || last == '%') expression += symbol
    }
    fun percent() { prepare(false); if (expression.isNotEmpty() && expression.last().isDigit()) expression += "%" }
    fun sign() {
        prepare(false)
        val chars = expression.toMutableList()
        var end = chars.size
        if (chars.lastOrNull() == '%') end--
        var start = end
        while (start > 0 && (chars[start - 1].isDigit() || chars[start - 1] == ',')) start--
        if (start >= end) return
        if (start > 0 && chars[start - 1] == '−' && (start == 1 || chars[start - 2] in "+−×÷")) chars.removeAt(start - 1)
        else chars.add(start, '−')
        expression = chars.joinToString("")
    }
    fun backspace() {
        if (final) { expression = formatNumber(lastValue ?: 0.0); final = false }
        expression = expression.dropLast(1).ifEmpty { "0" }.let { if (it == "−") "0" else it }
    }
    fun clear() { expression = "0"; resultText = "0"; lastValue = null; final = false; error = null }
    fun calculate() {
        try {
            val value = Parser(expression).parse()
            if (!value.isFinite()) throw CalcException("Слишком большое или неопределённое значение.")
            val formatted = formatNumber(value)
            resultText = formatted; lastValue = value; final = true
            persist(listOf(Entry(UUID.randomUUID().toString(), expression, formatted, System.currentTimeMillis())) + history)
        } catch (e: Exception) { error = e.message ?: "Проверь выражение и попробуй ещё раз." }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Orange)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Bg)) {
            val compact = maxHeight < 700.dp
            Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).clip(CircleShape).background(Panel).clickable { showHistory = true }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.History, contentDescription = "История", tint = Orange, modifier = Modifier.size(29.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(Modifier.fillMaxWidth().padding(bottom = if (compact) 8.dp else 13.dp), horizontalAlignment = Alignment.End) {
                    Text(expression, color = Color.White.copy(alpha = .94f), fontSize = 31.sp, fontFamily = FontFamily.SansSerif,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp))
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(.5.dp).background(Color.White.copy(alpha = .30f)))
                    Spacer(Modifier.height(10.dp))
                    Text(display(), color = Orange, fontSize = 46.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.SansSerif,
                        maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                }
                val keys = listOf(
                    listOf("AC", "±", "%", "÷"), listOf("7", "8", "9", "×"),
                    listOf("4", "5", "6", "−"), listOf("1", "2", "3", "+"),
                    listOf("0", ",", "⌫", "=")
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    keys.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            row.forEach { key ->
                                val color = when (key) {
                                    in listOf("AC", "±", "%", "⌫") -> UtilityKey
                                    in listOf("÷", "×", "−", "+") -> OperationKey
                                    "=" -> Orange
                                    else -> NumberKey
                                }
                                Box(Modifier.weight(1f).height(if (compact) 64.dp else 81.dp).clip(RoundedCornerShape(21.dp))
                                    .background(color).border(1.dp, Color.White.copy(alpha = .045f), RoundedCornerShape(21.dp))
                                    .clickable {
                                        when (key) {
                                            "AC" -> clear(); "⌫" -> backspace(); "%" -> percent(); "±" -> sign()
                                            "=" -> calculate(); "," -> decimal()
                                            "+", "−", "×", "÷" -> op(key)
                                            else -> digit(key)
                                        }
                                    }, contentAlignment = Alignment.Center) {
                                    if (key == "⌫") Icon(Icons.Default.Backspace, contentDescription = "Удалить", tint = Color.White, modifier = Modifier.size(29.dp))
                                    else Text(key, color = Color.White.copy(alpha = .97f), fontSize = if (key == "AC") 24.sp else 35.sp, fontFamily = FontFamily.SansSerif)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showHistory) {
            ModalBottomSheet(onDismissRequest = { showHistory = false }, containerColor = HistoryBg, contentColor = Color.White) {
                Column(Modifier.fillMaxWidth().fillMaxHeight(.88f)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("История", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            Text("Все сохранённые вычисления", fontSize = 12.sp, color = Secondary, fontWeight = FontWeight.Medium)
                        }
                        if (history.isNotEmpty()) IconButton(onClick = { error = "Удалить всю историю расчётов?" }) { Icon(Icons.Default.Delete, contentDescription = "Очистить историю", tint = Secondary) }
                        IconButton(onClick = { showHistory = false }) { Icon(Icons.Default.Close, contentDescription = "Закрыть") }
                    }
                    if (history.isEmpty()) {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.History, contentDescription = null, tint = Orange, modifier = Modifier.size(42.dp))
                            Spacer(Modifier.height(13.dp)); Text("История пока пуста", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Text("После нажатия «=» каждый расчёт будет появляться здесь.", color = Secondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 270.dp))
                        }
                    } else {
                        val groups = history.groupBy { SimpleDateFormat("yyyyMMdd", Locale("ru")).format(Date(it.time)) }
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            groups.forEach { (key, entries) ->
                                item {
                                    val day = Date(entries.first().time)
                                    val today = SimpleDateFormat("yyyyMMdd", Locale("ru")).format(Date())
                                    val yesterday = SimpleDateFormat("yyyyMMdd", Locale("ru")).format(Date(System.currentTimeMillis() - 86400000))
                                    val title = when (key) {
                                        today -> "Сегодня"; yesterday -> "Вчера"
                                        else -> SimpleDateFormat("d MMMM yyyy", Locale("ru")).format(day)
                                    }
                                    Text(title, color = Orange, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 7.dp))
                                }
                                items(entries, key = { it.id }) { entry ->
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(RoundedCornerShape(13.dp))
                                        .background(Panel).clickable {
                                            expression = entry.result; resultText = entry.result
                                            lastValue = entry.result.replace(',', '.').toDoubleOrNull()
                                            final = true; showHistory = false
                                        }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(entry.expression, color = Secondary, fontSize = 15.sp, maxLines = 2)
                                            Spacer(Modifier.height(7.dp)); Text(entry.result, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text(SimpleDateFormat("HH:mm", Locale("ru")).format(Date(entry.time)), color = Secondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (error != null) {
        val deleting = error!!.startsWith("Удалить")
        AlertDialog(onDismissRequest = { error = null }, title = { Text(if (deleting) "Подтверждение" else "Ошибка") },
            text = { Text(if (deleting) "Это действие нельзя отменить." else error!!) },
            confirmButton = { TextButton(onClick = { if (deleting) persist(emptyList()); error = null }) { Text(if (deleting) "Удалить всё" else "ОК", color = Orange) } },
            dismissButton = { if (deleting) TextButton(onClick = { error = null }) { Text("Отмена") } }, containerColor = Panel)
    }
}

private class CalcException(message: String) : Exception(message)
private fun formatNumber(value: Double): String {
    val safe = if (abs(value) < 1e-10) 0.0 else value
    val symbols = DecimalFormatSymbols(Locale("ru", "RU")).apply { decimalSeparator = ','; groupingSeparator = ' ' }
    return DecimalFormat("0.##########", symbols).format(safe)
}
private class Parser(source: String) {
    private val chars = source.replace("×", "*").replace("÷", "/").replace("−", "-").replace(",", ".").toCharArray()
    private var i = 0
    fun parse(): Double {
        val v = expression(); spaces()
        if (i != chars.size) throw CalcException("Проверь выражение и попробуй ещё раз.")
        if (!v.isFinite()) throw CalcException("Слишком большое или неопределённое значение.")
        return if (abs(v) < 1e-10) 0.0 else v
    }
    private fun expression(): Double {
        var v = term()
        while (true) { spaces(); v = when { take('+') -> v + term(); take('-') -> v - term(); else -> return v } }
    }
    private fun term(): Double {
        var v = unary()
        while (true) { spaces(); if (take('*')) v *= unary() else if (take('/')) { val d = unary(); if (d == 0.0) throw CalcException("На ноль делить нельзя."); v /= d } else return v }
    }
    private fun unary(): Double { spaces(); if (take('+')) return unary(); if (take('-')) return -unary(); return postfix() }
    private fun postfix(): Double { var v = primary(); spaces(); while (take('%')) { v /= 100.0; spaces() }; return v }
    private fun primary(): Double {
        spaces()
        if (take('(')) { val v = expression(); spaces(); if (!take(')')) throw CalcException("Проверь выражение и попробуй ещё раз."); return v }
        val start = i; var dot = false; var digit = false; val n = StringBuilder()
        while (i < chars.size) { val c = chars[i]; if (c in '0'..'9') { n.append(c); digit = true; i++ } else if (c == '.' && !dot) { n.append(c); dot = true; i++ } else break }
        if (!digit || i == start) throw CalcException("Проверь выражение и попробуй ещё раз.")
        return n.toString().toDouble()
    }
    private fun take(c: Char): Boolean { if (i < chars.size && chars[i] == c) { i++; return true }; return false }
    private fun spaces() { while (i < chars.size && chars[i].isWhitespace()) i++ }
}
