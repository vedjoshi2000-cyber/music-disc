package com.music.bitchord.ui

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.music.bitchord.auth.CapturedSession
import com.music.bitchord.auth.WebSessionMode
import com.music.bitchord.connect.SignInAccount
import com.music.bitchord.data.web.QuietWebChromeClient

/**
 * Sign in with the account a phone handed over, where there is no page to capture
 * a session from. Everything past the session itself is the phone's
 * [MainViewModel.onWebSession].
 */
fun MainViewModel.onSignedIn(account: SignInAccount, onComplete: (Boolean) -> Unit) {
    val session = CapturedSession(
        cookie = account.cookie,
        pageId = account.pageId,
        dataSyncId = account.dataSyncId,
        authUser = account.authUser,
        visitorData = null,
        clientVersion = null,
        loggedIn = true,
    )
    onWebSession(session, WebSessionMode.SIGN_IN, onComplete)
}

/**
 * The sign-in WebView, set up for a television: the default embedded user agent
 * makes Google refuse the login as "not secure", and a remote needs the page to
 * be focusable and to show plainly what is selected.
 */
@SuppressLint("SetJavaScriptEnabled")
fun configureTvSignInWebView(webView: WebView, onLoading: (Boolean) -> Unit) {
    webView.apply {
        settings.databaseEnabled = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = false

        // Stripping "; wv" and "Version/x" presents a standard browser user
        // agent, which Google's OAuth page accepts.
        val cleanUa = settings.userAgentString
            ?.replace("; wv", "")
            ?.replace(Regex("Version/[0-9.]+"), "")
            ?.replace("  ", " ")
            ?.trim()
        settings.userAgentString = cleanUa
            ?: "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        // D-pad navigation.
        isFocusable = true
        isFocusableInTouchMode = true
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(this, FocusRingScript, setOf("https://accounts.google.com"))
        }

        // Approving on a phone takes a while, and nobody touches the remote meanwhile.
        keepScreenOn = true
        webChromeClient = object : QuietWebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) = onLoading(newProgress < 100)
        }
    }
}

/** Style only: outlines the selected element. A constructed sheet, because the page's own policy blocks inline ones. */
private const val FocusRingScript = """
(function () {
  var sheet = new CSSStyleSheet();
  sheet.replaceSync(':focus-visible:not(input) { outline: 4px solid #fff !important; outline-offset: 3px !important; }');
  document.adoptedStyleSheets = [sheet];
})()
"""
