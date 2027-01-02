package shim

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import org.jetbrains.skiko.wasm.onWasmReady

private val _jsNow: () -> Double = js("(function(){ return Date.now(); })")
private val _jsIso: (Double) -> String = js("(function(ms){ var d = new Date(ms); return d.toISOString().slice(0, 10); })")
private val _jsParse: (String) -> Double = js("(function(text){ return Date.parse(text + 'T00:00:00Z'); })")
private val _jsWall: (Double) -> Double = js("(function(ms){ var d = new Date(ms); return ms - d.getTimezoneOffset() * 60000; })")
private val _jsFromWall: (Double) -> Double =
    js("(function(ms){ var d = new Date(ms); var l = new Date(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate(), d.getUTCHours(), d.getUTCMinutes(), d.getUTCSeconds(), d.getUTCMilliseconds()); return l.getTime(); })")
private val _jsFormat: (Double, String, String, Boolean) -> String =
    js("(function(ms, tag, options, utc){ var o = Object.fromEntries(options.split(',').map(function(x){ return x.split(':'); })); if (utc) o.timeZone = 'UTC'; var fmt = new Intl.DateTimeFormat(tag, o); return fmt.format(new Date(ms)); })")
private val _jsNfd: (String) -> String = js("(function(text){ return text.normalize('NFD'); })")
private val _jsCompare: (String, String) -> Int = js("(function(a, b){ return Math.sign(a.localeCompare(b, undefined, { sensitivity: 'base' })); })")
private val _jsPlural: (String, Int) -> String = js("(function(tag, n){ var pr = new Intl.PluralRules(tag); return pr.select(n); })")
private val _jsFont: () -> String = js("(function(){ return globalThis.lessphoneFont; })")
private val _jsListen: ((String, String) -> Unit) -> Unit = js("(function(f){ globalThis.lessphoneSend = f; })")
private val _jsTell: (String) -> Unit = js("(function(state){ globalThis.lessphoneState(state); })")
private val _jsFailed: (String) -> Unit = js("(function(text){ console.error(text); })")
private val _jsCopy: (String) -> Boolean = js("(function(text){ try { var fallback = function(){ if (typeof document !== 'undefined' && document.body && typeof document.execCommand === 'function') { var ta = document.createElement('textarea'); ta.value = text; ta.setAttribute('readonly', ''); ta.style.position = 'fixed'; ta.style.opacity = '0'; document.body.appendChild(ta); try { ta.select(); return !!document.execCommand('copy'); } finally { document.body.removeChild(ta); } } return false; }; if (typeof navigator !== 'undefined' && (typeof window === 'undefined' || window.isSecureContext) && navigator.clipboard && typeof navigator.clipboard.writeText === 'function') { navigator.clipboard.writeText(text).catch(function(){ fallback(); }); return true; } return fallback(); } catch (e) { return false; } })")

internal actual fun jsNow(): Double = _jsNow()
internal actual fun jsIso(ms: Double): String = _jsIso(ms)
internal actual fun jsParse(text: String): Double = _jsParse(text)
internal actual fun jsWall(ms: Double): Double = _jsWall(ms)
internal actual fun jsFromWall(ms: Double): Double = _jsFromWall(ms)
internal actual fun jsFormat(ms: Double, tag: String, options: String, utc: Boolean): String = _jsFormat(ms, tag, options, utc)
internal actual fun jsNfd(text: String): String = _jsNfd(text)
internal actual fun jsCompare(a: String, b: String): Int = _jsCompare(a, b)
internal actual fun jsPlural(tag: String, n: Int): String = _jsPlural(tag, n)
internal actual fun jsFont(): String = _jsFont()

actual fun jsListen(f: (String, String) -> Unit) = _jsListen(f)
actual fun jsTell(state: String) = _jsTell(state)
actual fun jsFailed(text: String) = _jsFailed(text)
actual fun jsCopy(text: String): Boolean = _jsCopy(text)

@OptIn(ExperimentalComposeUiApi::class)
actual fun startViewport(content: @Composable () -> Unit) {
    onWasmReady {
        ComposeViewport(document.getElementById("screen")!!, configure = { fontFallbackUrl = null }, content = content)
    }
}
