package dev.personal.linkgrab

import dev.personal.linkgrab.util.Onboarding
import dev.personal.linkgrab.util.BatteryExemption
import dev.personal.linkgrab.ui.onboarding.OnboardingScreen
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.personal.linkgrab.navigation.LinkGrabNavGraph
import dev.personal.linkgrab.ui.theme.LinkGrabTheme
import dev.personal.linkgrab.util.PerfTrace

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LinkGrabTheme {
                var welcome by remember { mutableStateOf(!Onboarding.isDone(this@MainActivity)) }
                if (welcome) {
                    OnboardingScreen(onDone = {
                        Onboarding.markDone(this@MainActivity)
                        BatteryExemption.markPrompted(this@MainActivity)
                        welcome = false
                    })
                } else {
                    LinkGrabNavGraph(intent.getStringArrayExtra("shared_urls")?.firstOrNull())
                }
            }
        }
    }
    override fun onStart() { super.onStart(); dev.personal.linkgrab.service.DownloadService.resumeQueued(this) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); recreate() }
}

@Synchronized
internal fun ensureYoutubeDL(context: android.content.Context) {
    PerfTrace.mark("engine_init_start")
    com.yausername.youtubedl_android.YoutubeDL.getInstance().init(context.applicationContext)
    PerfTrace.mark("engine_init_end")
}
