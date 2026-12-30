package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.data.PriceBookIdNormalizer
import com.example.domain.LowesFirstLookup
import kotlinx.coroutines.delay

/** Copies a Lowe's Item #, digits only, to paste into the Lowe's app. Shows nothing for our own CUSTOM-XXXX codes. */
@Composable
internal fun CopyItemNumber(number: String?) {
    val digits = PriceBookIdNormalizer.normalize(number)
    if (!LowesFirstLookup.isLowesItemNumber(digits)) return
    val clipboard = LocalClipboardManager.current
    var copied by remember(digits) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    IconButton(
        onClick = {
            clipboard.setText(AnnotatedString(digits))
            copied = true
        },
        modifier = Modifier.size(36.dp).testTag("copy_item_$digits")
    ) {
        Icon(
            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
            contentDescription = if (copied) "Copied" else "Copy item number $digits",
            tint = LocalContentColor.current,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** What to do about an item's number. [why] is set when it needs checking. Nothing comes off without a tap. */
@Composable
internal fun CheckNumberRow(number: String, why: String?, onRight: () -> Unit, onWrong: () -> Unit) {
    Column(Modifier.testTag("check_number_$number")) {
        if (why != null) Text(
            "Check item $number. $why Copy it into the Lowe's app to see.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (why != null) OutlinedButton(onClick = onRight, modifier = Modifier.testTag("number_right_$number")) { Text("It's right") }
            TextButton(onClick = onWrong, modifier = Modifier.testTag("number_wrong_$number")) { Text("Wrong number") }
        }
    }
}
