package com.sergei.uscisstatus

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

data class CheckResult(
    val ok: Boolean,
    val title: String = "",
    val text: String = "",
    val error: String = ""
)

/**
 * Checks case statuses one by one on the official USCIS page
 * (https://egov.uscis.gov/) inside a real WebView:
 * open the page -> type the receipt number -> press the button -> read the answer.
 * A real browser engine is used because the site has bot protection
 * ("I am not a robot" check) that blocks simple HTTP requests.
 */
class StatusChecker(private val web: WebView) {

    companion object {
        const val START_URL = "https://egov.uscis.gov/"
        private const val TIMEOUT_MS = 60_000L
        private const val CHALLENGE_TIMEOUT_MS = 180_000L
    }

    private val handler = Handler(Looper.getMainLooper())

    var isRunning = false
        private set

    private var queue: List<String> = emptyList()
    private var index = 0
    private var current = ""
    private var startedAt = 0L
    private var submits = 0
    private var lastSubmitAt = 0L
    private var challengeSeen = false
    private var token = 0

    private var onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }
    private var onResult: (String, CheckResult) -> Unit = { _, _ -> }
    private var onDone: () -> Unit = {}

    init {
        setupWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        // Look like normal Chrome, not an embedded WebView
        s.userAgentString = s.userAgentString.replace("; wv", "")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = WebViewClient()
    }

    fun openSite() {
        if (!isRunning) web.loadUrl(START_URL)
    }

    fun checkAll(
        receipts: List<String>,
        onProgress: (Int, Int, String) -> Unit,
        onResult: (String, CheckResult) -> Unit,
        onDone: () -> Unit
    ) {
        if (isRunning) return
        this.queue = receipts
        this.onProgress = onProgress
        this.onResult = onResult
        this.onDone = onDone
        index = 0
        isRunning = true
        next()
    }

    fun stop() {
        token++
        isRunning = false
        handler.removeCallbacksAndMessages(null)
    }

    private fun now() = System.currentTimeMillis()

    private fun progress(msg: String) {
        onProgress(index, queue.size, "$current — $msg")
    }

    private fun next() {
        if (index >= queue.size) {
            isRunning = false
            onDone()
            return
        }
        current = queue[index]
        startedAt = now()
        submits = 0
        lastSubmitAt = 0L
        challengeSeen = false
        token++
        val t = token
        progress("opening the site")
        web.loadUrl(START_URL)
        schedulePoll(t, 2000)
    }

    private fun schedulePoll(t: Int, delayMs: Long) {
        handler.postDelayed({
            if (t == token && isRunning) poll(t)
        }, delayMs)
    }

    private fun finish(r: CheckResult) {
        token++
        onResult(current, r)
        index++
        // small pause between cases, to be polite to the site
        handler.postDelayed({ if (isRunning) next() }, 1500)
    }

    private fun poll(t: Int) {
        val elapsed = now() - startedAt
        val limit = if (challengeSeen) CHALLENGE_TIMEOUT_MS else TIMEOUT_MS
        if (elapsed > limit) {
            val msg = if (challengeSeen)
                "The site did not pass the 'Verify you are human' check. Tap 🌐 and try to complete it by hand."
            else
                "The site did not answer in time. Try refreshing again."
            finish(CheckResult(ok = false, error = msg))
            return
        }

        web.evaluateJavascript(pollJs(current, submits > 0)) { raw ->
            if (t != token) return@evaluateJavascript
            val o = parse(raw)
            when (o?.optString("state")) {
                "result" -> {
                    finish(
                        CheckResult(
                            ok = true,
                            title = clean(o.optString("title")),
                            text = clean(o.optString("text"))
                        )
                    )
                }
                "error" -> {
                    if (submits > 0 && now() - lastSubmitAt > 4000) {
                        finish(CheckResult(ok = false, error = clean(o.optString("text"))))
                    } else {
                        schedulePoll(t, 1000)
                    }
                }
                "challenge" -> {
                    challengeSeen = true
                    progress("the site shows a 'Verify you are human' check, complete it below if needed")
                    schedulePoll(t, 1500)
                }
                "form" -> {
                    if (submits == 0 || (now() - lastSubmitAt > 20_000 && submits < 3)) {
                        submits++
                        lastSubmitAt = now()
                        progress("entering the number")
                        web.evaluateJavascript(submitJs(current), null)
                    } else {
                        progress("waiting for the site")
                    }
                    schedulePoll(t, 1000)
                }
                else -> {
                    progress("loading the page")
                    schedulePoll(t, 1000)
                }
            }
        }
    }

    private fun parse(raw: String?): JSONObject? {
        if (raw == null || raw == "null" || !raw.startsWith("{")) return null
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            null
        }
    }

    private fun clean(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    // receipt number is checked to be only A-Z and 0-9 before it gets here

    private fun pollJs(rn: String, submitted: Boolean): String = """
(function(rn, submitted) {
  try {
    function visible(el) { return el && el.getClientRects().length > 0; }
    var t = document.title || '';
    var body = document.body ? (document.body.innerText || '') : '';
    if (/just a moment|attention required|checking your browser|verify you are human/i.test(t + ' ' + body.slice(0, 600))) {
      return {state: 'challenge'};
    }

    // 1. Result: the smallest visible block of text that contains our receipt number.
    //    USCIS status text always says "... Receipt Number IOE0123456789 ...".
    var best = null, bestLen = 1e9;
    var els = document.querySelectorAll('p,div,span,li,section,article,td');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      var tx = (el.innerText || '').trim();
      if (tx.length < 60 || tx.length >= bestLen) continue;
      if (tx.toUpperCase().indexOf(rn) < 0) continue;
      if (!visible(el)) continue;
      best = el; bestLen = tx.length;
    }
    if (best) {
      // Title: the nearest heading before the text, e.g. "Case Was Received"
      var title = '';
      var hs = document.querySelectorAll('h1,h2,h3,h4,h5');
      for (var j = 0; j < hs.length; j++) {
        var h = hs[j];
        if (best.contains(h) || h.contains(best)) continue;
        if (!(h.compareDocumentPosition(best) & Node.DOCUMENT_POSITION_FOLLOWING)) continue;
        var ht = (h.innerText || '').trim();
        if (ht.length < 3 || ht.length > 150) continue;
        if (/case status online|check case status|enter .*receipt|my case status/i.test(ht)) continue;
        title = ht;
      }
      return {state: 'result', title: title, text: (best.innerText || '').trim()};
    }

    // 2. Error message after we pressed the button
    if (submitted) {
      var al = document.querySelectorAll('[role="alert"],.usa-alert,.usa-error-message,[class*="error" i]');
      for (var k = 0; k < al.length; k++) {
        var a = al[k];
        if (!visible(a)) continue;
        var at = (a.innerText || '').trim();
        if (at.length > 3 && at.length < 600) return {state: 'error', text: at};
      }
    }

    // 3. Form with the receipt number field is on the page
    var inp = document.querySelector('input[name="receipt_number"]') ||
              document.querySelector('#receipt_number') ||
              document.querySelector('input[id*="receipt" i]') ||
              document.querySelector('input[name*="receipt" i]') ||
              document.querySelector('input[type="text"]');
    if (inp) return {state: 'form'};
    return {state: 'loading'};
  } catch (e) {
    return {state: 'loading', err: String(e)};
  }
})('""" + rn + "', " + submitted + ");"

    private fun submitJs(rn: String): String = """
(function(rn) {
  var inp = document.querySelector('input[name="receipt_number"]') ||
            document.querySelector('#receipt_number') ||
            document.querySelector('input[id*="receipt" i]') ||
            document.querySelector('input[name*="receipt" i]') ||
            document.querySelector('input[type="text"]');
  if (!inp) return 'noinput';
  inp.focus();
  // set value the way React notices it
  var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
  setter.call(inp, rn);
  inp.dispatchEvent(new Event('input', {bubbles: true}));
  inp.dispatchEvent(new Event('change', {bubbles: true}));
  var form = inp.form;
  var btn = null;
  var bs = document.querySelectorAll('button, input[type="submit"]');
  for (var i = 0; i < bs.length; i++) {
    var b = bs[i];
    var tx = (b.innerText || b.value || '');
    if (/check status/i.test(tx)) { btn = b; break; }
  }
  if (!btn) {
    for (var j = 0; j < bs.length; j++) {
      if (bs[j].type === 'submit' && (!form || bs[j].form === form)) { btn = bs[j]; break; }
    }
  }
  setTimeout(function() {
    if (btn) btn.click();
    else if (form && form.requestSubmit) form.requestSubmit();
  }, 400);
  return 'ok';
})('""" + rn + "');"
}
