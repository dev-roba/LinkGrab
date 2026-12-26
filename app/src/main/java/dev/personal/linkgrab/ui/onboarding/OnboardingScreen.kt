package dev.personal.linkgrab.ui.onboarding

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import dev.personal.linkgrab.ui.components.rememberNotificationPermissionRequester
import dev.personal.linkgrab.ui.theme.Sticker
import dev.personal.linkgrab.ui.theme.StickerButton
import dev.personal.linkgrab.ui.theme.StickerCard
import dev.personal.linkgrab.ui.theme.StickerPill
import dev.personal.linkgrab.util.BatteryExemption

/** One screen, shown once: why LinkGrab asks for two permissions, and what is optional. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val requestNotifications = rememberNotificationPermissionRequester()
    var tick by remember { mutableStateOf(0) }
    val hostActivity = context as? ComponentActivity
    DisposableEffect(hostActivity) {
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_RESUME) tick++
            }
        }
        hostActivity?.lifecycle?.addObserver(observer)
        onDispose { hostActivity?.lifecycle?.removeObserver(observer) }
    }
    val notificationsOn = remember(tick) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    val batteryOk = remember(tick) { BatteryExemption.isExempt(context) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("LINKGRAB", fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        Text("PASTE.\nGRAB.\nKEEP.", fontSize = 44.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2).sp)
        Text("Two quick permissions so big downloads finish even when your screen is off.", fontSize = 15.sp)

        StepCard(
            title = "Notifications",
            body = "See progress while a download runs, and a tap-to-open when it is saved.",
            done = notificationsOn,
            actionLabel = "ALLOW",
            onAction = { requestNotifications() }
        )
        StepCard(
            title = "Keep downloads alive",
            body = "Some phones stop background downloads to save battery. Allowing this lets long downloads finish.",
            done = batteryOk,
            actionLabel = "ALLOW",
            onAction = {
                BatteryExemption.markPrompted(context)
                runCatching { context.startActivity(BatteryExemption.requestIntent(context)) }
                    .onFailure { runCatching { context.startActivity(BatteryExemption.fallbackIntent()) } }
            }
        )
        StepCard(
            title = "Instagram (optional)",
            body = "Some Instagram posts need your login. Add it later in Settings, under Instagram.",
            done = false,
            actionLabel = null,
            onAction = {}
        )

        StickerButton(text = "START GRABBING", onClick = onDone, modifier = Modifier.fillMaxWidth())
        Text("You can change all of this later in Settings.", fontSize = 12.sp)
    }
}

@Composable
private fun StepCard(title: String, body: String, done: Boolean, actionLabel: String?, onAction: () -> Unit) {
    StickerCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title.uppercase(), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (done) StickerPill("ON", background = Sticker.Blue, textColor = Sticker.OnBlue)
            }
            Text(body, fontSize = 14.sp)
            if (actionLabel != null && !done) {
                StickerButton(text = actionLabel, onClick = onAction, modifier = Modifier.fillMaxWidth(), height = 44.dp, radius = 12.dp, shadowOffset = 3.dp, fontSize = 14.sp)
            }
        }
    }
}
