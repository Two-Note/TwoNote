package org.twonote.plugins.info

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.twonote.api.LocalAppKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.sendRequest

@Composable
fun InfoScreen(context: UIContext) {
    val kernel = LocalAppKernel.current

    val kernelVersion by produceState(initialValue = "Fetching...") {
        try {
            val response = kernel.sendRequest<String>(
                targetNamespace = "org.twonote.info",
                action = "version",
                payload = Unit
            )

            value = response.getOrThrow()
        } catch (e: Exception) {
            value = e.message ?: "Something went wrong"
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(shape = RoundedCornerShape(size = 16.dp))
                .background(color = MaterialTheme.colorScheme.surfaceVariant)
                .padding(all = 32.dp)
        ) {
            Text(
                text = "TwoNote System Status",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = kernelVersion,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}