package app.pocketkey

import androidx.compose.runtime.Composable

/** iOS: Zurück über die Pfeile in den Ansichten (keine Systemtaste). */
@Composable actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {}

/** iOS: Updates kommen über die Installation (Sideload/TestFlight), nicht aus der App. */
@Composable actual fun UpdateCheck(auto: Boolean) {}
