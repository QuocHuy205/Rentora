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
import vn.rentora.app.MainActivity
import vn.rentora.app.R
import vn.rentora.core.network.AuthRedirectResult
import vn.rentora.core.network.EmailAuthResult
import vn.rentora.core.network.authRedirect

class GoogleOAuthValidationActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var start: Button
    private var operation: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this)
        start = Button(this).apply {
            text = getString(R.string.oauth_validation_start)
            setOnClickListener {
                launchOperation(R.string.oauth_validation_working) {
                    val entry = EntryPointAccessors.fromApplication(application, ValidationEntryPoint::class.java)
                    val report = entry.interactiveAuth().startGoogle(validation = true)
                    status.setText(if (report == EmailAuthResult.Accepted) R.string.oauth_validation_browser else R.string.oauth_validation_failed)
                }
            }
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
        val uri = intent.data
        intent.data = null
        setIntent(Intent(this, GoogleOAuthValidationActivity::class.java))
        if (uri == null || !uri.isHierarchical ||
            uri.buildUpon().clearQuery().fragment(null).build() != authRedirect.toUri()
        ) {
            status.setText(R.string.oauth_validation_invalid)
            return
        }
        val previous = operation
        operation = lifecycleScope.launch {
            previous?.join()
            if (BuildConfig.RENTORA_ENVIRONMENT !in setOf("dev", "local")) return@launch
            start.isEnabled = false
            status.setText(R.string.auth_checking_link)
            try {
                val entry = EntryPointAccessors.fromApplication(application, ValidationEntryPoint::class.java)
                when (entry.interactiveAuth().handleRedirect(uri.toString())) {
                    AuthRedirectResult.Ignored -> finish()
                    AuthRedirectResult.Application -> {
                        startActivity(Intent(this@GoogleOAuthValidationActivity, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                        finish()
                    }
                    AuthRedirectResult.ValidationSuccess -> status.setText(R.string.oauth_validation_success)
                    AuthRedirectResult.ValidationFailed -> status.setText(R.string.oauth_validation_failed)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                status.setText(R.string.oauth_validation_failed)
            } finally {
                start.isEnabled = BuildConfig.RENTORA_ENVIRONMENT == "dev"
            }
        }
    }

    private fun launchOperation(working: Int, block: suspend () -> Unit) {
        if (BuildConfig.RENTORA_ENVIRONMENT != "dev" || operation?.isActive == true) return
        operation = lifecycleScope.launch {
            start.isEnabled = false
            status.setText(working)
            try {
                block()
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
