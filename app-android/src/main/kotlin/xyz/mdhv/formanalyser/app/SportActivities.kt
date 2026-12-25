package xyz.mdhv.formanalyser.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.sport.SportSessionScreen
import xyz.mdhv.formanalyser.app.ui.theme.FormAnalyserTheme
import xyz.mdhv.formanalyser.app.ui.theme.ThemeMode

/** Hosts the session screen for one sport, in the theme chosen in Settings. */
abstract class SportSessionActivity(private val sport: Sport) : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs = remember { AppPrefs(this) }
            val theme by prefs.themeMode.collectAsState(initial = ThemeMode.SYSTEM.name)
            FormAnalyserTheme(ThemeMode.fromStorage(theme)) { SportSessionScreen(sport, intent.getStringExtra(SESSION), ::finish) }
        }
    }

    companion object {
        private const val SESSION = "session"

        /** [sessionId] is the past session to show opened. */
        fun intent(context: Context, sport: Sport, sessionId: String? = null): Intent = Intent(
            context,
            when (sport) {
                Sport.ARCHERY -> ArcheryPracticeActivity::class.java
                Sport.FENCING -> FencingActivity::class.java
                Sport.MUAY_THAI -> MuayThaiActivity::class.java
                Sport.CLIMBING -> BoulderingActivity::class.java
            },
        ).putExtra(SESSION, sessionId)
    }
}

class ArcheryPracticeActivity : SportSessionActivity(Sport.ARCHERY)

class FencingActivity : SportSessionActivity(Sport.FENCING)

class MuayThaiActivity : SportSessionActivity(Sport.MUAY_THAI)

class BoulderingActivity : SportSessionActivity(Sport.CLIMBING)
