package com.noisefit.halo.controller.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Flat paper sheet: warm white card, hairline border, small radius, no gradient. */
@Composable
fun PaperSheet(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Paper.Sheet)
            .border(1.dp, Paper.Border, RoundedCornerShape(10.dp))
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
    }
}

@Composable
fun PaperSectionTitle(title: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            color = Paper.Ink
        )
        Spacer(Modifier.weight(1f))
        if (trailing != null) {
            Text(trailing.uppercase(), style = MaterialTheme.typography.labelSmall, color = Paper.InkFaint)
        }
    }
    Spacer(Modifier.height(2.dp))
    // Ruled notebook line under every section heading.
    Box(Modifier.fillMaxWidth().height(1.dp).background(Paper.RuledLine))
    Spacer(Modifier.height(10.dp))
}

@Composable
fun PaperSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = Paper.Ink)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Paper.Accent,
                uncheckedThumbColor = Paper.InkFaint,
                uncheckedTrackColor = Paper.RuledLine,
                uncheckedBorderColor = Paper.Border
            )
        )
    }
}

@Composable
fun PaperStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Paper.SheetAlt)
            .border(1.dp, Paper.Border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Paper.Ink)
    }
}
