package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview

/** First use (portrait): Workouts scale from Steady Watts, so the rider enters it before anything else. */
@Composable
fun SteadyWattsEntryScreen(onSave: (Int) -> Unit, modifier: Modifier = Modifier) {
    ScreenOrientation(Orientation.Portrait)
    var text by rememberSaveable { mutableStateOf("") }
    val watts = parseSteadyWatts(text)
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        Column(Modifier.windowInsetsPadding(ScreenBodyInsets).padding(PAGE_PADDING), verticalArrangement = Arrangement.spacedBy(CARD_GAP)) {
            ScreenHeader(stringResource(R.string.steady_watts_question))
            SectionCard {
                Text(stringResource(R.string.steady_watts_explanation), style = MaterialTheme.typography.bodyMedium)
                SteadyWattsField(text, onChange = { text = it })
            }
            PrimaryButton(stringResource(R.string.save), onClick = { watts?.let(onSave) }, enabled = watts != null)
        }
    }
}

/** A watts entry, with the range it accepts as its hint. */
@Composable
fun SteadyWattsField(text: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = text,
        onValueChange = { value -> onChange(value.filter(Char::isDigit).take(3)) },
        label = { Text(stringResource(R.string.steady_watts)) },
        suffix = { Text("W") },
        supportingText = {
            Text(stringResource(R.string.steady_watts_range, MIN_STEADY_WATTS, MAX_STEADY_WATTS))
        },
        isError = text.isNotEmpty() && parseSteadyWatts(text) == null,
        singleLine = true,
        colors = glassTextFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier.fillMaxWidth(),
    )
}

/** The watts typed, if they are a plausible Steady Watts. */
fun parseSteadyWatts(text: String): Int? = text.toIntOrNull()?.takeIf { it in MIN_STEADY_WATTS..MAX_STEADY_WATTS }

private const val MIN_STEADY_WATTS = 50
private const val MAX_STEADY_WATTS = 500

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun SteadyWattsEntryScreenPreview() {
    RideHubTheme { SteadyWattsEntryScreen(onSave = {}) }
}
