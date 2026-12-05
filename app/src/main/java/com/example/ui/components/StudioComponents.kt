package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.BuildStatus
import com.example.domain.model.DiffLine
import com.example.domain.model.DiffLineType
import com.example.domain.model.FileChangeDiff
import com.example.domain.model.ReadinessSeverity
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCrimsonContainer
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanContainer
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioViolet
import com.example.ui.theme.StudioVioletContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    accentBorder: Color = StudioOutline,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(18.dp),
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, accentBorder),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun BuildStatusBadge(status: BuildStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        BuildStatus.SUCCESS -> StudioEmeraldContainer to StudioEmerald
        BuildStatus.FAILED -> StudioCrimsonContainer to StudioCrimson
        BuildStatus.REPAIRING -> StudioVioletContainer to StudioViolet
        BuildStatus.IN_PROGRESS, BuildStatus.QUEUED, BuildStatus.PREPARING -> StudioCyanContainer to StudioCyan
        BuildStatus.CANCELLED -> StudioAmberContainer to StudioAmber
        BuildStatus.IDLE -> StudioSurfaceElevated to StudioTextSecondary
    }
    StatusPill(text = status.label, containerColor = bg, contentColor = fg, modifier = modifier)
}

@Composable
fun ReadinessDot(severity: ReadinessSeverity) {
    val (icon, tint) = when (severity) {
        ReadinessSeverity.GREEN -> Icons.Filled.CheckCircle to StudioEmerald
        ReadinessSeverity.YELLOW -> Icons.Filled.Warning to StudioAmber
        ReadinessSeverity.RED -> Icons.Filled.Error to StudioCrimson
    }
    Icon(
        imageVector = icon,
        contentDescription = severity.name,
        tint = tint,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
fun DashboardModuleCard(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioCard(
        modifier = modifier.testTag(testTag),
        onClick = onClick,
        accentBorder = accent.copy(alpha = 0.35f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            StatusPill(
                text = badge,
                containerColor = accent.copy(alpha = 0.14f),
                contentColor = accent
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = StudioTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = StudioTextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SectionHeader(title: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = StudioTextPrimary
        )
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = StudioCyan,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun DiffViewerBlock(diff: FileChangeDiff) {
    StudioCard(accentBorder = StudioViolet.copy(alpha = 0.45f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = diff.relativePath,
                style = MaterialTheme.typography.labelMedium,
                color = StudioCyan,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val added = diff.diffLines.count { it.type == DiffLineType.ADDED }
            val removed = diff.diffLines.count { it.type == DiffLineType.REMOVED }
            Text(
                text = "+$added / -$removed",
                style = MaterialTheme.typography.labelSmall,
                color = StudioEmerald
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF070A10))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val previewLines = diff.diffLines.filter { it.type != DiffLineType.CONTEXT }.take(28)
                .ifEmpty { diff.diffLines.take(16) }
            previewLines.forEach { line ->
                DiffLineRow(line)
            }
        }
    }
}

@Composable
private fun DiffLineRow(line: DiffLine) {
    val (bg, fg, prefix) = when (line.type) {
        DiffLineType.ADDED -> Triple(StudioEmerald.copy(alpha = 0.14f), StudioEmerald, "+")
        DiffLineType.REMOVED -> Triple(StudioCrimson.copy(alpha = 0.14f), StudioCrimson, "-")
        DiffLineType.CONTEXT -> Triple(Color.Transparent, StudioTextMuted, " ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(
            text = "${line.lineNumber}".padStart(3, ' ') + " $prefix ",
            style = MaterialTheme.typography.labelSmall,
            color = fg.copy(alpha = 0.8f)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = line.content,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EmptyWorkspaceCard(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String? = null,
    testTag: String = "empty_action_button",
    onAction: (() -> Unit)? = null
) {
    StudioCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(StudioCyan.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = StudioCyan, modifier = Modifier.size(28.dp))
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(14.dp))
                androidx.compose.material3.Button(
                    onClick = onAction,
                    modifier = Modifier.testTag(testTag)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
}

fun formatTimestamp(epochMs: Long): String =
    SimpleDateFormat("MMM dd, HH:mm", Locale.US).format(Date(epochMs))
