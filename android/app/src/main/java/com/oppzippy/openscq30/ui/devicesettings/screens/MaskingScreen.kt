package com.oppzippy.openscq30.ui.devicesettings.screens

import android.Manifest
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.oppzippy.openscq30.R
import com.oppzippy.openscq30.features.masking.MaskingService
import com.oppzippy.openscq30.ui.utils.LabeledSwitch
import com.oppzippy.openscq30.ui.utils.PermissionCheck

@Composable
fun MaskingScreen() {
    var volume by remember { mutableFloatStateOf(0.06f) }
    var adaptive by remember { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.masking_description))
        Text(stringResource(R.string.masking_volume, (volume * 500).toInt()))
        Slider(value = volume, onValueChange = { volume = it }, valueRange = 0f..0.2f)
        LabeledSwitch(stringResource(R.string.masking_adaptive), adaptive, { adaptive = it })
        if (adaptive) {
            PermissionCheck(Manifest.permission.RECORD_AUDIO, stringResource(R.string.masking_microphone_permission)) { StartStopMasking(volume, adaptive) }
        } else {
            StartStopMasking(volume, adaptive)
        }
    }
}

@Composable
private fun StartStopMasking(volume: Float, adaptive: Boolean) {
    val context = LocalContext.current
    Button(modifier = Modifier.fillMaxWidth(), onClick = {
        ContextCompat.startForegroundService(context, Intent(context, MaskingService::class.java).setAction(MaskingService.ACTION_START)
            .putExtra(MaskingService.EXTRA_LEVEL, volume).putExtra(MaskingService.EXTRA_ADAPTIVE, adaptive))
    }) { Text(stringResource(R.string.masking_start)) }
    Button(modifier = Modifier.fillMaxWidth(), onClick = {
        context.startService(Intent(context, MaskingService::class.java).setAction(MaskingService.ACTION_STOP))
    }) { Text(stringResource(R.string.masking_stop)) }
}
