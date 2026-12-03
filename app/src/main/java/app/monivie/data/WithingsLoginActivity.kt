package app.monivie.data

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import app.monivie.MonivieApp
import app.monivie.ui.MonivieTheme
import app.monivie.ui.Palette
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Connexion au compte Withings : la page officielle de Withings s'ouvre ici, et Moni-vie
 * récupère le code de retour avant que l'adresse de retour ne soit chargée.
 * Les cookies de la page sont effacés à la fin.
 */
class WithingsLoginActivity : ComponentActivity() {

    private val state = UUID.randomUUID().toString()
    private var loadProgress by mutableStateOf(0)
    private var exchanging by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var handled = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MonivieApp
        val redirect = app.prefs.withingsRedirect
        val url = app.withings.authorizeUrl(state)

        setContent {
            MonivieTheme(app.prefs.theme.value) {
                val c = Palette.colors
                Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                        IconButton(onClick = { finish() }) { Icon(Icons.Default.Close, "Fermer", tint = c.text) }
                        Text("Connexion à Withings", style = MaterialTheme.typography.titleMedium, color = c.text,
                            modifier = Modifier.align(Alignment.Center))
                    }
                    if (loadProgress in 1..99) LinearProgressIndicator({ loadProgress / 100f }, Modifier.fillMaxWidth(), color = c.accent)
                    Box(Modifier.fillMaxSize()) {
                        when {
                            error != null -> Text(error!!, color = c.text, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                            exchanging -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
                            else -> AndroidView(factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    webChromeClient = object : android.webkit.WebChromeClient() {
                                        override fun onProgressChanged(view: WebView, newProgress: Int) { this@WithingsLoginActivity.loadProgress = newProgress }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                            intercept(request.url, redirect)

                                        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                            if (intercept(Uri.parse(url), redirect)) view.stopLoading()
                                        }
                                    }
                                    loadUrl(url)
                                }
                            }, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }

    /** Adresse de retour atteinte : on récupère le code et on ne charge pas la page. */
    private fun intercept(uri: Uri, redirect: String): Boolean {
        if (!uri.toString().startsWith(redirect)) return false
        if (handled) return true
        handled = true
        val code = uri.getQueryParameter("code")
        val returnedState = uri.getQueryParameter("state")
        when {
            uri.getQueryParameter("error") != null -> error = "Connexion refusée : " + uri.getQueryParameter("error")
            code == null || returnedState != state -> error = "Réponse de Withings invalide."
            else -> {
                exchanging = true
                lifecycleScope.launch {
                    val app = application as MonivieApp
                    try {
                        app.withings.exchangeCode(code)
                        setResult(RESULT_OK)
                        app.repo.syncInBackground()
                        finish()
                    } catch (t: Throwable) {
                        exchanging = false
                        error = "Impossible de terminer la connexion : ${t.message}\n\nVérifiez l'identifiant, le secret et l'adresse de retour."
                    }
                }
            }
        }
        return true
    }

    override fun onDestroy() {
        // Pas de session Withings conservée dans le navigateur intégré
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        super.onDestroy()
    }
}
