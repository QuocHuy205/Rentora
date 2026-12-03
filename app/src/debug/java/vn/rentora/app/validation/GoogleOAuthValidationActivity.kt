package vn.rentora.app.validation

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import vn.rentora.app.BuildConfig
import vn.rentora.app.R
import vn.rentora.core.network.GoogleOAuthProbe

class GoogleOAuthValidationActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var start: Button
    private var operation: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this)
        start = Button(this).apply {
            text = getString(R.string.oauth_validation_start)
            setOnClickListener { runProbe(R.string.oauth_validation_browser) { it.openBrowser() } }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(status)
            addView(start)
            val insets = (24 * resources.displayMetrics.density).toInt()
            setPadding(insets, insets, insets, insets)
        })
        val configured = BuildConfig.RENTORA_ENVIRONMENT == "dev"
        start.isEnabled = configured
        status.setText(if (configured) R.string.oauth_validation_ready else R.string.oauth_validation_disabled)
        handleCallback(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCallback(intent)
    }

    private fun handleCallback(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        setIntent(Intent(this, GoogleOAuthValidationActivity::class.java))
        val uri = intent.data
        val code = uri?.takeIf {
            it.isHierarchical && it.encodedFragment == null &&
                it.buildUpon().clearQuery().build() == GoogleOAuthProbe.RedirectUrl.toUri() &&
                it.queryParameterNames == setOf("code")
        }?.getQueryParameters("code")?.singleOrNull()
        if (code == null || !code.matches(Regex("[A-Za-z0-9_-]{1,512}"))) {
            status.setText(R.string.oauth_validation_invalid)
            return
        }
        runProbe(R.string.oauth_validation_success) { it.exchangeCode(code) }
    }

    private fun runProbe(success: Int, block: suspend (GoogleOAuthProbe) -> Unit) {
        if (BuildConfig.RENTORA_ENVIRONMENT != "dev" || operation?.isActive == true) return
        operation = lifecycleScope.launch {
            start.isEnabled = false
            status.setText(R.string.oauth_validation_working)
            try {
                val entryPoint = EntryPointAccessors.fromApplication(application, ValidationEntryPoint::class.java)
                block(GoogleOAuthProbe(entryPoint.connection()))
                status.setText(success)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                status.setText(R.string.oauth_validation_failed)
            } finally {
                start.isEnabled = true
            }
        }
    }
}
